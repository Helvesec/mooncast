package tv.mooncast.receiver.airplay;

/**
 * Where the sender says its track is: how far in, how long in all, and when it said so. A
 * host relates an RTP anchor to the samples its output plays, independently of packet arrival.
 */
public final class TrackProgress {
    /** A track is never told longer than this: a day. A sender that says more is not believed. */
    public static final long MAX_DURATION_MS = 24L * 60 * 60 * 1000;
    /**
     * A position past the end of the track by more than this is not one of that track: its
     * length is then unknown. Less is a sender a moment late, and reads as the end.
     */
    static final long PAST_THE_END_MS = 5_000;

    /** What the positions say about their relation to the announced track. */
    public enum Range {
        /** No usable length, or a position outside it but within the sender's tolerance. */
        UNKNOWN,
        /** The position is between the announced beginning and end, inclusively. */
        IN_TRACK,
        /** The position is more than the tolerance past the announced end. */
        MISMATCH
    }

    /** From the beginning of the track, 0 to {@link #durationMs} when that is known. */
    public final long positionMs;
    /** The length of the track; 0 when the sender gave none that can be used. */
    public final long durationMs;
    /** {@link System#nanoTime()} when the sender said it. */
    public final long atNanoTime;
    /** The sample named by RTP-Info, or -1 when the request has no usable anchor. */
    public final long streamTimestamp;
    /** Samples per second for stream progress; 0 for a position reported by a local player. */
    public final int sampleRate;
    /** Retained even when an incompatible position makes the displayed length unknown. */
    public final Range range;

    public TrackProgress(long positionMs, long durationMs, long atNanoTime) {
        this(positionMs, durationMs, atNanoTime, -1, 0);
    }

    public TrackProgress(long positionMs, long durationMs, long atNanoTime,
            long streamTimestamp, int sampleRate) {
        this(positionMs, durationMs, atNanoTime, streamTimestamp, sampleRate,
                durationMs > 0 && durationMs <= MAX_DURATION_MS
                        && positionMs >= 0 && positionMs <= durationMs
                        ? Range.IN_TRACK : Range.UNKNOWN);
    }

    public TrackProgress(long positionMs, long durationMs, long atNanoTime,
            long streamTimestamp, int sampleRate, Range range) {
        this.range = range;
        this.streamTimestamp = streamTimestamp;
        this.sampleRate = sampleRate;
        this.positionMs = positionMs;
        this.durationMs = durationMs;
        this.atNanoTime = atNanoTime;
    }

    /**
     * Reads the three stream positions a sender gives: the beginning of the track, where it
     * is now and its end, each a count of samples that wraps at 2^32. A position well past
     * the end ({@link #PAST_THE_END_MS}) is kept, and the length is unknown: an iPhone said
     * the length of the track before for the sound of a video of its gallery, 350.5 s of
     * 319.0 s, and the card showed its bar full at the end of a track that played on
     * (18 November 2026).
     *
     * @param sampleRate samples per second of the stream the positions belong to
     */
    static TrackProgress fromStreamPositions(long start, long current, long end, int sampleRate,
            long nowNanoTime) {
        return fromStreamPositions(start, current, end, sampleRate, nowNanoTime, -1);
    }

    static TrackProgress fromStreamPositions(long start, long current, long end, int sampleRate,
            long nowNanoTime, long streamTimestamp) {
        long total = (end - start) & 0xffffffffL;
        long durationMs = total * 1000 / sampleRate;
        if (durationMs > MAX_DURATION_MS) durationMs = 0;
        long gone = (current - start) & 0xffffffffL;
        long positionMs = positionMs(gone, total, sampleRate, durationMs > 0);
        Range range = durationMs > 0 && gone <= total
                ? Range.IN_TRACK : Range.UNKNOWN;
        if (durationMs > 0 && positionMs - durationMs > PAST_THE_END_MS) {
            range = Range.MISMATCH;
            durationMs = 0;
        }
        if (durationMs > 0) {
            positionMs = Math.min(positionMs, durationMs);
        } else if (positionMs > MAX_DURATION_MS) {
            positionMs = 0;
        }
        return new TrackProgress(positionMs, durationMs, nowNanoTime, streamTimestamp,
                sampleRate, range);
    }

    /**
     * How far past the end of the track the sender says it is, in milliseconds, when that is
     * more than {@link #PAST_THE_END_MS}; 0 otherwise. The positions are those of
     * {@link #fromStreamPositions}.
     */
    static long pastTheEndMs(long start, long current, long end, int sampleRate) {
        long total = (end - start) & 0xffffffffL;
        long durationMs = total * 1000 / sampleRate;
        if (durationMs == 0 || durationMs > MAX_DURATION_MS) return 0;
        long gone = (current - start) & 0xffffffffL;
        long past = positionMs(gone, total, sampleRate, true) - durationMs;
        return past > PAST_THE_END_MS ? past : 0;
    }

    /** Where the track is from its beginning; one before the beginning is the beginning. */
    private static long positionMs(long gone, long total, int sampleRate, boolean knownLength) {
        // A valid track can occupy more than half the RTP circle. Its whole interval is
        // forward progress; outside it, the closest boundary distinguishes before from after.
        // Without usable bounds, a modulo timestamp can only choose the shorter signed distance.
        boolean before = knownLength
                ? gone > total && 0x1_0000_0000L - gone <= gone - total
                : gone >= 0x80000000L;
        return before ? 0 : gone * 1000 / sampleRate;
    }

    @Override public String toString() {
        return positionMs + " ms of " + durationMs + " ms";
    }
}
