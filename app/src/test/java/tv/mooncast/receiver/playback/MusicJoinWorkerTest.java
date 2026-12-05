package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.lang.reflect.Method;
import java.lang.ref.WeakReference;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;

/** Measures the producer itself: a passing worker result cannot hide audio-thread work. */
public class MusicJoinWorkerTest {
    @Test public void joinOnlyCopiesPreallocatedStorageAndWorkerCalculatesEveryReport() throws Exception {
        Thread audio = Thread.currentThread();
        int[] reports = {0};
        ReceiverLog receiver = new ReceiverLog() {
            @Override public void info(String line) {
                assertNotSame("formatting and correlation must run away from the producer",
                        audio, Thread.currentThread());
                assertEquals("music-join-diagnostic", Thread.currentThread().getName());
                assertTrue(line, line.contains("score 1.0000"));
                assertTrue(line, line.contains("gain correction none"));
                reports[0]++;
            }
            @Override public void warn(String line, Throwable cause) { fail(line); }
        };
        MusicJoinLog log = new MusicJoinLog(receiver, 2, 44100, () -> 0);
        short[] held = new short[44100 * 2];
        Random random = new Random(19);
        for (int i = 0; i < held.length; i++) held[i] = (short) random.nextInt(16000);
        short[] after = new short[44100 * 2 / 2];
        System.arraycopy(held, held.length - 10000, after, 0, 3528);
        // Class initialization and JIT preparation are outside the measured writer calls.
        for (int i = 0; i < 8; i++) {
            join(log, held, after);
            log.awaitIdleForTest();
        }
        AllocationCounter allocation = new AllocationCounter(audio.getId());
        for (int i = 0; i < 32; i++) allocation.bytes();
        long probeBefore = allocation.bytes();
        long probeCost = allocation.bytes() - probeBefore;
        for (int i = 0; i < 12; i++) {
            long before = allocation.bytes();
            long started = System.nanoTime();
            join(log, held, after);
            long elapsed = System.nanoTime() - started;
            long allocated = allocation.bytes() - before - probeCost;
            assertEquals("writer allocation at join " + i, 0, allocated);
            log.awaitIdleForTest();
            System.out.println("Music join producer: allocated=" + allocated + " bytes, elapsed="
                    + elapsed + " ns");
        }
        assertEquals(20, reports[0]);
    }

    @Test public void aBlockedWorkerCannotBlockTheWriterOrAllocateAtCapacity() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ReceiverLog receiver = new ReceiverLog() {
            @Override public void info(String line) {
                entered.countDown();
                try { assertTrue(release.await(5, TimeUnit.SECONDS)); }
                catch (InterruptedException e) { throw new AssertionError(e); }
            }
            @Override public void warn(String line, Throwable cause) { fail(line); }
        };
        MusicJoinLog log = new MusicJoinLog(receiver, 1, 1000, () -> 0);
        short[] held = new short[1000];
        short[] after = new short[500];
        join(log, held, after);
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        try {
            for (int i = 0; i < 20; i++) join(log, held, after);
        } finally {
            release.countDown();
        }
        log.awaitIdleForTest();
    }

    @Test public void aClosedJoinRemainsOwnedUntilTheWorkerWritesItsReport() throws Exception {
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch reported = new CountDownLatch(1);
        MusicJoinLog blocker = new MusicJoinLog(new ReceiverLog() {
            @Override public void info(String line) {
                blocked.countDown();
                try { assertTrue(release.await(5, TimeUnit.SECONDS)); }
                catch (InterruptedException e) { throw new AssertionError(e); }
            }
            @Override public void warn(String line, Throwable cause) { fail(line); }
        }, 1, 1000, () -> 0);
        join(blocker, new short[1000], new short[500]);
        assertTrue(blocked.await(5, TimeUnit.SECONDS));
        try {
            WeakReference<MusicJoinLog> closed = closedJoin(reported);
            for (int i = 0; i < 3; i++) System.gc();
            assertNotNull("a published report owns its observer until consumed", closed.get());
        } finally {
            release.countDown();
        }
        assertTrue(reported.await(5, TimeUnit.SECONDS));
        blocker.awaitIdleForTest();
    }

    private static WeakReference<MusicJoinLog> closedJoin(CountDownLatch reported) {
        MusicJoinLog log = new MusicJoinLog(new ReceiverLog() {
            @Override public void info(String line) { reported.countDown(); }
            @Override public void warn(String line, Throwable cause) { fail(line); }
        }, 1, 1000, () -> 0);
        join(log, new short[1000], new short[500]);
        log.close(1_500_000_000L);
        return new WeakReference<>(log);
    }

    /** Reflection keeps the desktop-only allocation probe out of Android's boot classpath. */
    private static final class AllocationCounter {
        private final Object bean;
        private final Method bytes;
        private final Object[] argument;

        AllocationCounter(long threadId) throws Exception {
            bean = Class.forName("java.lang.management.ManagementFactory")
                    .getMethod("getThreadMXBean").invoke(null);
            Class<?> type = Class.forName("com.sun.management.ThreadMXBean");
            assertEquals(true, type.getMethod("isThreadAllocatedMemorySupported").invoke(bean));
            type.getMethod("setThreadAllocatedMemoryEnabled", boolean.class).invoke(bean, true);
            bytes = type.getMethod("getThreadAllocatedBytes", long.class);
            argument = new Object[] {threadId};
        }

        long bytes() throws Exception { return (Long) bytes.invoke(bean, argument); }
    }

    private static void join(MusicJoinLog log, short[] held, short[] after) {
        log.written(held, 0, held.length, true, false, 0);
        log.written(after, 0, after.length, false, false, 1_000_000_000L);
        log.poll(1_500_000_000L);
    }
}
