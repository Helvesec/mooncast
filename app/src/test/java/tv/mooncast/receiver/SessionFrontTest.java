package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Whether a screen of a session is in front, for every home screen of the app. */
public class SessionFrontTest {
    private final SessionFront front = new SessionFront();

    @Test public void noScreenOfASessionIsInFrontAtFirst() {
        assertFalse(front.inFront());
    }

    /** The code gives way to the mirror: the mirror is resumed once the code is paused. */
    @Test public void aScreenCountsFromItsResumeToItsPause() {
        front.onResumed();
        front.onPaused();
        assertFalse(front.inFront());
        front.onResumed();
        assertTrue(front.inFront());
        front.onPaused();
        assertFalse(front.inFront());
        front.onPaused();
        front.onResumed();
        assertTrue(front.inFront());
    }

    /** Every home screen watching is told each time, and one that stopped is no longer. */
    @Test public void everyWatcherIsToldUntilItStops() {
        int[] told = new int[2];
        Runnable first = () -> told[0]++;
        Runnable second = () -> told[1]++;
        front.watch(first);
        front.watch(second);
        front.onResumed();
        front.stopWatching(first);
        front.onResumed();
        assertEquals(1, told[0]);
        assertEquals(2, told[1]);
    }
}
