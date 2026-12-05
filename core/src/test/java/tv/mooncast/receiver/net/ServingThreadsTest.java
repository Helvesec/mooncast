package tv.mooncast.receiver.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

public final class ServingThreadsTest {
    @Rule public final Timeout limit = Timeout.seconds(20);

    /** What was done after a fault, in order: {@code released}, then each line of the journal. */
    private final List<String> done = new CopyOnWriteArrayList<>();
    private final List<Throwable> told = new CopyOnWriteArrayList<>();
    private final ServingThreads threads = new ServingThreads((line, fault) -> {
        done.add(line);
        told.add(fault);
    }, () -> done.add("released"));

    /** Runs {@code work} on a thread made by {@code made}; returns what left the thread. */
    private static Throwable escaped(ServingThreads made, String name, Runnable work)
            throws InterruptedException {
        Throwable[] escaped = new Throwable[1];
        Thread thread = made.daemon(name, work);
        thread.setUncaughtExceptionHandler((failed, fault) -> escaped[0] = fault);
        thread.start();
        thread.join();
        return escaped[0];
    }

    @Test public void aThreadIsADaemonOfItsNameAndWorkThatEndsWellTellsNothing() throws Exception {
        Thread thread = threads.daemon("airplay-trial", () -> done.add("worked"));
        assertTrue(thread.isDaemon());
        assertEquals("airplay-trial", thread.getName());
        assertFalse("not started by whoever makes it", thread.isAlive());

        thread.start();
        thread.join();

        assertEquals(List.of("worked"), done);
    }

    @Test public void anExceptionNobodyExpectedClosesWhatTheThreadServedAndIsTold()
            throws Exception {
        IllegalStateException fault = new IllegalStateException("a decoder in no state for it");

        assertEquals("nothing leaves the thread", null, escaped(threads, "airplay-video", () -> {
            throw fault;
        }));

        assertEquals("closed first, then told with the name of the thread", List.of("released",
                "Thread airplay-video failed: what it served is closed"), done);
        assertSame(fault, told.get(0));
    }

    @Test public void anErrorOfMemoryIsContainedAsAnyOtherAndHandedOverAsItCame()
            throws Exception {
        OutOfMemoryError full = new OutOfMemoryError("Java heap space");
        StackOverflowError deep = new StackOverflowError();

        assertEquals(null, escaped(threads, "airplay-audio", () -> { throw full; }));
        assertEquals(null, escaped(threads, "airplay-audio", () -> { throw deep; }));

        assertEquals(List.of("released", "Thread airplay-audio failed: what it served is closed",
                "released", "Thread airplay-audio failed: what it served is closed"), done);
        assertSame(full, told.get(0));
        assertSame(deep, told.get(1));
    }

    @Test public void aReleaseThatFailsInItsTurnIsToldAndTheFirstFaultStillIs() throws Exception {
        IllegalStateException first = new IllegalStateException("first");
        IllegalArgumentException second = new IllegalArgumentException("second");
        ServingThreads failing = new ServingThreads((line, fault) -> {
            done.add(line);
            told.add(fault);
        }, () -> { throw second; });

        assertEquals(null, escaped(failing, "airplay-events", () -> { throw first; }));

        assertEquals(List.of("Thread airplay-events failed again while what it served was closed",
                "Thread airplay-events failed: what it served is closed"), done);
        assertEquals(List.of(second, first), told);
    }

    @Test public void aJournalThatFailsInItsTurnEndsTheThreadWithoutAFault() throws Exception {
        ServingThreads untold = new ServingThreads((line, fault) -> {
            throw new OutOfMemoryError("no memory for a line");
        }, () -> done.add("released"));

        assertEquals(null, escaped(untold, "airplay-timing", () -> {
            throw new IllegalStateException("first");
        }));

        assertEquals(List.of("released"), done);
    }

    @Test public void theStepsOfAnEndAreEachTakenWhateverBecameOfThoseBeforeIt() {
        ServingThreads.Journal journal = (line, fault) -> {
            done.add(line);
            told.add(fault);
        };
        IllegalStateException fault = new IllegalStateException("a sink in no state for it");

        ServingThreads.step(journal, "Session close", () -> done.add("first"));
        ServingThreads.step(journal, "Session close", () -> { throw fault; });
        ServingThreads.step(journal, "Session close", () -> { throw new StackOverflowError(); });
        ServingThreads.step(journal, "Session close", () -> done.add("last"));

        String line = "Session close: a step failed on thread "
                + Thread.currentThread().getName() + ", the others are taken";
        assertEquals(List.of("first", line, line, "last"), done);
        assertSame(fault, told.get(0));
        // And a journal that fails where a step failed stops nothing either.
        ServingThreads.step((told, failed) -> { throw new OutOfMemoryError(); }, "Session close",
                () -> { throw fault; });
    }
}
