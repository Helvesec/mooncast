package tv.mooncast.receiver.playback;

/**
 * Predicts when a sample written to the audio output will be heard. The output reports, now
 * and then, which of its frames was presented at which instant; between two reports the
 * prediction runs on the sample rate.
 *
 * <p>Frames are counted from the start of the output or its last flush: the frame index of a
 * sample is the number of frames written before it.
 */
public final class AudioOutputTimeline {
    /** Used until the output has been measured: a common figure for a mixer and an HDMI link. */
    static final long ASSUMED_LATENCY_NS = 60_000_000L;
    /** A report older than this no longer describes an output that may have paused since. */
    static final long REPORT_VALID_NS = 3_000_000_000L;

    private final int sampleRate;
    private double speed = 1.0;
    private boolean reported;
    private long reportedFrame;
    private long reportedTimeNs;
    private long latencyNs = ASSUMED_LATENCY_NS;
    private boolean latencyMeasured;

    public AudioOutputTimeline(int sampleRate) {
        if (sampleRate <= 0) throw new IllegalArgumentException("Sample rate must be positive");
        this.sampleRate = sampleRate;
    }

    /**
     * Takes a report from the output.
     *
     * @param presentedFrame index of a frame that has been presented
     * @param presentedTimeNs the {@link System#nanoTime()} at which it was presented
     * @param consumedFrames how many frames the output has taken out of its buffer so far
     * @param writtenFrames how many frames have been written to the output so far
     * @param nowNs the current {@link System#nanoTime()}
     */
    public void onReport(long presentedFrame, long presentedTimeNs, long consumedFrames,
            long writtenFrames, long nowNs) {
        reported = true;
        reportedFrame = presentedFrame;
        reportedTimeNs = presentedTimeNs;
        // An output with nothing left in its buffer is emptying its pipeline: what is still on
        // the way is then less than the latency, and says nothing about it.
        if (consumedFrames >= writtenFrames) return;
        long presentedNow = presentedFrame + framesIn(nowNs - presentedTimeNs);
        long inFlight = consumedFrames - presentedNow;
        if (inFlight < 0) return;
        // Frames taken from the buffer but not heard yet are on their way through the mixer
        // and the device: their duration is the latency of the output itself. The count moves
        // in mixer bursts, hence the smoothing.
        long measured = durationNs(inFlight);
        latencyNs = latencyMeasured ? latencyNs + (measured - latencyNs) / 4 : measured;
        latencyMeasured = true;
    }

    /**
     * A compatible stream resumes on a new output. Its predecessor's measured latency is a
     * better starting guess than the default; no report or frame count survives the stream.
     * The first measurement of this output replaces the guess without smoothing it.
     */
    void rememberLatency(long rememberedNs) {
        if (!latencyMeasured && rememberedNs > 0) latencyNs = rememberedNs;
    }

    /** The output was flushed: frame indexes start again and earlier reports are void. */
    public void onFlush() { reported = false; }

    /** The output now plays {@code factor} times faster than the sample rate says. */
    public void setSpeed(double factor) {
        if (!(factor > 0)) throw new IllegalArgumentException("Speed must be positive");
        speed = factor;
    }

    /** How long an empty output takes to present a sample; an assumption until measured. */
    public long latencyNs() { return latencyNs; }

    public boolean latencyMeasured() { return latencyMeasured; }

    /**
     * The {@link System#nanoTime()} at which the frame written at {@code frameIndex} will be
     * heard, if it is written now.
     *
     * @param consumedFrames how many frames the output has taken out of its buffer so far
     */
    public long presentationNs(long frameIndex, long consumedFrames, long nowNs) {
        long whenEmptyNs = nowNs + latencyNs;
        long buffered = Math.max(0, frameIndex - consumedFrames);
        if (!reported || nowNs - reportedTimeNs > REPORT_VALID_NS) {
            return whenEmptyNs + durationNs(buffered);
        }
        long byReportNs = reportedTimeNs + durationNs(frameIndex - reportedFrame);
        // While frames wait in the buffer the report alone gives the answer. Once the buffer
        // ran dry the report points at an instant already gone, and the latency decides.
        return buffered > 0 ? byReportNs : Math.max(byReportNs, whenEmptyNs);
    }

    /**
     * Whether {@link #presentationNs} tells from what the output reported: it has a report
     * that still holds, and frames wait in the buffer behind the one reported. Otherwise the
     * answer rests on the latency, assumed or remembered, of an output that is starting.
     */
    public boolean toldByReport(long frameIndex, long consumedFrames, long nowNs) {
        return reported && nowNs - reportedTimeNs <= REPORT_VALID_NS
                && frameIndex > consumedFrames;
    }

    private long durationNs(long frames) {
        return Math.round(frames * 1e9 / (sampleRate * speed));
    }

    private long framesIn(long durationNs) {
        return Math.round(durationNs * (sampleRate * speed) / 1e9);
    }
}
