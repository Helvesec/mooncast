package tv.mooncast.receiver.harness;

import java.util.concurrent.atomic.AtomicLong;

/**
 * A time made only of the waits a replayer asks for: each one counts for what was asked and
 * takes none of the machine's time. Something that leaves after its instant on this time does
 * so because the replayer waited for something else first, whatever the load of the machine.
 *
 * <p>It serves one waiting thread: a replay of one stream, the pictures or the sound.
 */
final class WaitsAskedFor implements ReplayTimeline.Time {
    /** What one turn of the last stretch of a wait counts for. */
    private static final long SPIN_NS = 10_000;

    private final AtomicLong nowNs = new AtomicLong(System.nanoTime());

    @Override public long nanoTime() { return nowNs.get(); }

    @Override public void park(long nanos) { nowNs.addAndGet(nanos); }

    @Override public void spin() { nowNs.addAndGet(SPIN_NS); }
}
