package tv.mooncast.receiver.airplay;

import java.util.Map;

/**
 * What the receiver shows by itself at a sender's request: one video played from its
 * address, or one photo, or one slide show of photos, at a time. It is apart from {@link MirrorSession} because a sender
 * drives it over several short connections, tied together by the session name each request
 * carries, where a mirroring session lives and dies with one connection.
 *
 * <p>The screen has one holder, and the sound one: whoever asked last for each. A video
 * uses both and closes a session that set up a stream before it shows; a photo uses the
 * screen and closes only a session that shows the screen
 * ({@link AirPlayReceiver#takeScreenForPlayback}). The session of the very sender that hands
 * the video or the photo over is not closed: it stays open under it, and has the screen back
 * when what covered it is over, whatever ended it ({@link Show#cover}). A session
 * that opens brings sound and ends a video first ({@link #yieldSound}); when it sets up a
 * screen stream it ends the photo as well ({@link #yieldScreen}). The sender of what ended is
 * told on its event channel. Among senders of media the same holds: a new video or photo
 * replaces what another sender showed, and that sender is told it stopped.
 *
 * <p>Every call to the {@link PlaybackSink} is made under this object's lock, so the sink
 * sees one call at a time and in the order of the decisions. Status reports from the host
 * never take that lock: see {@link Show}.
 */
final class MediaPlayback {
    private final AirPlayReceiver receiver;
    private final PlaybackSink sink;
    private final ReceiverLog log;
    /** The channels senders turned around; never asked while a call out is in progress. */
    private final ReverseChannels channels = new ReverseChannels();
    private final PhotoCache cache = new PhotoCache();
    /** What videos asked their senders for and still wait for. */
    private final SenderRequests requests;
    /** Whose turn it is to ask each sender: one request at a time, see {@link SenderTurns}. */
    private final SenderTurns turns;
    /** The channels, as they open, are used and close: see {@link MediaChannels}. */
    private final MediaChannels opened;
    /** What holds the screen, or held it last; guarded by this. */
    private Show current;
    /** The slide show that feeds the photo on screen, or null; guarded by this. */
    private SlideShow slides;
    private int shows;
    /**
     * Set when the receiver closes; guarded by this. A request read before the close may
     * reach the screen after it, and what it then showed nobody would ever take away.
     */
    private boolean closed;
    private final PlaybackQueue queue = new PlaybackQueue();

    MediaPlayback(AirPlayReceiver receiver, PlaybackSink sink, ReceiverLog log) {
        this.receiver = receiver;
        this.sink = sink;
        this.log = log;
        this.requests = new SenderRequests(log);
        this.turns = new SenderTurns(log, requests.longestWaitMs());
        this.opened = new MediaChannels(channels, requests, receiver, log, this::screenSession,
                this::photoLostItsChannels, this::videoLeftBySender, sink);
    }

    /** True when the host plays a video whose address only its sender can read. */
    boolean playsThroughSender() { return sink.playsThroughSender(); }

    /**
     * The sender of {@code session} gives a resource it was asked for: see
     * {@link SenderRequests#answered}. Null when {@code action} was no such answer.
     * Otherwise the sender is asked for nothing more until the answer to the request that
     * carried {@code action} is written, which {@link #answerWritten} is told with what
     * this returns: see {@link SenderTurns}.
     */
    SenderTurns.Answer resourceAnswered(Map<String, Object> action, String session) {
        // Owed before the resource is given: whoever asks next finds it so.
        SenderTurns.Answer owed = turns.answering(session);
        boolean answer = false;
        try {
            answer = requests.answered(action, session);
        } finally {
            if (!answer) turns.answered(owed);
        }
        return answer ? owed : null;
    }

    /** The answer to the request that gave a resource is written, or never will be. */
    void answerWritten(SenderTurns.Answer owed) { turns.answered(owed); }

    /** How many resources are asked from senders and not given: for the tests. */
    int requestsWaiting() { return requests.waiting(); }

    /** How many resources wait behind another to be asked from a sender: for the tests. */
    int requestsInLine() { return turns.inLine(); }

    /** Plays for this protocol session, requester and normalized device, taking the screen. */
    void play(String session, PlaybackRequest request, Object requester, String device) {
        play(session, request, requester, device, null);
    }

    private void play(String session, PlaybackRequest request, Object requester, String device,
            Show replayed) {
        receiver.takeScreenForPlayback(true, device,
                cover -> startVideo(session, request, requester, device, cover, replayed));
    }

    private synchronized void startVideo(String session, PlaybackRequest request,
            Object requester, String device, Object cover, Show replayed) {
        if (refusedAfterClose("video")) return;
        Show previous = live();
        if (previous != null) {
            // The player replaces a video by the next without a stop in between; only a
            // sender that is not the one asking has to hear that its video is gone.
            boolean ended = previous.end(previous.session.equals(session) ? null : "stopped");
            if (ended && !previous.video) sink.onPhotoCleared();
        }
        endSlides();
        Show show = newShow("video", session);
        show.request = request.withSenderSession(session).withSenderDevice(device);
        show.requester = requester;
        show.device = device;
        show.cover = cover;
        show.bindMetadata(receiver.coveredSession(cover),
                current == null ? 0 : current.number, replayed);
        current = show;
        queue.unqueue(session, request.parameters.get("uuid"));
        log.info("Video for session " + sessionLabel(session) + ": " + request);
        sink.onPlay(show.request, show, show);
        if (show.metadata != null && !show.metadata.isEmpty()) sink.onVideoMetadata(show, show.metadata);
        // The tracks its sender chose before its end, for a video played again.
        if (!request.selection.groups.isEmpty()) sink.onSelection(request.selection);
        Double volume = receiver.sessionVolume(device);
        if (volume != null) sessionVolume(device, volume);
    }

    synchronized void seek(String session, double positionSeconds) {
        Show ended = ended(session);
        if (ended != null) {
            // Where it will start if its sender plays it again: see rate().
            ended.resumeSeconds = positionSeconds;
            log.info("A seek for session " + sessionLabel(session) + " is kept for its ended video");
        } else if (video(session, "A seek") != null) {
            sink.onSeek(positionSeconds);
        }
    }

    /** Changes speed, or starts an ended video from the position of its last seek. */
    void rate(String session, double rate, Object requester) {
        PlaybackRequest again;
        Show ended;
        synchronized (this) {
            ended = rate > 0 ? ended(session) : null;
            if (ended == null) {
                if (!queue.rate(session, rate) && video(session, "A change of speed") != null)
                    sink.onRate(rate);
                return;
            }
            again = new PlaybackRequest(ended.request.location, 0, ended.resumeSeconds, rate,
                    ended.request.parameters).selected(ended.request.selection);
            current = null;
        }
        // Outside the lock: taking the screen comes first, and it takes this lock itself.
        log.info("Session " + sessionLabel(session) + " plays its ended video again");
        play(session, again, requester, ended.device, ended);
    }

    /**
     * The sender of {@code session} silences its video or gives it its sound back. An iPhone
     * hands over a video its page played without sound as {@code muted}, and says the
     * contrary 15 ms later, while the video still loads: left unserved, the video played
     * to its end without a sound. What was said last also holds for a video that ended,
     * should its sender play it again.
     */
    synchronized void muted(String session, boolean muted) {
        Show ended = ended(session);
        Show show = ended != null ? ended : video(session, "A change of sound");
        if (show == null) return;
        show.request = show.request.muted(muted);
        if (ended != null) {
            log.info("The sound of session " + sessionLabel(session) + " is kept for its ended video");
        } else {
            sink.onMuted(muted);
        }
    }

    /**
     * The sender of {@code session} chose among the tracks of its video. A list names the
     * groups of tracks it speaks of: each replaces what was said of that group, a group it
     * does not name keeps its last state, and an empty list changes nothing. An iPhone says
     * each choice two or three times within 40 ms: the sink hears what is chosen only when
     * it changes. What is said of a video that reached its end is kept for it, should its
     * sender play it again.
     */
    synchronized void selected(String session, MediaSelection said) {
        Show ended = ended(session);
        Show show = ended != null ? ended : video(session, "A choice of tracks");
        if (show == null) return;
        sink.onSelectionRequested(said);
        MediaSelection now = show.request.selection.then(said);
        if (now.equals(show.request.selection)) return;
        show.request = show.request.selected(now);
        log.info("Session " + sessionLabel(session) + " chose tracks in " + said.groups.size() + " groups"
                + (ended != null ? ", kept for its ended video" : ""));
        if (ended == null) sink.onSelection(now);
    }
    /** The video of this same sender follows the volume of its session. */
    synchronized void sessionVolume(String device, double decibels) {
        Show show = live();
        if (show == null || !show.video || !SenderDevice.same(show.device, device)) return;
        log.info("The video of session " + sessionLabel(show.session) + " follows the volume of its "
                + "sender's session: " + decibels + " dB");
        sink.onVolume(decibels);
    }

    synchronized boolean sessionTrack(VideoMetadataSource source, TrackInfoReader.Reading reading) {
        if (source == null) return false;
        Show show = live();
        if (show == null || show.metadataSource != source) return false;
        // The video remains the destination while the covered session stays open.
        source.rememberForVideo(reading, System.nanoTime(), show.number);
        show.updateMetadata(sink, reading);
        return true;
    }

    /**
     * The video of {@code session} that reached its end and that nothing replaced since,
     * or null. Called with the lock held.
     */
    private Show ended(String session) {
        return current != null && current.video && current.endedByItself()
                && current.session.equals(session) ? current : null;
    }

    /**
     * The sender of {@code session} takes a video off its list, which is how Safari ends
     * the one it handed over when its page goes away: no stop follows, the video would
     * stay on screen for ever. The video ends, and one that had reached its end will not
     * play again; the sender is told nothing, having asked. {@code item} is the name the
     * sender gave the video in its play request, or null when it gave none: a removal that
     * names another video than the one on screen is of one that is gone already, or of the
     * one it put in its queue ({@link PlaybackQueue}). The video on screen is judged first: queued
     * too, it ended no longer when taken off the list.
     */
    synchronized void removed(String session, Object item) {
        Show show = current;
        boolean onScreen = show != null && show.video && show.session.equals(session)
                && !(show.isOver() && !show.endedByItself());
        Object shown = onScreen ? show.request.parameters.get("uuid") : null;
        if (item != null && !item.equals(shown) && queue.unqueue(session, item)) {
            log.info("Session " + sessionLabel(session) + " took back the video it had put in its queue");
            return;
        }
        if (!onScreen) return;
        if (item != null && shown != null && !item.equals(shown)) {
            log.info("Session " + sessionLabel(session) + " removed a video that is not on screen");
            return;
        }
        queue.unqueue(session, item);
        log.info("Session " + sessionLabel(session) + " removed its video");
        queue.removed(show);
        if (show.isOver()) {
            current = null;
        } else {
            finish(show, null, true);
        }
    }

    /** An eligible insertion replaces its removed current item; other insertions stay queued. */
    void inserted(String session, PlaybackRequest request, Object item,
            Object requester, String device) {
        Object removed;
        synchronized (this) {
            removed = current == null ? queue.replacement(session, device, request) : null;
            if (removed == null) {
                queue.put(session, item);
                log.info("Session " + sessionLabel(session) + " put a video in its queue");
                if (PlaylistVideo.staysQueued(request)) sink.onQueued();
                return;
            }
        }
        receiver.takeScreenForPlayback(true, device,
                () -> replacementStillWanted(removed),
                cover -> {
                    synchronized (this) {
                        if (replacementStillWanted(removed))
                            startVideo(session, queue.atRate(request), requester, device, cover, null);
                        else receiver.giveScreenBack(cover);
                    }
                });
    }

    private synchronized boolean replacementStillWanted(Object removed) {
        return !closed && current == null && queue.still(removed);
    }

    /** The state of the video of {@code session}, or null when it has none on screen. */
    synchronized PlaybackState state(String session) {
        Show show = live();
        return show != null && show.video && show.session.equals(session)
                ? sink.playbackState() : null;
    }

    /** The sender of {@code session} ends what it shows; it is told nothing, having asked. */
    synchronized void stop(String session) {
        queue.forget(session);
        Show show = live();
        if (show == null || !show.session.equals(session)) {
            if (ended(session) != null) {
                current = null;
                log.info("Session " + sessionLabel(session) + " stopped its ended video");
            } else {
                log.info("A stop for session " + sessionLabel(session) + " finds nothing of its own");
            }
            return;
        }
        log.info("Session " + sessionLabel(session) + " stopped its " + show.kind());
        finish(show, null, true);
    }

    /** Shows a photo for {@code session}; it takes the screen from whatever has it. */
    void photo(String session, Photo photo, Object requester, String device) {
        receiver.takeScreenForPlayback(false, device,
                cover -> showPhoto(session, photo, requester, cover));
    }

    private synchronized void showPhoto(String session, Photo photo, Object requester,
            Object cover) {
        if (refusedAfterClose("photo")) return;
        Show previous = live();
        boolean sameShow = previous != null && previous.category.equals("photo")
                && previous.session.equals(session);
        boolean stopVideo = false;
        if (previous != null && !sameShow) {
            stopVideo = previous.end(previous.session.equals(session) ? null : "stopped")
                    && previous.video;
        }
        // A photo sent by itself ends a slide show, of the same sender as of any other.
        endSlides();
        if (!sameShow) current = newShow("photo", session);
        current.requester = requester;
        // The one this taking of the screen made: the one before it gives nothing back.
        current.cover = cover;
        log.info("Photo for session " + sessionLabel(session) + ": " + photo);
        sink.onPhoto(photo, stopVideo);
    }

    /**
     * Starts a slide show for {@code session}, which takes the screen from whatever has it.
     * False when the session has no channel to ask the photos over: the one it opened for
     * the slide show, or failing that the one of its events.
     */
    boolean startSlides(String session, String path, double slideSeconds, String theme,
            Object requester, String device) {
        ReverseChannel channel = channels.find(session, ReverseChannels.SLIDESHOW,
                ReverseChannels.EVENT);
        if (channel == null) {
            log.info("Slide show refused: session " + sessionLabel(session) + " has no channel");
            return false;
        }
        receiver.takeScreenForPlayback(false, device, cover -> {
            synchronized (this) {
                if (refusedAfterClose("slide show")) return;
                Show previous = live();
                if (previous != null) {
                    boolean ended = previous.end(
                            previous.session.equals(session) ? null : "stopped");
                    if (ended && previous.video) sink.onStop();
                }
                endSlides();
                current = newShow("slideshow", session);
                current.requester = requester;
                current.cover = cover;
                slides = new SlideShow(this, channel, path, slideSeconds, theme, device, log);
                log.info("Slide show for session " + sessionLabel(session) + ": "
                        + slideSeconds + " s a photo, photos asked on the "
                        + MediaChannels.purposeLabel(channel) + " channel");
                slides.start();
            }
        });
        return true;
    }

    /**
     * Shows the next photo of {@code owner}; false when that show no longer has the screen,
     * in which case nothing is shown: a slide must never take the screen back.
     */
    synchronized boolean showSlide(SlideShow owner, Photo photo, int asset) {
        Show show = live();
        if (slides != owner || show == null) return false;
        log.info("Slide " + asset + ": " + photo);
        sink.onPhoto(photo);
        show.slideShown(asset);
        return true;
    }

    /** The sender had no more photos for {@code owner}: the screen is freed, and it is told. */
    synchronized void slidesFinished(SlideShow owner) {
        Show show = live();
        if (slides != owner || show == null) return;
        finish(show, "stopped");
    }

    private void endSlides() {
        if (slides != null) {
            slides.stop();
            slides = null;
        }
    }

    /** Keeps a photo the sender will ask to show later by its key. */
    void cachePhoto(Photo photo) { cache.put(photo); }

    /** The photo kept under {@code assetKey}, or null. */
    Photo cachedPhoto(String assetKey) { return cache.get(assetKey); }

    /** Lets go of the photos kept for later; returns how many bytes they were. */
    long forgetCachedPhotos() { return cache.clear(); }

    /**
     * A session sets up its screen stream and takes the screen. Called by the receiver
     * while it holds the takeover, before the stream opens.
     */
    synchronized void yieldScreen() {
        queue.started();
        Show show = live();
        if (show == null) return;
        log.info("Mirroring takes the screen from the " + show.kind() + " of session "
                + sessionLabel(show.session));
        finish(show, "stopped");
    }

    /**
     * A session opens, which brings sound, and may bring nothing else: a video ends, for it
     * is heard; a photo stays. Called by the receiver while it holds the takeover, before
     * the session is told to its sink, and again when the session sets up its audio stream:
     * a video may have started in between, beside a session that had no stream yet.
     */
    synchronized void yieldSound() {
        queue.started();
        Show show = live();
        // A video that had ended does not come back over the sound of a session.
        if (show == null && current != null && current.video) current = null;
        if (show == null || !show.video) return;
        log.info("A session takes the sound from the video of session " + sessionLabel(show.session));
        finish(show, "stopped");
    }

    /**
     * The host ends what is shown, for a viewer who dismissed it. Returns the device that
     * handed over the video that ended, as {@link SenderDevice} reads it; null for a photo,
     * whose device is never kept ({@link Show#device}), for a video that named no device, and
     * when nothing was shown, unless the host kept a clip from {@code keptDevice}.
     */
    synchronized String stopByHost(String keptDevice) {
        queue.started();
        Show show = live();
        if (show == null) return SenderDevice.of(keptDevice);
        log.info("The host ended the " + show.kind() + " of session " + sessionLabel(show.session));
        String device = show.device;
        finish(show, "stopped");
        return device;
    }

    /** The receiver closes: the screen is freed, nobody is told, and nothing is shown again. */
    synchronized void close() {
        closed = true;
        Show show = live();
        if (show != null) finish(show, null);
    }

    private boolean refusedAfterClose(String what) {
        if (closed) log.info("The receiver is closed: the " + what + " is not shown");
        return closed;
    }

    /** Ends {@code show} and frees the screen; {@code state} is told to its sender if not null. */
    private void finish(Show show, String state) {
        finish(show, state, false);
    }

    /** The same, {@code takenBack} by its sender itself: {@link PlaybackSink#onTakenBack}. */
    private void finish(Show show, String state, boolean takenBack) {
        endSlides();
        if (!show.end(state)) return;
        if (show.video && takenBack) {
            sink.onTakenBack();
        } else if (show.video) {
            sink.onStop();
        } else {
            sink.onPhotoCleared();
        }
        current = null;
        receiver.giveScreenBack(show.cover);
    }

    /** A new show of {@code category} for {@code session}, under the next number. */
    private Show newShow(String category, String session) {
        queue.started();
        return new Show(category, session, ++shows, receiver, channels, requests, turns, log);
    }

    /** The show on screen, or null: one its host reported over no longer counts. */
    private Show live() {
        return current != null && !current.isOver() ? current : null;
    }

    private Show video(String session, String what) {
        Show show = live();
        if (show != null && show.video && show.session.equals(session)) return show;
        log.info(what + " for session " + sessionLabel(session) + " finds no video of its own");
        return null;
    }

    /** Opens a channel for the sender's purpose, replacing the previous one for that purpose. */
    ReverseChannel openChannel(String session, String purpose, Runnable hangUp) {
        return opened.openChannel(session, purpose, hangUp);
    }

    /** The sender of {@code session} asked for something: it is there. */
    void senderAsked(String session) {
        opened.senderAsked(session);
    }

    /** Keeps an idle channel while its sender is on screen or has asked for something recently. */
    boolean keepsChannel(ReverseChannel channel) {
        return opened.keepsChannel(channel);
    }

    /**
     * Whether the connection {@code requester} stands for is spared the idle limit: only
     * the one whose request put on screen what is there now, and whose sender shows with a
     * channel that it is there. It looks at its photo and has nothing to ask meanwhile.
     */
    synchronized boolean keepsRequester(Object requester) {
        Show show = live();
        return show != null && show.requester == requester && channels.has(show.session);
    }

    /**
     * The connection {@code requester} stands for is over. A photo it put on screen, whose
     * session has no channel, has nothing else to show that its sender is still there: it
     * goes with the connection, the idle limit having closed it or the sender. With a
     * channel the photo lasts as long as the channel: see {@link #channelClosed}.
     */
    synchronized void requesterGone(Object requester) {
        Show show = live();
        if (show == null || show.video || show.requester != requester
                || channels.has(show.session)) {
            return;
        }
        log.info("The photo of session " + sessionLabel(show.session)
                + " goes with the connection that sent it");
        finish(show, null);
    }

    /** The session of what is on screen, or null. */
    private synchronized String screenSession() {
        Show show = live();
        return show == null ? null : show.session;
    }

    /**
     * A channel of a session closed. A photo exists only as long as its sender shows it, so
     * it goes with the last channel of its session: while another is open the sender is
     * still there. (A photo of a session that never had a channel goes with its connection:
     * see {@link #requesterGone}.) A video goes when its sender closes the last channel
     * itself; it stays when the channel only broke.
     */
    void channelClosed(ReverseChannel channel) {
        opened.channelClosed(channel);
        synchronized (this) {
            if (!channels.has(channel.sessionId())) queue.forget(channel.sessionId());
        }
    }

    /** A deliberately closed sender channel ends playback; a broken channel does not. */
    private synchronized void videoLeftBySender(String session) {
        Show show = live();
        if (show != null && show.video && show.session.equals(session)
                && !channels.has(session)) {
            log.info("The video of session " + sessionLabel(session)
                    + " stops: its sender closed its channel");
            finish(show, null, true);
        }
    }

    private synchronized void photoLostItsChannels(String session) {
        Show show = live();
        if (show != null && !show.video && show.session.equals(session)
                && !channels.has(session)) {
            log.info("The photo of session " + sessionLabel(session) + " goes with its sender");
            finish(show, null);
        }
    }

    static String sessionLabel(String session) {
        return session.isEmpty() ? "(unnamed)" : "(present)";
    }
}
