package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.concurrent.CountDownLatch;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

/** What the close of a stream waits for when the threads of the stream could not all start. */
public final class StreamWorkTest {
    /** The wait of a stream that closes, twice over. */
    private static final long LIMIT_MS = 4_000;
    private static final OutOfMemoryError NO_THREAD =
            new OutOfMemoryError("unable to create native thread: a fault of the trial");

    @Rule public final Timeout limit = Timeout.seconds(30);

    /**
     * The work was said begun before the thread was started. When the thread could not be
     * started, its work, which nothing would ever do, was never over, and whoever closed
     * the stream, with the lock of its session held, waited to the end of its patience.
     */
    @Test public void aThreadThatCannotBeStartedLeavesNothingToWaitFor() throws Exception {
        StreamWork work = new StreamWork(1);
        Thread thread = unstartable(work.counted(() -> { }));

        try {
            work.start(thread);
            fail("the fault goes on to whoever opens the stream");
        } catch (OutOfMemoryError fault) {
            assertSame(NO_THREAD, fault);
        }

        long waitedMs = awaitedMs(work);
        assertTrue("the close waited " + waitedMs + " ms", waitedMs < 1_000);
    }

    /** The sound has two threads: the first runs, the second cannot be started. */
    @Test public void theWorkOfTheThreadsThatDidStartIsStillWaitedFor() throws Exception {
        StreamWork work = new StreamWork(2);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch ended = new CountDownLatch(1);
        Thread first = new Thread(work.counted(() -> {
            try {
                release.await();
            } catch (InterruptedException stopped) {
                // The work is over all the same.
            }
            ended.countDown();
        }));

        try {
            work.start(first, unstartable(work.counted(() -> { })));
            fail("the fault goes on to whoever opens the stream");
        } catch (OutOfMemoryError fault) {
            assertSame(NO_THREAD, fault);
        }

        long startedNs = System.nanoTime();
        work.awaitEnd(200);
        long waitedMs = (System.nanoTime() - startedNs) / 1_000_000L;
        assertTrue("the work of the first thread was waited for " + waitedMs + " ms only",
                waitedMs >= 190);
        assertEquals("the first thread still works", 1, ended.getCount());
        release.countDown();
        long afterMs = awaitedMs(work);
        assertTrue("the close waited " + afterMs + " ms once the work was over",
                afterMs < 1_000);
        first.join();
    }

    /** Both threads start: nothing is counted over before its work is. */
    @Test public void threadsThatStartAreWaitedForUntilTheirWorkIsOver() throws Exception {
        StreamWork work = new StreamWork(2);
        CountDownLatch release = new CountDownLatch(1);
        Runnable waits = () -> {
            try {
                release.await();
            } catch (InterruptedException stopped) {
                // The work is over all the same.
            }
        };
        Thread first = new Thread(work.counted(waits));
        Thread second = new Thread(work.counted(waits));

        work.start(first, second);

        long startedNs = System.nanoTime();
        work.awaitEnd(200);
        assertTrue((System.nanoTime() - startedNs) / 1_000_000L >= 190);
        release.countDown();
        assertTrue(awaitedMs(work) < 1_000);
        first.join();
        second.join();
    }

    private static long awaitedMs(StreamWork work) throws InterruptedException {
        long startedNs = System.nanoTime();
        work.awaitEnd(LIMIT_MS);
        return (System.nanoTime() - startedNs) / 1_000_000L;
    }

    /** A thread the device has no room for. */
    private static Thread unstartable(Runnable work) {
        return new Thread(work) {
            @Override public synchronized void start() {
                throw NO_THREAD;
            }
        };
    }
}
