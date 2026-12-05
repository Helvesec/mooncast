package tv.mooncast.receiver.media;

/** The size of a held seek, from the first key event, shared by music and local video. */
public final class SeekRhythm {
    private long startedAtMs;
    private long heldMs;
    private boolean started;

    /** A fresh press always starts at ten seconds, including a quick series of presses. */
    public void press(int repeats, long eventMs) {
        if (!started || repeats == 0) {
            started = true;
            startedAtMs = eventMs;
        }
        heldMs = Math.max(0, eventMs - startedAtMs);
    }

    public long heldMs() { return heldMs; }

    /** Unknown or short durations retain the ten-second minimum. */
    public static long stepMs(long heldMs, long durationMs) {
        long step = heldMs < 1_000 ? 10_000 : heldMs < 2_000 ? 20_000
                : heldMs < 3_000 ? 30_000 : 60_000;
        return Math.min(step, Math.max(Jumps.STEP_MS, durationMs / 10));
    }
}
