package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;

/** The thread a bench asks to throw, to see what the receiver leaves of a crash. */
public class BenchCrashTest {
    private final List<String> logged = new ArrayList<>();
    private final ReceiverLog log = new ReceiverLog() {
        @Override public void info(String message) {
            logged.add("info: " + message);
        }

        @Override public void warn(String message, Throwable cause) {
            logged.add("warn: " + message);
        }
    };

    @Test public void aRequestThatAsksForNoneStartsNothing() throws Exception {
        assertNull(BenchCrash.asked(extras(null)));

        BenchCrash.startIfAsked(extras(null), log);
        assertTrue(logged.toString(), logged.isEmpty());
    }

    @Test public void theThreadAskedForThrowsUnderANameTheLogCanTell() throws Exception {
        Thread thread = BenchCrash.asked(extras(0));
        AtomicReference<Throwable> thrown = new AtomicReference<>();
        thread.setUncaughtExceptionHandler((crashed, exception) -> thrown.set(exception));

        assertEquals("bench-crash", thread.getName());
        assertFalse("started by whoever asked, not before", thread.isAlive());
        thread.start();
        thread.join();

        assertTrue(String.valueOf(thrown.get()),
                thrown.get() instanceof IllegalStateException);
        assertEquals("Thrown at the request of a bench", thrown.get().getMessage());
    }

    /** It goes where every exception of the app goes: to the journal, then to the platform. */
    @Test public void whatItThrowsReachesTheJournalOfTheApp() throws Exception {
        Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((crashed, exception) ->
                logged.add("platform: " + crashed.getName()));
        try {
            CrashJournal.install(log);
            Thread thread = BenchCrash.asked(extras(0));
            thread.start();
            thread.join();

            assertEquals(List.of("warn: " + CrashJournal.line("bench-crash"),
                    "platform: bench-crash"), logged);
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before);
        }
    }

    @Test public void itWaitsForTheDelayAskedFor() throws Exception {
        Thread thread = BenchCrash.asked(extras(60_000));
        AtomicReference<Throwable> thrown = new AtomicReference<>();
        thread.setUncaughtExceptionHandler((crashed, exception) -> thrown.set(exception));
        thread.start();
        thread.join(200);

        assertTrue("still waiting", thread.isAlive());
        assertNull(thrown.get());
        // Not left behind by the test: interrupted, it ends without throwing.
        thread.interrupt();
        thread.join();
        assertNull(thrown.get());
    }

    @Test public void aDelayOutsideItsBoundsIsRefused() {
        for (int delay : new int[] {-1, 60_001, Integer.MAX_VALUE}) {
            try {
                BenchCrash.asked(extras(delay));
                fail("accepted " + delay);
            } catch (InvalidBenchOptionException refused) {
                assertTrue(refused.getMessage(), refused.getMessage().contains("0-60000"));
            }
        }

        BenchCrash.startIfAsked(extras(-1), log);
        assertEquals(1, logged.size());
        assertTrue(logged.get(0), logged.get(0).startsWith("warn: Bench crash ignored: "));
    }

    @Test public void theLogSaysThatABenchAskedForIt() throws Exception {
        Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((crashed, exception) -> { });
        try {
            BenchCrash.startIfAsked(extras(0), log);
        } finally {
            // The thread has thrown by the time the handler is put back, or throws into
            // the handler of this test: wait for it.
            for (Thread thread : Thread.getAllStackTraces().keySet()) {
                if (thread.getName().equals(BenchCrash.THREAD)) thread.join();
            }
            Thread.setDefaultUncaughtExceptionHandler(before);
        }

        assertEquals(List.of("info: A bench asked for an exception in the thread"
                + " \"bench-crash\" in 0 ms"), logged);
    }

    /** A start request that asks for the thread after {@code delayMs}, or not when null. */
    private static BenchRequest.Extras extras(Integer delayMs) {
        Map<String, Integer> numbers = new HashMap<>();
        if (delayMs != null) numbers.put(BenchCrash.EXTRA_AFTER_MS, delayMs);
        return new BenchRequest.Extras() {
            @Override public boolean has(String name) {
                return numbers.containsKey(name);
            }

            @Override public int number(String name) {
                return numbers.get(name);
            }

            @Override public String text(String name) {
                return null;
            }

            @Override public boolean flag(String name, boolean absent) {
                return absent;
            }
        };
    }
}
