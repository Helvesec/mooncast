package tv.mooncast.receiver.harness;

import java.util.HashSet;
import java.util.Set;

/**
 * Which audio frames the network "loses" between the test sender and the receiver, whether the
 * sender sends them again when the receiver asks, at once or only when asked a second time,
 * and whether a frame that seemed lost turns up after all, late.
 */
public final class AudioLoss {
    /** Every frame arrives. */
    public static final AudioLoss NONE = new AudioLoss(new HashSet<>(), 0, true, 0, false);

    private final Set<Long> frames;
    private final int period;
    private final boolean resend;
    private final int lateness;
    private final boolean firstRequestLost;

    private AudioLoss(Set<Long> frames, int period, boolean resend, int lateness,
            boolean firstRequestLost) {
        this.frames = frames;
        this.period = period;
        this.resend = resend;
        this.lateness = lateness;
        this.firstRequestLost = firstRequestLost;
    }

    /** Loses the frames with these indexes, counted from zero at the start of the stream. */
    public static AudioLoss ofFrames(boolean resendOnRequest, long... frameIndexes) {
        Set<Long> frames = new HashSet<>();
        for (long index : frameIndexes) frames.add(index);
        return new AudioLoss(frames, 0, resendOnRequest, 0, false);
    }

    /**
     * Holds the frames with these indexes back by {@code lateness} frames instead of losing
     * them. The receiver misses them, asks, and gets them again; then the originals arrive.
     * A frame less than {@code lateness} frames from the end of the stream never arrives.
     */
    public static AudioLoss late(int lateness, long... frameIndexes) {
        if (lateness < 1) throw new IllegalArgumentException("A late frame is at least 1 late");
        Set<Long> frames = new HashSet<>();
        for (long index : frameIndexes) frames.add(index);
        return new AudioLoss(frames, 0, true, lateness, false);
    }

    /** Loses one frame in every {@code period}, never the first of the stream. */
    public static AudioLoss everyNth(int period, boolean resendOnRequest) {
        if (period < 2) throw new IllegalArgumentException("A loss period is at least 2 frames");
        return new AudioLoss(new HashSet<>(), period, resendOnRequest, 0, false);
    }

    /**
     * The same losses on a network that also loses the first request the receiver makes for
     * each frame, or its answer: a frame is sent again only when it is asked for a second
     * time, and each time after that.
     */
    public AudioLoss losingFirstRequests() {
        return new AudioLoss(frames, period, resend, lateness, true);
    }

    boolean loses(long frameIndex) {
        if (period > 0 && frameIndex % period == period - 1) return true;
        return frames.contains(frameIndex);
    }

    boolean resendsOnRequest() { return resend; }

    /** True when the first request that names a frame brings nothing back. */
    boolean losesFirstRequest() { return firstRequestLost; }

    /** True when the original of a withheld frame is sent after all, {@link #lateness()} late. */
    boolean arrivesLate(long frameIndex) {
        return lateness > 0 && frames.contains(frameIndex);
    }

    /** By how many frames a late original trails its place in the stream. */
    int lateness() { return lateness; }
}
