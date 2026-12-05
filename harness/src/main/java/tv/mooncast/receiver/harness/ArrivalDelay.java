package tv.mooncast.receiver.harness;

/**
 * How much later than its turn a picture or an audio frame of the test sender leaves: what
 * a network, or a sender short of time, adds between the instant a medium is stamped for
 * and the instant it reaches the receiver. The stamps stay those of the turns, so what is
 * held back arrives that much later against its own sender time.
 *
 * <p>Three things can be added, alone or together. A jitter holds each picture or frame back
 * by a time of its own, between nothing and a maximum: an iPhone that mirrors over Wi-Fi was
 * measured to hand its pictures over 2 to 94 ms after the instant they are stamped with. A
 * late spell holds everything back by a fixed time between two instants of the stream: a
 * network that is busy for a while, once or again and again at a fixed interval. A stall lets nothing leave for a time, after which all
 * that was held back leaves at once: a freeze.
 *
 * <p>The jitter of a given picture is always the same, so that two runs send alike.
 */
public final class ArrivalDelay {
    /** Everything leaves at its turn. */
    public static final ArrivalDelay NONE = new ArrivalDelay(0, 0, 0, 0, 0, 0, 0);

    private final long jitterNs;
    private final long lateNs;
    private final long lateFromNs;
    private final long lateUntilNs;
    /** From the start of one late spell to the start of the next, or zero for one spell. */
    private final long lateEveryNs;
    private final long stallAtNs;
    private final long stallNs;

    private ArrivalDelay(long jitterNs, long lateNs, long lateFromNs, long lateUntilNs,
            long lateEveryNs, long stallAtNs, long stallNs) {
        this.jitterNs = jitterNs;
        this.lateNs = lateNs;
        this.lateFromNs = lateFromNs;
        this.lateUntilNs = lateUntilNs;
        this.lateEveryNs = lateEveryNs;
        this.stallAtNs = stallAtNs;
        this.stallNs = stallNs;
    }

    /** Holds each picture or frame back by a time of its own, {@code maximumNs} at the most. */
    public ArrivalDelay jitter(long maximumNs) {
        if (maximumNs < 0) throw new IllegalArgumentException("A jitter cannot be negative");
        return new ArrivalDelay(maximumNs, lateNs, lateFromNs, lateUntilNs, lateEveryNs,
                stallAtNs, stallNs);
    }

    /**
     * Holds back by {@code byNs} what has its turn from {@code fromNs} on and before
     * {@code untilNs}, both counted from the start of the stream.
     */
    public ArrivalDelay late(long byNs, long fromNs, long untilNs) {
        if (byNs < 0 || fromNs < 0 || untilNs < fromNs) {
            throw new IllegalArgumentException("A late spell goes forward in time");
        }
        return new ArrivalDelay(jitterNs, byNs, fromNs, untilNs, 0, stallAtNs, stallNs);
    }

    /**
     * Makes the late spell come again: a new one starts {@code everyNs} after the start of
     * the one before, for as long as the stream lasts.
     */
    public ArrivalDelay lateEvery(long everyNs) {
        if (lateNs <= 0 || lateUntilNs == Long.MAX_VALUE || everyNs <= lateUntilNs - lateFromNs) {
            throw new IllegalArgumentException("A late spell that comes again ends before the next");
        }
        return new ArrivalDelay(jitterNs, lateNs, lateFromNs, lateUntilNs, everyNs, stallAtNs,
                stallNs);
    }

    /**
     * Lets nothing leave from {@code atNs}, counted from the start of the stream, for
     * {@code forNs}: what would have left meanwhile leaves when the stall ends.
     */
    public ArrivalDelay stall(long atNs, long forNs) {
        if (atNs < 0 || forNs < 0) {
            throw new IllegalArgumentException("A stall goes forward in time");
        }
        return new ArrivalDelay(jitterNs, lateNs, lateFromNs, lateUntilNs, lateEveryNs, atNs,
                forNs);
    }

    /** True when everything leaves at its turn. */
    public boolean none() {
        return jitterNs == 0 && lateNs == 0 && stallNs == 0;
    }

    /**
     * How long after its turn a picture or frame leaves.
     *
     * @param index its place in its stream, from zero
     * @param turnNs when its turn comes, counted from the start of the stream
     */
    public long heldNs(long index, long turnNs) {
        long held = jitterNs == 0 ? 0 : Math.floorMod(scrambled(index), jitterNs + 1);
        if (lateNs > 0 && inALateSpell(turnNs)) held += lateNs;
        long leavesNs = turnNs + held;
        if (stallNs > 0 && leavesNs >= stallAtNs && leavesNs < stallAtNs + stallNs) {
            held = stallAtNs + stallNs - turnNs;
        }
        return held;
    }

    private boolean inALateSpell(long turnNs) {
        if (turnNs < lateFromNs) return false;
        if (lateEveryNs == 0) return turnNs < lateUntilNs;
        return (turnNs - lateFromNs) % lateEveryNs < lateUntilNs - lateFromNs;
    }

    /** A number that looks drawn at random, the same for the same index. */
    private static long scrambled(long index) {
        long z = (index + 1) * 0x9e3779b97f4a7c15L;
        z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
        z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
        return z ^ (z >>> 31);
    }
}
