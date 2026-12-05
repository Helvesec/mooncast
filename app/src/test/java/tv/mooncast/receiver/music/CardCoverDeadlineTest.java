package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/** The absolute clock also decides when a busy main thread has not dispatched its timer. */
public class CardCoverDeadlineTest {
    @Test public void arrivalsReadTheDeadlineBeforeItsQueuedTimerRuns() {
        for (long arrival : new long[] {9_999, 10_000, 10_001}) {
            long[] clock = {700};
            ScreenReturnWindow deadline = new ScreenReturnWindow(() -> clock[0]);
            List<Runnable> timers = new ArrayList<>();
            CardCover cover = new CardCover((task, delay) -> {
                assertEquals(8_500, delay);
                timers.add(task);
            }, () -> true);
            cover.seen(true);
            clock[0] += 1_500;
            assertTrue(cover.seenToItsEnd(true, deadline));
            clock[0] = 700 + arrival;

            CardCover.Arrival ticket = cover.arrivalTicket();

            assertEquals("arrival " + arrival, arrival < 10_000, ticket != null);
            assertEquals(1, timers.size());
            clock[0] += 1_000;
            timers.get(0).run();
            assertEquals("a timely arrival survives its opening delay", arrival < 10_000,
                    cover.claimArrival(ticket));
        }
    }

    @Test public void aReturnAtTheDeadlineDoesNotBringBackTheMusicAlreadyLeft() {
        long[] clock = {700};
        ScreenReturnWindow deadline = new ScreenReturnWindow(() -> clock[0]);
        List<Runnable> timers = new ArrayList<>();
        CardCover cover = new CardCover((task, delay) -> timers.add(task), () -> true);
        cover.seen(true);
        clock[0] += 10_000;

        assertFalse(cover.seenToItsEnd(true, deadline));
        assertFalse(cover.bringing());
        assertNull(cover.arrivalTicket());
        assertTrue(timers.isEmpty());
    }
}
