package tv.mooncast.receiver.harness;

/**
 * The clock of the test sender. A real sender's clock has no relation to the receiver's: it
 * starts elsewhere and runs at a slightly different rate. Both are adjustable here, and since
 * the sender under test lives in the same JVM as the receiver, a test can ask this clock for
 * the exact offset the receiver should have found.
 */
public final class FakeClock {
    private final long originLocalNs = System.nanoTime();
    private final long startNs;
    private final double driftPpm;

    /**
     * @param startNs what this clock reads now; it must stay positive, as the wire carries
     *     unsigned timestamps
     * @param driftPpm how much faster than {@link System#nanoTime()} this clock runs, in parts
     *     per million; negative runs slower
     */
    public FakeClock(long startNs, double driftPpm) {
        if (startNs < 0) throw new IllegalArgumentException("A sender clock starts at or after zero");
        this.startNs = startNs;
        this.driftPpm = driftPpm;
    }

    public long nowNs() { return at(System.nanoTime()); }

    /** What this clock reads when {@link System#nanoTime()} returns {@code localNanoTime}. */
    public long at(long localNanoTime) {
        long elapsed = localNanoTime - originLocalNs;
        return startNs + elapsed + Math.round(elapsed * driftPpm / 1_000_000.0);
    }

    /** This clock minus {@link System#nanoTime()}, right now: what a receiver should measure. */
    public long offsetFromLocalNs() {
        long local = System.nanoTime();
        return at(local) - local;
    }
}
