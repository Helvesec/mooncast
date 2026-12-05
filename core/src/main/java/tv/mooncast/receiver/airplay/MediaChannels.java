package tv.mooncast.receiver.airplay;

import static tv.mooncast.receiver.airplay.MediaPlayback.sessionLabel;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The channels the senders of media turned around, for {@link MediaPlayback}: opening one,
 * noting which sender asked for something, and what the end of one takes with it. It holds
 * no lock of its own and never takes that of the playback: each of the three calls it makes
 * back into the playback takes it, one at a time. It serves the threads of the connections
 * that open a channel, ask for something or see a channel end.
 */
final class MediaChannels {
    /**
     * How many idle limits a channel lasts whose session shows nothing and asked nothing:
     * five minutes with the default limit. A sender that is there asks for something now
     * and then; one that left without a word must not hold its threads for ever.
     */
    private static final int QUIET_LIMITS = 10;

    /** The channels senders turned around, which the playback and its shows ask too. */
    private final ReverseChannels channels;
    /** What videos asked their senders for and still wait for. */
    private final SenderRequests requests;
    private final AirPlayReceiver receiver;
    private final ReceiverLog log;
    private final PlaybackSink sink;
    /** The session of what is on screen, or null: the playback's, under its lock. */
    private final Supplier<String> screenSession;
    /** Ends the photo of a session that has no channel left, under the playback's lock. */
    private final Consumer<String> photoLostItsChannels;
    /** Ends the video of a session whose sender closed its last channel, the same way. */
    private final Consumer<String> videoLeftBySender;

    MediaChannels(ReverseChannels channels, SenderRequests requests, AirPlayReceiver receiver,
            ReceiverLog log, Supplier<String> screenSession,
            Consumer<String> photoLostItsChannels, Consumer<String> videoLeftBySender,
            PlaybackSink sink) {
        this.channels = channels;
        this.requests = requests;
        this.receiver = receiver;
        this.log = log;
        this.sink = sink;
        this.screenSession = screenSession;
        this.photoLostItsChannels = photoLostItsChannels;
        this.videoLeftBySender = videoLeftBySender;
    }

    /** See {@link MediaPlayback#openChannel}. */
    ReverseChannel openChannel(String session, String purpose, Runnable hangUp) {
        ReverseChannel channel = new ReverseChannel(session, ReverseChannels.purpose(purpose),
                log, hangUp, receiver.bodies());
        List<ReverseChannel> dropped = channels.add(channel, screenSession.get(),
                System.nanoTime());
        log.info("Channel opened for session " + sessionLabel(session) + " ("
                + purposeLabel(channel) + ")");
        for (ReverseChannel old : dropped) {
            log.info("Channel of session " + sessionLabel(old.sessionId()) + " (" + purposeLabel(old)
                    + ") hung up: " + (old.sessionId().equals(session)
                            && old.purpose().equals(channel.purpose())
                            ? "its sender opened another" : "too many channels are open"));
            old.hangUp();
            photoLostItsChannels.accept(old.sessionId());
            requestsLostTheirChannel(old);
        }
        return channel;
    }

    /** See {@link MediaPlayback#senderAsked}. */
    void senderAsked(String session) {
        channels.touch(session, System.nanoTime());
    }

    /** See {@link MediaPlayback#keepsChannel}. */
    boolean keepsChannel(ReverseChannel channel) {
        return channel.sessionId().equals(screenSession.get()) || channels.askedWithin(
                channel, QUIET_LIMITS * receiver.config().idleLimitMs * 1_000_000L,
                System.nanoTime());
    }

    /** See {@link MediaPlayback#channelClosed}. */
    void channelClosed(ReverseChannel channel) {
        // Not among the channels any more: it was hung up, and that was dealt with then.
        if (!channels.remove(channel)) return;
        String session = channel.sessionId();
        log.info("Channel of session " + sessionLabel(session) + " (" + purposeLabel(channel) + ") closed");
        photoLostItsChannels.accept(session);
        if (channel.leftBySender()) videoLeftBySender.accept(session);
        requestsLostTheirChannel(channel);
        if (channel.leftBySender() && !channels.has(session)) sink.onSenderSessionEnded(session);
    }

    /** Names assigned by the protocol that are safe to report in the journal. */
    static String purposeLabel(ReverseChannel channel) {
        return switch (channel.purpose()) {
            case ReverseChannels.EVENT -> ReverseChannels.EVENT;
            case ReverseChannels.SLIDESHOW -> ReverseChannels.SLIDESHOW;
            default -> "other purpose";
        };
    }

    /**
     * {@code channel} is over, whatever ended it: closed by its sender, broken, silent for
     * too long, or hung up for another. A resource asked on it is given in a request of
     * the sender's own, on any connection, so the wait for it goes on while the sender
     * still has a channel open: it is there. Without one, nothing says it still is, and
     * the wait ends now instead of at its limit: that of every resource asked of it, those
     * included whose own channel ended earlier, while the sender had another.
     *
     * <p>Every resource asked before the sender is looked for, and none asked after: the
     * look and the refusals are two steps, and a sender that breaks its last channel may
     * turn another connection around between them and be asked on it. What is asked then
     * left on a channel that is open, and is not refused for one that never carried it.
     */
    private void requestsLostTheirChannel(ReverseChannel channel) {
        String session = channel.sessionId();
        // Read before the look, not after: read after it, the number would count in a
        // resource asked on a channel the sender turned around since the look.
        long lastAsked = requests.lastAsked();
        if (!channels.has(session)) requests.senderGone(session, lastAsked);
    }
}
