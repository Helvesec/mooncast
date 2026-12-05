package tv.mooncast.receiver.media;

/**
 * Where a jump of the viewer goes: {@link #STEP_MS} back or on from where the video is,
 * and never out of what there is to move in.
 *
 * <ul>
 * <li>A jump back stops at the beginning; in a stream that is still being made, at the
 * first thing the stream still keeps. A player may stand before that: it plays what it
 * loaded before the stream let go of it, or was paused for long. There is then nothing
 * earlier left to see, and a jump back goes nowhere: it never moves a video on.</li>
 * <li>A jump on stops {@link #SHORT_OF_END_MS} before the end of what has one. A video
 * ends by being played to its end, not by a key held a moment too long, which would
 * close its screen under the viewer's thumb; from there on a jump goes nowhere.</li>
 * <li>In a stream that is still being made a jump on stops where the stream is played
 * live: nothing later is made yet.</li>
 * <li>A jump on that would gain less than {@link #LEAST_GAIN_MS} goes nowhere: every
 * move costs the video a moment without pictures, and a stream played live would pay it
 * at each press of a key that has nothing to give.</li>
 * <li>When the player cannot say where a move may go, a jump goes nowhere.</li>
 * </ul>
 *
 * <p>All positions are counted as the sender reads them ({@link StreamClock}).
 */
public final class Jumps {
    /** How far one jump goes. */
    public static final long STEP_MS = 10_000;
    /** How much of a video is left to play after the last jump on. */
    public static final long SHORT_OF_END_MS = 1_000;
    /** The least a jump on must gain to be made. */
    public static final long LEAST_GAIN_MS = 1_000;

    private Jumps() {}

    /**
     * @param forward on, as opposed to back
     * @param positionMs where the video is
     * @param earliestMs the earliest position a move may go to
     * @param latestMs the latest one; less than {@code earliestMs} when the player knows none
     * @param ends the video has an end, which is at {@code latestMs}
     * @return the position to move to; {@code positionMs} itself when there is nowhere to go
     */
    static long target(boolean forward, long positionMs, long earliestMs, long latestMs,
            boolean ends) {
        return target(forward, positionMs, earliestMs, latestMs, ends, STEP_MS);
    }

    static long target(boolean forward, long positionMs, long earliestMs, long latestMs,
            boolean ends, long stepMs) {
        if (latestMs < earliestMs) return positionMs;
        if (!forward) return Math.min(positionMs, Math.max(earliestMs, positionMs - stepMs));
        long last = ends ? latestMs - SHORT_OF_END_MS : latestMs;
        long to = Math.min(Math.max(positionMs + stepMs, earliestMs), last);
        return to - positionMs < LEAST_GAIN_MS ? positionMs : to;
    }

    /**
     * Where a touch of the bar goes ({@link HudTouch}): that point of the length, within
     * what the player says, and as a jump on no closer to the end than
     * {@link #SHORT_OF_END_MS}.
     *
     * @param thousandths how far along the bar, in thousandths of its length
     * @param positionMs where the video is
     * @param durationMs the length of the video; 0 or less for one without an end
     * @param earliestMs the earliest position a move may go to
     * @param latestMs the latest one; less than {@code earliestMs} when the player knows none
     * @return the position to move to; {@code positionMs} itself when there is nowhere to go
     */
    static long at(int thousandths, long positionMs, long durationMs, long earliestMs,
            long latestMs) {
        if (durationMs <= 0 || latestMs < earliestMs) return positionMs;
        long point = durationMs * thousandths / 1000;
        long last = Math.max(earliestMs, Math.min(latestMs, durationMs) - SHORT_OF_END_MS);
        return Math.max(earliestMs, Math.min(point, last));
    }
}
