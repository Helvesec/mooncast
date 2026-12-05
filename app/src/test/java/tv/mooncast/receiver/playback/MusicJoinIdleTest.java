package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;

public class MusicJoinIdleTest {
    @Test public void anIdleDiagnosticDoesNotWakeDuringOneSecond() throws Exception {
        MusicJoinLog observer = new MusicJoinLog(ReceiverLog.NONE, 1, 1000, () -> 0);
        observer.awaitIdleForTest();
        Field workerField = MusicJoinReport.class.getDeclaredField("WORKER");
        workerField.setAccessible(true);
        Thread worker = (Thread) workerField.get(null);
        long deadline = System.nanoTime() + 1_000_000_000L;
        while (worker.getState() != Thread.State.WAITING
                && worker.getState() != Thread.State.TIMED_WAITING) {
            assertTrue("the diagnostic consumer reached its idle wait", System.nanoTime() < deadline);
            Thread.sleep(1);
        }
        // The JVM counts park/wait entries, independently of the worker's implementation.
        WaitCounter counter = new WaitCounter(worker.getId());
        long before = counter.waits();
        Thread.sleep(1000);
        long after = counter.waits();
        System.out.println("Idle diagnostic waits in 1000 ms: " + (after - before));
        assertEquals("without a published observation there is no periodic wake", before, after);
    }

    /** Desktop management classes are reached reflectively outside Android's boot API. */
    private static final class WaitCounter {
        private final Object bean;
        private final Method threadInfo;
        private final Method waitedCount;
        private final long threadId;

        WaitCounter(long threadId) throws Exception {
            this.threadId = threadId;
            bean = Class.forName("java.lang.management.ManagementFactory")
                    .getMethod("getThreadMXBean").invoke(null);
            threadInfo = Class.forName("java.lang.management.ThreadMXBean")
                    .getMethod("getThreadInfo", long.class);
            waitedCount = Class.forName("java.lang.management.ThreadInfo")
                    .getMethod("getWaitedCount");
        }

        long waits() throws Exception {
            return (Long) waitedCount.invoke(threadInfo.invoke(bean, threadId));
        }
    }
}
