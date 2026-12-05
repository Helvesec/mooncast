package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class WhileInFrontTest {
    private final FakeTimer timer = new FakeTimer();
    private int looks;
    private final WhileInFront watch = new WhileInFront(timer, () -> looks++);

    @Test public void itLooksAtOnceWhenTheScreenComesInFront() {
        watch.inFront();
        assertEquals(1, looks);
    }

    @Test public void itLooksAgainEverySecondWhileTheScreenStaysInFront() {
        watch.inFront();
        timer.pass(WhileInFront.PERIOD_MS);
        assertEquals(2, looks);
        timer.pass(20 * WhileInFront.PERIOD_MS);
        assertEquals(22, looks);
    }

    @Test public void nothingIsLookedAtBeforeASecondHasPassed() {
        watch.inFront();
        timer.pass(WhileInFront.PERIOD_MS - 1);
        assertEquals(1, looks);
    }

    @Test public void itStopsLookingOnceTheScreenIsGone() {
        watch.inFront();
        timer.pass(WhileInFront.PERIOD_MS);
        watch.gone();
        timer.pass(60 * WhileInFront.PERIOD_MS);
        assertEquals(2, looks);
        assertEquals(0, timer.waiting());
    }

    @Test public void aScreenThatComesBackLooksAtOnceAndAtTheSamePace() {
        watch.inFront();
        watch.gone();
        watch.inFront();
        assertEquals(2, looks);
        timer.pass(3 * WhileInFront.PERIOD_MS);
        assertEquals(5, looks);
    }

    @Test public void comingInFrontTwiceDoesNotLookTwiceAsOften() {
        watch.inFront();
        watch.inFront();
        assertEquals(2, looks);
        timer.pass(3 * WhileInFront.PERIOD_MS);
        assertEquals(5, looks);
        assertEquals(1, timer.waiting());
    }

    /** Runs what is due as its time passes, a millisecond at a time. */
    private static final class FakeTimer implements WhileInFront.Timer {
        private final List<Runnable> tasks = new ArrayList<>();
        private final List<Long> dueAt = new ArrayList<>();
        private long now;

        @Override public void after(long delayMs, Runnable task) {
            tasks.add(task);
            dueAt.add(now + delayMs);
        }

        @Override public void cancel(Runnable task) {
            for (int i = tasks.size() - 1; i >= 0; i--) {
                if (tasks.get(i) == task) {
                    tasks.remove(i);
                    dueAt.remove(i);
                }
            }
        }

        int waiting() {
            return tasks.size();
        }

        void pass(long millis) {
            for (long end = now + millis; now < end; ) {
                now++;
                for (int i = 0; i < tasks.size(); i++) {
                    if (dueAt.get(i) <= now) {
                        Runnable due = tasks.remove(i);
                        dueAt.remove(i);
                        due.run();
                        i--;
                    }
                }
            }
        }
    }
}
