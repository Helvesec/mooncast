package tv.mooncast.receiver.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

public final class ServingLoopTest {
    private static final String LINE = "Thread airplay-accept failed: it goes on after a pause";

    @Rule public final Timeout limit = Timeout.seconds(20);

    private final AtomicBoolean closed = new AtomicBoolean();
    private final List<String> lines = new ArrayList<>();
    private final List<Throwable> told = new ArrayList<>();
    private final List<Long> pauses = new ArrayList<>();
    private final AtomicInteger turns = new AtomicInteger();
    /** What the loop reads as the time; a trial moves it. */
    private long nowNs = 1_000_000_000L;

    /** A loop whose waits are written down and take no time. */
    private ServingLoop loop() {
        return new ServingLoop("airplay-accept", (line, fault) -> {
            lines.add(line);
            told.add(fault);
        }, closed::get, millis -> {
            pauses.add(millis);
            return true;
        }, () -> nowNs);
    }

    @Test public void whateverATurnThrowsTheLoopGoesOnAfterAPauseThatGrows() {
        IOException descriptors = new IOException("Too many open files");
        OutOfMemoryError threads = new OutOfMemoryError("unable to create native thread");
        loop().run(() -> {
            switch (turns.incrementAndGet()) {
                case 1: throw descriptors;
                case 2: throw new IllegalStateException("a fault of the trial");
                case 3: throw threads;
                case 4: throw new StackOverflowError();
                case 5: return;
                case 6: throw descriptors;
                default: closed.set(true);
            }
        });

        assertEquals("the turn after the faults is taken, and those after it", 7, turns.get());
        assertEquals("twice as long after each fault in a row; a turn that ends well forgets",
                List.of(100L, 200L, 400L, 800L, 100L), pauses);
        assertEquals("a line for each: the first of its kind, or the second",
                List.of(LINE, LINE, LINE, LINE, LINE), lines);
        assertSame(descriptors, told.get(0));
        assertSame("an error is told as it came", threads, told.get(2));
        assertSame(StackOverflowError.class, told.get(3).getClass());
    }

    /**
     * The lines were counted from the start of the thread and for ever: its third fault,
     * days after the second, had none, and neither had any but its 4th, its 8th and so on.
     */
    @Test public void aFaultThatComesAfterALongTimeWithoutAnyHasItsLine() {
        long almost = FaultLines.QUIET_NS;
        loop().run(() -> {
            switch (turns.incrementAndGet()) {
                case 1: case 2: case 3: case 4: case 5:
                    throw new IOException("Too many open files");
                case 6: return;
                case 7: nowNs += almost; throw new IOException("Too many open files");
                case 8: return;
                case 9: nowNs += almost + 1; throw new IOException("Too many open files");
                case 10: nowNs += almost + 1; throw new IOException("Too many open files");
                default: closed.set(true);
            }
        });

        assertEquals("the 1st, the 2nd and the 4th; not the 6th, which came within the time "
                + "of a run; then one that came after that time, and another", 5, lines.size());
        assertEquals(List.of(100L, 200L, 400L, 800L, 1_600L, 100L, 100L, 200L), pauses);
    }

    @Test public void aFaultOfAKindThatIsNewHasItsLine() {
        loop().run(() -> {
            switch (turns.incrementAndGet()) {
                case 1: case 2: case 3: throw new IOException("Too many open files");
                case 4: throw new OutOfMemoryError("unable to create native thread");
                case 5: case 6: case 7: throw new IOException("Too many open files");
                default: closed.set(true);
            }
        });

        assertEquals("the 1st and the 2nd of the first kind, the one of another kind, then "
                + "the 4th of the first, whose run goes on", 4, lines.size());
        assertSame(OutOfMemoryError.class, told.get(2).getClass());
        assertSame(IOException.class, told.get(3).getClass());
    }

    /**
     * A fault of another kind than the one before it began the lines again: two kinds that
     * came in turns, between connections that were served, had a line each, ten in a second
     * for as long as they lasted.
     */
    @Test public void faultsOfTwoKindsThatComeInTurnsHaveTheLinesOfTwoRunsAndNotALineEach() {
        loop().run(() -> {
            int turn = turns.incrementAndGet();
            if (turn > 160) closed.set(true);
            // A turn that ends well between two faults: the pause stays the shortest.
            if (turn % 2 == 0) return;
            if (turn % 4 == 1) throw new IOException("Too many open files");
            throw new IllegalStateException("a fault of the trial");
        });

        assertEquals("forty faults of each kind", 80, pauses.size());
        assertEquals("the pause was the shortest each time", 100L, (long) pauses.get(79));
        assertEquals("1, 2, 4, 8, 16 and 32 of each kind", 12, lines.size());
    }

    @Test public void aFaultThatAlwaysComesBackIsWaitedForNoLongerThanTheLongestPause() {
        loop().run(() -> {
            if (turns.incrementAndGet() > 40) closed.set(true);
            throw new IOException("Too many open files");
        });

        assertEquals(40, pauses.size());
        assertEquals(List.of(100L, 200L, 400L, 800L, 1_600L, 3_200L, 5_000L, 5_000L),
                pauses.subList(0, 8));
        assertEquals(5_000L, (long) pauses.get(39));
        assertEquals("1, 2, 4, 8, 16 and 32: not a line for each", 6, lines.size());
    }

    @Test public void theFailureOfATurnWhileTheReceiverClosesIsTheEndAndNotAFault() {
        loop().run(() -> {
            closed.set(true);
            throw new IOException("Socket closed");
        });

        assertEquals(List.of(), lines);
        assertEquals(List.of(), pauses);
    }

    @Test public void aLoopThatWaitsEndsWhenItsReceiverCloses() throws Exception {
        ServingLoop waiting = new ServingLoop("airplay-accept", (line, fault) -> { },
                closed::get);
        Thread thread = new Thread(() -> waiting.run(() -> {
            turns.incrementAndGet();
            throw new IOException("Too many open files");
        }));
        thread.start();
        // 100, 200, 400 ms: the fourth turn comes after 700 ms, and then waits 800 ms.
        Thread.sleep(1_000);
        int taken = turns.get();
        assertTrue("it rests between its turns: " + taken + " in a second", taken <= 5);

        closed.set(true);
        thread.join(2_000);

        assertFalse("ended within the time it looks again", thread.isAlive());
        assertTrue("and took no turn of a closed receiver", turns.get() <= taken + 1);
    }
}
