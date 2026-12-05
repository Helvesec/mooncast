package tv.mooncast.receiver.music;

/** A returned screen awaits its first sound; MusicClosure owns its ordinary closing deadline. */
final class SongScreenWait {
    private final SaidTrack.Later later;
    private final Runnable close;
    private int turn;
    private boolean waiting;

    SongScreenWait(SaidTrack.Later later, Runnable close) {
        this.later = later;
        this.close = close;
    }

    /** This special transition ends even when MusicClosure keeps a declared pause. */
    void begin() {
        int now = ++turn;
        waiting = true;
        later.after(() -> { if (turn == now) waiting = false; }, NowPlaying.CLOSE_DELAY_MS);
    }

    boolean cancel() {
        ++turn;
        boolean wasWaiting = waiting;
        waiting = false;
        return wasWaiting;
    }

    boolean waiting() { return waiting; }

    void expire() {
        if (!waiting) return;
        cancel();
        close.run();
    }
}
