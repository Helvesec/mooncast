package tv.mooncast.receiver.media;

import java.util.ArrayList;
import java.util.List;

/**
 * A main thread a test runs by hand: what is posted waits until the test lets time pass,
 * and then runs in the order of its time, and of its asking for the same time.
 */
public final class HandRunThread implements MainThread {
    private static final class Waiting {
        final long atMs;
        final Runnable task;

        Waiting(long atMs, Runnable task) {
            this.atMs = atMs;
            this.task = task;
        }
    }

    private final List<Waiting> waiting = new ArrayList<>();
    private long nowMs;

    @Override public void post(Runnable task) { postDelayed(task, 0); }

    @Override public void postDelayed(Runnable task, long delayMs) {
        waiting.add(new Waiting(nowMs + delayMs, task));
    }

    @Override public void removeCallbacks(Runnable task) {
        waiting.removeIf(entry -> entry.task == task);
    }

    @Override public long nowMs() { return nowMs; }

    /** The callbacks still waiting, excluding any that were cancelled. */
    public int pendingTasks() { return waiting.size(); }

    /** Advances the clock while a busy main thread has not dispatched its timers yet. */
    public void elapseWithoutRunning(long millis) { nowMs += millis; }

    /** Lets {@code millis} pass, running all that comes due, also what is posted meanwhile. */
    public void pass(long millis) {
        long until = nowMs + millis;
        while (true) {
            Waiting next = null;
            for (Waiting entry : waiting) {
                if (entry.atMs <= until && (next == null || entry.atMs < next.atMs)) {
                    next = entry;
                }
            }
            if (next == null) break;
            waiting.remove(next);
            nowMs = Math.max(nowMs, next.atMs);
            next.task.run();
        }
        nowMs = until;
    }
}
