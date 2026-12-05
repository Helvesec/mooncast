package tv.mooncast.receiver.airplay;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Delayed;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Records each exchange's deadline; only the test can fire it, after observing its stage. */
final class ManualEventDeadlines extends ScheduledThreadPoolExecutor {
    private final List<Task> tasks = new ArrayList<>();

    ManualEventDeadlines() { super(1); }

    @Override public synchronized ScheduledFuture<?> schedule(Runnable command, long delay,
            TimeUnit unit) {
        assertEquals(5_000, unit.toMillis(delay));
        Task task = new Task(command);
        tasks.add(task);
        notifyAll();
        return task;
    }

    void expire(int sequence) throws InterruptedException {
        Task task;
        synchronized (this) {
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (tasks.size() < sequence) {
                long left = until - System.nanoTime();
                assertTrue("exchange deadline was not armed", left > 0);
                TimeUnit.NANOSECONDS.timedWait(this, left);
            }
            task = tasks.get(sequence - 1);
        }
        assertFalse("cannot expire an acknowledged exchange", task.isCancelled());
        task.run();
    }

    private static final class Task extends FutureTask<Void> implements ScheduledFuture<Void> {
        Task(Runnable command) { super(command, null); }
        @Override public long getDelay(TimeUnit unit) { return 0; }
        @Override public int compareTo(Delayed other) { return Long.compare(0, other.getDelay(TimeUnit.NANOSECONDS)); }
    }
}
