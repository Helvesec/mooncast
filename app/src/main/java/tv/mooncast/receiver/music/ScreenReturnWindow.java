package tv.mooncast.receiver.music;

import java.util.function.LongSupplier;

/**
 * The absolute end of a seen video's ten-second music return, on its presenter's clock.
 * Passing the clock with the deadline avoids comparing elapsed realtime with music's nanoTime.
 * Keeping its screen delays the handover, never this deadline.
 */
public final class ScreenReturnWindow {
    static final long DURATION_MS = 10_000;
    private final LongSupplier nowMs;
    private final long untilMs;

    /** Captured once when the video ends, before its screen may wait for what follows. */
    public ScreenReturnWindow(LongSupplier nowMs) {
        this.nowMs = nowMs;
        untilMs = nowMs.getAsLong() + DURATION_MS;
    }

    long remainingMs() { return Math.max(0, untilMs - nowMs.getAsLong()); }
}
