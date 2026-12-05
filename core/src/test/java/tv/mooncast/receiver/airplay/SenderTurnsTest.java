package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

/** One request at a time for a sender, the others in the order they came. */
public final class SenderTurnsTest {
    @Rule public final Timeout limit = Timeout.seconds(30);

    private final List<String> log = new ArrayList<>();
    private final ReceiverLog remembering = new ReceiverLog() {
        @Override public void info(String message) { remember(message); }
        @Override public void warn(String message, Throwable cause) { remember(message); }
    };
    /** No wait of these tests comes to its limit unless a test says so. */
    private final SenderTurns turns = new SenderTurns(remembering, 20_000, 20_000);
    private final ExecutorService waiting = Executors.newCachedThreadPool();

    @After public void stop() { waiting.shutdownNow(); }

    private synchronized void remember(String message) { log.add(message); }

    private synchronized String log() { return String.join("\n", log); }

    private Future<Long> await(SenderTurns.Turn turn, long waitMs) {
        return waiting.submit(() -> turns.await(turn, waitMs));
    }

    private static void assertStillWaits(Future<?> turn) throws Exception {
        try {
            turn.get(150, TimeUnit.MILLISECONDS);
            fail("its turn came");
        } catch (TimeoutException stillWaiting) {
            // Somebody before it has the turn.
        }
    }

    @Test public void whoeverFindsNobodyBeforeItHasTheTurnAtOnce() throws Exception {
        SenderTurns.Turn only = turns.join("s");
        assertTrue(turns.await(only, 10_000) < 5_000);
        assertEquals(0, turns.inLine());
        // The sender of another session is another line.
        SenderTurns.Turn ofAnother = turns.join("t");
        assertTrue(turns.await(ofAnother, 10_000) < 5_000);
        turns.leave(only);
        turns.leave(ofAnother);
        // And the line is free again for whoever comes next.
        SenderTurns.Turn next = turns.join("s");
        assertTrue(turns.await(next, 10_000) < 5_000);
    }

    @Test public void whoeverFindsNobodyBeforeItIsToldNoWaitHoweverLateItLooks()
            throws Exception {
        // A thread that is slow to come from its place to its wait, on a machine that has
        // much to do: the line kept it from nothing.
        SenderTurns.Turn only = turns.join("s");
        Thread.sleep(60);
        assertEquals(0, turns.await(only, 10_000));
        // The one behind it waited, and is told all of its wait.
        SenderTurns.Turn second = turns.join("s");
        Thread.sleep(60);
        Future<Long> secondTurn = await(second, 10_000);
        assertStillWaits(secondTurn);
        turns.leave(only);
        long waitedMs = secondTurn.get(10, TimeUnit.SECONDS);
        assertTrue("waited " + waitedMs + " ms", waitedMs >= 210 && waitedMs < 10_000);
    }

    @Test public void theTurnsComeInTheOrderOfTheLineWhoeverWaitsFirst() throws Exception {
        SenderTurns.Turn first = turns.join("s");
        SenderTurns.Turn second = turns.join("s");
        SenderTurns.Turn third = turns.join("s");
        SenderTurns.Turn fourth = turns.join("s");
        assertEquals(3, turns.inLine());
        turns.await(first, 10_000);
        // They come to wait in another order than the one they joined in.
        Future<Long> fourthTurn = await(fourth, 10_000);
        Future<Long> thirdTurn = await(third, 10_000);
        Future<Long> secondTurn = await(second, 10_000);
        assertStillWaits(secondTurn);
        assertFalse(thirdTurn.isDone() || fourthTurn.isDone());

        turns.leave(first);
        long waitedMs = secondTurn.get(10, TimeUnit.SECONDS);
        assertTrue("waited " + waitedMs + " ms", waitedMs >= 150 && waitedMs < 10_000);
        assertStillWaits(thirdTurn);
        assertFalse(fourthTurn.isDone());
        turns.leave(second);
        thirdTurn.get(10, TimeUnit.SECONDS);
        assertStillWaits(fourthTurn);
        // Leaving twice gives nobody a turn that is not its own.
        turns.leave(second);
        turns.leave(first);
        assertStillWaits(fourthTurn);
        turns.leave(third);
        fourthTurn.get(10, TimeUnit.SECONDS);
        assertEquals(0, turns.inLine());
    }

    @Test public void aTurnThatDoesNotComeInTimeIsToldAsASenderThatGivesNothing()
            throws Exception {
        SenderTurns.Turn first = turns.join("s");
        turns.await(first, 10_000);
        long before = System.nanoTime();
        SenderTurns.Turn second = turns.join("s");
        SenderTurns.Turn third = turns.join("s");
        Future<Long> thirdTurn = await(third, 10_000);
        try {
            turns.await(second, 300);
            fail("its turn came");
        } catch (SenderRefusalException late) {
            assertEquals(SenderRefusalException.Reason.TIMED_OUT, late.reason());
            assertEquals("Resource not asked from session (present): its sender gave nothing of what "
                    + "was asked before it within 300 ms", late.getMessage());
        }
        long waitedMs = (System.nanoTime() - before) / 1_000_000;
        assertTrue("waited " + waitedMs + " ms", waitedMs >= 300 && waitedMs < 5_000);
        assertTrue(log(), log().contains("Resource not asked from session (present)"));
        // It gave its place up: the one behind it is the next, and it holds nobody back.
        assertEquals(1, turns.inLine());
        turns.leave(first);
        thirdTurn.get(10, TimeUnit.SECONDS);
    }

    @Test public void noWaitForATurnLastsLongerThanTheLongest() throws Exception {
        SenderTurns brief = new SenderTurns(ReceiverLog.NONE, 300);
        brief.await(brief.join("s"), 10_000);
        for (long waitMs : new long[] {3_600_000L, Long.MAX_VALUE}) {
            long before = System.nanoTime();
            try {
                brief.await(brief.join("s"), waitMs);
                fail("its turn came");
            } catch (SenderRefusalException late) {
                assertEquals(SenderRefusalException.Reason.TIMED_OUT, late.reason());
                assertTrue(late.getMessage(), late.getMessage().endsWith("within 300 ms"));
            }
            long waitedMs = (System.nanoTime() - before) / 1_000_000;
            assertTrue("asked for " + waitMs + " ms, waited " + waitedMs + " ms",
                    waitedMs >= 300 && waitedMs < 5_000);
            assertEquals(0, brief.inLine());
        }
    }

    @Test public void noTurnComesWhileTheSenderIsOwedAnAnswer() throws Exception {
        // The sender gave a resource in a request of its own, and then another: their
        // answers are not written yet.
        SenderTurns.Answer owed = turns.answering("s");
        SenderTurns.Answer alsoOwed = turns.answering("s");
        SenderTurns.Turn first = turns.join("s");
        SenderTurns.Turn second = turns.join("s");
        Future<Long> firstTurn = await(first, 10_000);
        Future<Long> secondTurn = await(second, 10_000);
        assertStillWaits(firstTurn);
        // The sender of another session is owed nothing.
        SenderTurns.Turn ofAnother = turns.join("t");
        assertTrue(turns.await(ofAnother, 10_000) < 5_000);

        turns.answered(owed);
        assertStillWaits(firstTurn);
        turns.answered(alsoOwed);
        long waitedMs = firstTurn.get(10, TimeUnit.SECONDS);
        assertTrue("waited " + waitedMs + " ms", waitedMs >= 300 && waitedMs < 10_000);
        // An answer told twice gives nobody a turn, and the line is what it was.
        turns.answered(owed);
        assertStillWaits(secondTurn);
        turns.leave(first);
        secondTurn.get(10, TimeUnit.SECONDS);
        assertEquals("", log());
    }

    @Test public void anAnswerThatIsNotWrittenKeepsATurnBackNoLongerThanItsLimit()
            throws Exception {
        SenderTurns brief = new SenderTurns(remembering, 20_000, 300);
        long before = System.nanoTime();
        SenderTurns.Answer owed = brief.answering("s");
        SenderTurns.Turn first = brief.join("s");
        brief.await(first, 10_000);
        long waitedMs = (System.nanoTime() - before) / 1_000_000;
        assertTrue("waited " + waitedMs + " ms", waitedMs >= 300 && waitedMs < 5_000);
        assertEquals("An answer to session (present) was not written within 300 ms: the next "
                + "request waits for it no longer", log());
        // Written at last: it changes nothing, and is told once.
        brief.answered(owed);
        brief.leave(first);
        assertTrue(brief.await(brief.join("s"), 10_000) < 5_000);
        assertEquals(1, log.size());
    }

    @Test public void theFirstOfTheLineIsNotRefusedForAnAnswerThatIsSlow() throws Exception {
        turns.answering("s");
        SenderTurns.Turn first = turns.join("s");
        SenderTurns.Turn second = turns.join("s");
        // It allows its sender 300 ms, and the answer may take longer: it leaves then.
        long waitedMs = turns.await(first, 300);
        assertTrue("waited " + waitedMs + " ms", waitedMs >= 300 && waitedMs < 5_000);
        // The one behind it is refused as ever, for what was asked before it.
        try {
            turns.await(second, 300);
            fail("its turn came");
        } catch (SenderRefusalException late) {
            assertEquals(SenderRefusalException.Reason.TIMED_OUT, late.reason());
        }
        assertEquals(0, turns.inLine());
    }

    @Test public void aThreadInterruptedAsItWaitsGivesItsPlaceUp() throws Exception {
        SenderTurns.Turn first = turns.join("s");
        turns.await(first, 10_000);
        SenderTurns.Turn second = turns.join("s");
        AtomicReference<Thread> waiter = new AtomicReference<>();
        Future<Long> secondTurn = waiting.submit(() -> {
            waiter.set(Thread.currentThread());
            return turns.await(second, 10_000);
        });
        assertStillWaits(secondTurn);
        waiter.get().interrupt();
        try {
            secondTurn.get(10, TimeUnit.SECONDS);
            fail("its turn came");
        } catch (ExecutionException interrupted) {
            assertTrue(interrupted.getCause() instanceof InterruptedException);
        }
        assertEquals(0, turns.inLine());
    }
}
