package tv.mooncast.receiver.music;

import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackPlaybackState;

/**
 * The playback the sender accepted to go to, for the viewer's next toggle only, until the
 * sender says it. An iPhone answers an order within 10 to 50 ms, and says "playing" or
 * "paused" 45 to 680 ms after the order: a toggle in between, read from the state still said,
 * repeated the order the sender had just taken, and did nothing. Nothing drawn reads this.
 *
 * <p>An accepted PLAY or PAUSE stands for {@link #STANDS_MS}, the first {@link #BOUNCE_MS} of
 * which repeat it, and an accepted PLAY_PAUSE inverts the one that stands, if any. The sender's
 * state that agrees ends it; one that does not is a late word on what came before the order,
 * and leaves it until its time is over. So does an order that was not accepted. A stream that
 * opens or closes ends it.
 *
 * <p>Knows nothing of Android; used from the main thread only.
 */
final class OrderedState {
    /**
     * How long an accepted order stands unanswered: longer than the slowest answer, 680 ms,
     * and as long as {@link HeldPause} takes a "paused" for the answer to an order.
     */
    static final long STANDS_MS = HeldPause.BURST_MS;
    /**
     * A press this soon after the acceptance is the same press twice, not a second decision:
     * it repeats the order, which changes nothing.
     */
    static final long BOUNCE_MS = 80;

    private boolean standing;
    private boolean paused;
    private long acceptedNs;

    /** The sender accepted the viewer's order. */
    void accepted(MusicCommand command, long nowNs) {
        if (command == MusicCommand.PLAY || command == MusicCommand.PAUSE) {
            standing = true;
            paused = command == MusicCommand.PAUSE;
        } else if (command == MusicCommand.PLAY_PAUSE) {
            standing = standing && elapsedMs(nowNs) < STANDS_MS;
            paused = !paused;
        } else {
            return;
        }
        acceptedNs = nowNs;
    }

    /** The order a toggle is to send, or null when the sender's own state says it. */
    MusicCommand toggle(long nowNs) {
        long elapsed = elapsedMs(nowNs);
        if (!standing || elapsed >= STANDS_MS) return null;
        boolean pause = elapsed < BOUNCE_MS ? paused : !paused;
        return pause ? MusicCommand.PAUSE : MusicCommand.PLAY;
    }

    void said(TrackPlaybackState state) {
        if (paused == (state != TrackPlaybackState.PLAYING)) forget();
    }

    void forget() { standing = false; }

    private long elapsedMs(long nowNs) { return (nowNs - acceptedNs) / 1_000_000; }
}
