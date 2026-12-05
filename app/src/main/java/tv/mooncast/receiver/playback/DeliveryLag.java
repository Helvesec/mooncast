package tv.mooncast.receiver.playback;

import java.util.Arrays;

/**
 * Tells how long after its sender time the sound of a stream is usually handed over by the
 * network: negative for a sender that stamps its sound ahead of sending it. The playback
 * delay is raised on that figure, and lowered again only slowly, so it must describe the
 * way the sound comes and not one moment of it. The pictures are counted the same way, by the
 * instant they leave the decoder: see {@link ArrivalLateness}.
 *
 * <p>Sound that was held up comes all at once: a second of it that waited for the sender to
 * say when it is due, or everything sent while this device stalled. Most of those frames are
 * past their deadline, and counted one by one they would outnumber the frames of several
 * seconds of ordinary sound; yet a longer delay cures nothing for them, the hold-up is over
 * when they come. So time is counted, not frames: each tenth of a second in which sound was
 * handed over weighs the same, by the worst of its frames, and the usual lag is the median of
 * the last three seconds of them. A burst is one such slice, or two.
 *
 * <p>More slices than those three seconds may be remembered, for a rule that must tell a
 * moment from the way a stream comes over a longer time: see {@link #allButNs}.
 *
 * <p>Used from one thread, the one of its medium.
 */
final class DeliveryLag {
    static final long SLICE_NS = 100_000_000L;
    static final int SLICES = 30;
    /** Frames that must each have come on their own before a start counts as steady. */
    static final int STEADY_START_FRAMES = 4;

    private final long frameNs;
    private final long[] worstNs;
    /** Where the slice in progress is kept; meaningless while {@link #kept} is zero. */
    private int latest;
    private int kept;
    private long slice;
    private long slices;
    private long frames;
    private long lastDeliveredNs;
    private boolean bursts;

    /**
     * @param frameNs how long the sound of one frame lasts; zero for pictures, which come at
     *        no pace known beforehand: none of them then counts as on the heels of another
     */
    DeliveryLag(long frameNs) {
        this(frameNs, SLICES);
    }

    /**
     * @param remembered how many slices are remembered for {@link #allButNs}: the
     *        {@link #SLICES} the usual lag is taken from, or more
     */
    DeliveryLag(long frameNs, int remembered) {
        if (remembered < SLICES) throw new IllegalArgumentException("Too few slices");
        this.frameNs = frameNs;
        worstNs = new long[remembered];
    }

    /**
     * Takes one frame.
     *
     * @param deliveredNs the {@link System#nanoTime()} at which the network handed it over
     * @param lagNs that instant minus the one its sender time stands for on this device
     */
    void add(long deliveredNs, long lagNs) {
        // Sound comes at the pace it is played at, or it was held up somewhere.
        if (frames++ > 0 && deliveredNs - lastDeliveredNs < frameNs / 2) bursts = true;
        lastDeliveredNs = deliveredNs;
        long index = Math.floorDiv(deliveredNs, SLICE_NS);
        if (kept > 0 && index == slice) {
            worstNs[latest] = Math.max(worstNs[latest], lagNs);
            return;
        }
        slice = index;
        slices++;
        latest = (latest + 1) % worstNs.length;
        worstNs[latest] = lagNs;
        if (kept < worstNs.length) kept++;
    }

    /** Forgets everything: the sound that follows comes in another way. */
    void clear() {
        kept = 0;
        slices = 0;
        frames = 0;
        bursts = false;
    }

    boolean known() { return kept > 0; }

    /** How many slices of time had sound handed over in them since the last clear. */
    long slices() { return slices; }

    /**
     * True when enough frames came since the last clear and each came on its own, none on
     * the heels of another. The usual lag is then the lag of every one of them, and is known
     * without waiting for seconds of it.
     */
    boolean steadyFromTheStart() { return frames >= STEADY_START_FRAMES && !bursts; }

    /**
     * The lag of the usual slice of the last three seconds, by its worst frame; needs
     * {@link #known()}.
     */
    long usualNs() {
        long[] sorted = sorted(Math.min(kept, SLICES));
        return sorted[(sorted.length - 1) / 2];
    }

    /**
     * The lag that the slices of the last three seconds stay within by their worst frame,
     * but for one in ten of them: what the stream must be left time for before any is taken
     * back from it. A burst is among the slices left aside. Needs {@link #known()}.
     */
    long highNs() {
        long[] sorted = sorted(Math.min(kept, SLICES));
        return sorted[sorted.length - 1 - sorted.length / 10];
    }

    /**
     * The lag that all the slices remembered stay within by their worst frame, but for the
     * {@code aside} latest of them; the lag of the earliest slice when no more than that
     * are remembered. Needs {@link #known()}.
     */
    long allButNs(int aside) {
        long[] sorted = sorted(kept);
        return sorted[Math.max(0, kept - 1 - aside)];
    }

    /** The worst lags of the {@code count} slices that came last, in ascending order. */
    private long[] sorted(int count) {
        if (kept == 0) throw new IllegalStateException("No frame was handed over yet");
        long[] sorted = new long[count];
        for (int i = 0; i < count; i++) {
            sorted[i] = worstNs[(latest - i + worstNs.length) % worstNs.length];
        }
        Arrays.sort(sorted);
        return sorted;
    }
}
