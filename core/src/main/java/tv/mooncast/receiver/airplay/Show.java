package tv.mooncast.receiver.airplay;

import static tv.mooncast.receiver.airplay.MediaPlayback.sessionLabel;

import java.util.LinkedHashMap;
import java.util.Map;
import tv.mooncast.receiver.protocol.BplistException;
import tv.mooncast.receiver.protocol.XmlPlist;

/**
 * One video or one run of photos on screen, and the listener its host reports to. Its
 * monitor guards only whether it is over and the sending of its events, both of which
 * return at once: a host may report from a thread that holds its own locks while a call
 * into the sink, made under the lock of {@link MediaPlayback}, waits for one of them.
 *
 * <p>The playback makes it under its lock, and alone writes the fields said to be
 * guarded by the playback. Its host reports to it, and its player asks it for
 * resources, from threads of their own.
 */
final class Show implements PlaybackListener, SenderResources {
    private static final TrackInfo NO_METADATA = new TrackInfo("", "", "");
    /** What events call this show: {@code video}, {@code photo} or {@code slideshow}. */
    final String category;
    final boolean video;
    final String session;
    /** The number events carry to tell one show of the receiver from the next. */
    final int number;
    /** The connection whose request showed this last; guarded by the playback. */
    Object requester;
    /** What a video was asked with; guarded by the playback. */
    PlaybackRequest request;
    /** Where a video that ended starts if it is played again; guarded by the playback. */
    double resumeSeconds;
    /** The device the sender of a video says it is, or null; guarded by the playback. */
    String device;
    /** The covered audio stream and the video's latest description; playback lock. */
    VideoMetadataSource metadataSource;
    TrackInfo metadata;
    /**
     * What this show took the screen with from the session of its own sender, which
     * stays open under it; null when it covers none. Given back once the show is
     * over: see {@link AirPlayReceiver#giveScreenBack}. Written under the takeover of
     * the receiver before the host hears of the show, and not changed while it lives.
     */
    volatile Object cover;
    private boolean over;
    private boolean endedByItself;
    private PlaybackStatus last;
    private final AirPlayReceiver receiver;
    /** The channels of the senders, which the playback keeps. */
    private final ReverseChannels channels;
    private final SenderRequests requests;
    private final SenderTurns turns;
    private final ReceiverLog log;

    Show(String category, String session, int number, AirPlayReceiver receiver,
            ReverseChannels channels, SenderRequests requests, SenderTurns turns,
            ReceiverLog log) {
        this.category = category;
        this.video = category.equals("video");
        this.session = session;
        this.number = number;
        this.receiver = receiver;
        this.channels = channels;
        this.requests = requests;
        this.turns = turns;
        this.log = log;
    }

    String kind() { return video ? "video" : "photo"; }

    void bindMetadata(MirrorSession covered, int replacedVideo, Show replayed) {
        metadataSource = covered == null ? null : covered.videoMetadataSource();
        metadata = replayed != null ? replayed.metadata
                : metadataSource == null ? null : covered.takeVideoHeading(metadataSource, replacedVideo);
    }

    void updateMetadata(PlaybackSink sink, TrackInfoReader.Reading reading) {
        if (!reading.hasHeadingFields()) return;
        TrackInfo previous = metadata == null ? NO_METADATA : metadata;
        TrackInfo now = reading.videoHeadingAfter(previous);
        if (now.equals(previous)) return;
        metadata = now;
        sink.onVideoMetadata(this, now);
    }

    /** Tells the sender how far its slide show is. */
    synchronized void slideShown(int asset) {
        if (over) return;
        Map<String, Object> event = event("playing");
        event.put("lastAssetID", (long) asset);
        post(session, event);
    }

    synchronized boolean isOver() { return over; }

    /** True for a video its host reported at its end, as opposed to stopped or failed. */
    synchronized boolean endedByItself() { return endedByItself; }

    @Override public void onPlaybackStatus(PlaybackStatus status) {
        if (!told(status) || !status.isFinal()) return;
        // The video ended or failed by itself: the session it covered has the screen
        // back. Outside the monitor, which guards nothing of it.
        receiver.giveScreenBack(cover);
    }

    /** Tells the sender of {@code status}; false when there was nothing to tell. */
    private synchronized boolean told(PlaybackStatus status) {
        if (over || status == last || !video) return false;
        last = status;
        if (status.isFinal()) {
            over = true;
            requests.cancel(this);
        }
        if (status == PlaybackStatus.ENDED) endedByItself = true;
        Map<String, Object> event = event(status.isFinal() ? "stopped"
                : status.name().toLowerCase(java.util.Locale.ROOT));
        if (status == PlaybackStatus.ENDED) event.put("reason", "ended");
        if (status == PlaybackStatus.FAILED) event.put("reason", "error");
        post(session, event);
        return true;
    }

    /**
     * Marks the show over; false if it already was. {@code state} is the state its sender
     * is told, or null to tell nothing.
     */
    synchronized boolean end(String state) {
        if (over) return false;
        over = true;
        requests.cancel(this);
        if (state != null) post(session, event(state));
        return true;
    }

    /**
     * Asks the sender of this video for what is at {@code address}, on the channel of
     * its events, and waits for it outside every lock.
     */
    @Override public SenderResource fetch(String address, long waitMs)
            throws SenderRefusalException, InterruptedException {
        if (MediaAddress.reach(address) == MediaAddress.Reach.NOBODY) {
            throw new SenderRefusalException(SenderRefusalException.Reason.BAD_ADDRESS,
                    "Not an address a sender can be asked for");
        }
        synchronized (this) {
            refuseWhenOver();
        }
        // Should its video end while it is in the line: the request that has the turn
        // is refused with all that the video asked, and each one behind it finds the
        // video over as its turn comes, without being asked. None of another video
        // stands before them: they joined before theirs ended, the next not begun.
        SenderTurns.Turn turn = turns.join(session);
        try {
            return askInTurn(address, waitMs, turns.await(turn, waitMs));
        } finally {
            turns.leave(turn);
        }
    }

    /** Called with the monitor held. */
    private void refuseWhenOver() throws SenderRefusalException {
        if (over || !video) {
            throw new SenderRefusalException(SenderRefusalException.Reason.VIDEO_OVER,
                    "The video this resource is for is over");
        }
    }

    /**
     * Asks for {@code address} now that its turn came, after {@code inLineMs} behind
     * what was asked before it, and waits for the resource.
     */
    private SenderResource askInTurn(String address, long waitMs, long inLineMs)
            throws SenderRefusalException, InterruptedException {
        SenderRequests.Asked asked;
        synchronized (this) {
            refuseWhenOver();
            ReverseChannel channel = channels.find(session, ReverseChannels.EVENT);
            if (channel == null) {
                log.info("Resource not asked: session " + sessionLabel(session) + " has no channel");
                throw new SenderRefusalException(SenderRefusalException.Reason.NO_CHANNEL,
                        "The sender has no channel to be asked on");
            }
            asked = requests.open(this, session, address);
            byte[] document;
            try {
                document = SenderExchange.requestDocument(number, asked.number,
                        asked.address);
            } catch (BplistException unwritable) {
                requests.drop(asked);
                throw new SenderRefusalException(
                        SenderRefusalException.Reason.BAD_ADDRESS,
                        "The request cannot be written: " + unwritable.getMessage());
            }
            if (!ask(asked, document, channel) && !askBeside(asked, document, channel)) {
                requests.drop(asked);
                log.info("Resource not asked: no channel of session " + sessionLabel(session)
                        + " can carry its request, closed or full");
                throw new SenderRefusalException(SenderRefusalException.Reason.NOT_SENT,
                        "The channel of the sender is closed or full");
            }
            log.info("Resource " + asked.number + " asked from session " + sessionLabel(session)
                    + ": " + MediaAddress.start(address) + (inLineMs < SenderTurns.NOTED_WAIT_MS ? ""
                            : ", after " + inLineMs + " ms in line"));
        }
        return requests.await(asked, waitMs);
    }

    /**
     * Queues on {@code channel} the event that asks for {@code asked}; false when the
     * channel cannot carry it. Called with the monitor held.
     */
    private boolean ask(SenderRequests.Asked asked, byte[] document,
            ReverseChannel channel) {
        return channel.post(document, (status, body) -> {
            if (status >= 0) {
                requests.acknowledged(asked, status);
            } else {
                channelEndedBeforeTheAnswer(asked, document, channel);
            }
        });
    }

    /**
     * {@code found}, the channel of the session when {@code asked} came to be asked,
     * cannot carry its event: it ended since it was found, hung up for another its
     * sender turned around meanwhile, or closed while that other stays; or it is
     * full. The sender is there on its other channel, and is asked on that one.
     * Nothing left on the first, so that this is not a second request. False without
     * another channel, or when that one cannot carry the event either.
     */
    private boolean askBeside(SenderRequests.Asked asked, byte[] document,
            ReverseChannel found) {
        ReverseChannel other = channels.findBeside(found, ReverseChannels.EVENT);
        return other != null && ask(asked, document, other);
    }

    /**
     * {@code ended}, the channel the event that asks for {@code asked} was queued on,
     * is over, and the sender had not answered the event: it had not left yet, or it
     * left and nothing says it arrived. The resource follows the rule of every other
     * whose channel ends ({@code MediaChannels.requestsLostTheirChannel}): without another
     * channel of its session nothing says the sender is still there, and the wait ends;
     * with one the sender is there, and the wait goes on.
     *
     * <p>The event is then written again on that other channel. A sender that never
     * got it will never give the resource, and its video would stop at the limit of
     * the wait: this is a sender that turns another connection around for its events
     * just after a request left, the first channel being hung up for the second. The
     * event is the same, number included, so that a sender that got it twice answers
     * one request twice: the first answer gives the resource, the second finds nobody
     * waiting and is accepted as any late answer. A sender that says no to the second
     * for having the first is not taken to refuse the resource ({@link
     * SenderRequests#acknowledged}). What a real sender does of a request it gets
     * twice was not measured. It is written {@link
     * SenderRequests#MOST_TIMES_ASKED} times at the most; past that, or on a channel
     * that cannot carry it, the wait goes on without it, and ends with the answer,
     * with its limit, or with the last channel of the sender.
     */
    private synchronized void channelEndedBeforeTheAnswer(SenderRequests.Asked asked,
            byte[] document, ReverseChannel ended) {
        // A video that is over has refused its requests already.
        ReverseChannel other = over ? null
                : channels.findBeside(ended, ReverseChannels.EVENT);
        if (other == null) {
            requests.acknowledged(asked, -1);
            return;
        }
        // Nobody waits for it any more, or it was written often enough: said there.
        if (!requests.askedAgain(asked)) return;
        if (ask(asked, document, other)) {
            log.info("Resource " + asked.number + " asked again from session "
                    + sessionLabel(session) + ": the channel of its request ended before its "
                    + "sender answered it");
        } else {
            log.info("Resource " + asked.number + " not asked again: the other channel "
                    + "of session " + sessionLabel(session) + " is closed or full");
        }
    }

    /** Sends {@code event} to the sender of {@code session}, on the channel of its events. */
    private void post(String session, Map<String, Object> event) {
        ReverseChannel channel = channels.find(session, ReverseChannels.EVENT);
        if (channel == null) {
            log.info("Event " + event + " not sent: session " + sessionLabel(session)
                    + " has no channel");
            return;
        }
        try {
            channel.postEvent(XmlPlist.write(event));
            log.info("Event for session " + sessionLabel(session) + ": " + event);
        } catch (BplistException impossible) {
            log.warn("Event not encoded", impossible);
        }
    }

    private Map<String, Object> event(String state) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("category", category);
        event.put("sessionID", (long) number);
        event.put("state", state);
        return event;
    }
}
