package tv.mooncast.receiver.net;

import java.io.IOException;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * The work of a thread that serves the whole receiver: one turn after the other, a
 * connection accepted and handed on, until the receiver closes.
 *
 * <p>A turn that fails must not end such a thread. A receiver whose accepting thread is
 * gone still announces itself and serves nobody, and nothing on its screen says so. So
 * whatever a turn throws, an error included, is told and the loop goes on. And a fault
 * that comes back at every turn, no file descriptor left or no memory for one more
 * thread, must not have the loop turn without rest: after a fault it waits
 * {@link #FIRST_PAUSE_MS}, then twice as long after each fault that follows another, up to
 * {@link #LONGEST_PAUSE_MS}; a turn that ends well forgets them.
 *
 * <p>The log is not filled either, and no fault that is new passes without a line: which
 * faults have one is said by {@link FaultLines}.
 *
 * <p>Nothing is made to tell a fault, so that an error of memory is told like another:
 * the line is written when the loop is made, and the journal is handed the fault itself.
 */
public final class ServingLoop {
    /** One turn of the work; it returns once it has served one connection, or none. */
    public interface Turn {
        void take() throws IOException;
    }

    /** How a loop waits; false when it must not go on. For a trial that reads the waits. */
    interface Pause {
        boolean rest(long millis);
    }

    static final long FIRST_PAUSE_MS = 100;
    static final long LONGEST_PAUSE_MS = 5_000;
    /** How often a loop that waits looks whether its receiver closed. */
    private static final long LOOK_MS = 50;

    private final String failed;
    private final ServingThreads.Journal journal;
    private final BooleanSupplier closed;
    private final Pause pause;
    private final LongSupplier clock;

    /** The loop of the thread named {@code name}, which ends when {@code closed} says so. */
    public ServingLoop(String name, ServingThreads.Journal journal, BooleanSupplier closed) {
        this(name, journal, closed, null, System::nanoTime);
    }

    /**
     * A loop that waits as {@code pause} says, null for the wait of a receiver, and reads
     * the time, in nanoseconds, from {@code clock}.
     */
    ServingLoop(String name, ServingThreads.Journal journal, BooleanSupplier closed,
            Pause pause, LongSupplier clock) {
        this.failed = "Thread " + name + " failed: it goes on after a pause";
        this.journal = journal;
        this.closed = closed;
        this.pause = pause == null ? this::restUnlessClosed : pause;
        this.clock = clock;
    }

    /** Takes {@code turn} again and again; returns once the receiver closed. */
    public void run(Turn turn) {
        int inARow = 0;
        // Made before any fault: nothing is made to tell one.
        FaultLines lines = new FaultLines();
        while (!closed.getAsBoolean()) {
            try {
                turn.take();
                inARow = 0;
            } catch (Throwable fault) {
                // A receiver that closes fails its accept: that is the end, not a fault.
                if (closed.getAsBoolean()) return;
                if (lines.hasALine(fault, clock.getAsLong())) {
                    ServingThreads.tell(journal, failed, fault);
                }
                long wait = Math.min(LONGEST_PAUSE_MS, FIRST_PAUSE_MS << Math.min(inARow, 16));
                inARow++;
                if (!pause.rest(wait)) return;
            }
        }
    }

    private boolean restUnlessClosed(long millis) {
        long until = System.nanoTime() + millis * 1_000_000L;
        try {
            long left;
            while (!closed.getAsBoolean()
                    && (left = (until - System.nanoTime()) / 1_000_000L) > 0) {
                Thread.sleep(Math.min(left, LOOK_MS));
            }
        } catch (InterruptedException stopping) {
            Thread.currentThread().interrupt();
            return false;
        }
        return !closed.getAsBoolean();
    }
}
