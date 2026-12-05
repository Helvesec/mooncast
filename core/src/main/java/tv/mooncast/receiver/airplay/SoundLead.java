package tv.mooncast.receiver.airplay;

/**
 * How long before they are due the frames of a session's sound arrive, by the streams its sender
 * timed itself: what a stream it does not time is played with ({@link ArrivalTiming}). A sender
 * keeps one lead from one stream of music to the next. The sound of a mirrored screen has
 * another, which is not kept here.
 */
final class SoundLead {
    /**
     * A lead outside these is not the music's: the sound of a screen leaves 150 ms, and what is
     * due more than three seconds ahead leaves a player no room for more ({@link ArrivalLine}).
     */
    static final long LEAST_NS = 500_000_000L;
    static final long MOST_NS = 3_000_000_000L;
    /**
     * What a sender leaves that offered no usable latencies: the 77 175 samples an iPhone
     * offers at 44.1 kHz, between a least of 11 025 and a most of 88 200, and leaves.
     */
    static final long ASSUMED_NS = 1_750_000_000L;

    private volatile long shownNs = -1;

    /** A stream timed by its sender shows this lead; one that is not the music's is ignored. */
    void shown(long leadNs) {
        if (isMusic(leadNs)) shownNs = leadNs;
    }

    /** The lead shown last, else the one the offer of the stream gives. */
    long ns(long offeredNs) {
        long shown = shownNs;
        return shown >= 0 ? shown : offeredNs;
    }

    /** The lead the latencies of an offer give, in samples, or {@link #ASSUMED_NS}. */
    static long offered(long latencyMin, long latencyMax, int sampleRate) {
        if (latencyMin < 0 || latencyMax <= latencyMin || sampleRate <= 0
                || latencyMax > Integer.MAX_VALUE) return ASSUMED_NS;
        long leadNs = (latencyMax - latencyMin) * 1_000_000_000L / sampleRate;
        return isMusic(leadNs) ? leadNs : ASSUMED_NS;
    }

    private static boolean isMusic(long leadNs) {
        return leadNs >= LEAST_NS && leadNs <= MOST_NS;
    }
}
