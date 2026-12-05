package tv.mooncast.receiver.music;

import java.util.function.BooleanSupplier;

/**
 * The deadline of music that no longer has a stream or a known paused track. Past it, the music
 * whose stream closed while its session goes on is paused ({@link #waitForStream}); the music
 * given back by its sender's video, or no longer identified, closes ({@link #waitForSound}).
 */
final class MusicClosure {
    private final SaidTrack.Later later;
    private final BooleanSupplier mayClose;
    private final Runnable close;
    private final Runnable pause;
    private int turn;
    private boolean pending;
    /** The pending deadline is that of a closed stream ({@link #waitForStream}). */
    private boolean forStream;
    private boolean keptPause;

    MusicClosure(SaidTrack.Later later, BooleanSupplier mayClose, Runnable close,
            Runnable pause) {
        this.later = later;
        this.mayClose = mayClose;
        this.close = close;
        this.pause = pause;
    }

    /** A new deadline supersedes the old one, including one from before an explicit resume. */
    void waitForSound() { arm(close); }

    /** The stream closed, or a pause ended without one: past the deadline, the music pauses. */
    void waitForStream() { arm(pause); }

    private void arm(Runnable past) {
        int now = ++turn;
        pending = true;
        forStream = past == pause;
        later.after(() -> {
            if (now != turn) return;
            pending = false;
            if (mayClose.getAsBoolean()) past.run();
        }, NowPlaying.CLOSE_DELAY_MS);
    }

    /** Losing a known identity after a held deadline must not keep an unknown track forever. */
    void changed(boolean knownPaused, boolean shownWithoutSound) {
        boolean noLongerKept = keptPause && !knownPaused;
        keptPause = knownPaused;
        if (noLongerKept && shownWithoutSound && !pending) waitForSound();
    }

    /**
     * A closed stream awaits its deadline: the screen and the card already say the music is
     * paused, and play/pause is to ask to play, as it does once the pause is held.
     */
    boolean awaitsStream() { return pending && forStream; }

    void cancel() {
        turn++;
        pending = false;
    }

    void forget() {
        cancel();
        keptPause = false;
    }
}
