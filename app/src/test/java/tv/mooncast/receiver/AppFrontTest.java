package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AppFrontTest {
    private final AppFront front = new AppFront();
    private int changes;
    private final Runnable counts = () -> changes++;

    @Test public void anAppNoScreenOfWhichWasStartedIsNotInFront() {
        assertFalse(front.inFront());
    }

    @Test public void itIsInFrontFromTheStartOfAScreenToItsStop() {
        front.watch(counts);
        front.onStarted();
        assertTrue(front.inFront());
        assertEquals(1, changes);
        front.onStopped();
        assertFalse(front.inFront());
        assertEquals(2, changes);
    }

    /** The system starts the screen that comes before it stops the one that goes. */
    @Test public void passingFromOneScreenToAnotherIsNotLeavingTheApp() {
        front.onStarted();
        front.watch(counts);
        front.onStarted();
        front.onStopped();
        assertTrue(front.inFront());
        assertEquals(0, changes);
        front.onStopped();
        assertFalse(front.inFront());
        assertEquals(1, changes);
    }

    @Test public void aStopNoStartCameBeforeCountsForNothing() {
        front.watch(counts);
        front.onStopped();
        front.onStarted();
        assertTrue(front.inFront());
        assertEquals(1, changes);
    }

    /** The display turned: the system stops the screen, then starts the one it built. */
    @Test public void aScreenTheSystemBuildsAgainWasNotLeft() {
        front.onStarted();
        front.watch(counts);
        front.onStoppedToBeRebuilt();
        assertTrue(front.inFront());
        front.onStarted();
        front.onRebuilt();
        assertTrue(front.inFront());
        assertEquals(0, changes);
        // The screen that replaced it is the one that counts from then on.
        front.onStopped();
        assertFalse(front.inFront());
        assertEquals(1, changes);
    }

    @Test public void aScreenTakenDownThatWasNeverStartedAgainWasLeft() {
        front.onStarted();
        front.watch(counts);
        front.onStoppedToBeRebuilt();
        assertEquals(0, changes);
        front.onRebuilt();
        assertFalse(front.inFront());
        assertEquals(1, changes);
    }

    @Test public void aScreenBuiltAgainBesideAnotherLeavesTheOtherItsCount() {
        front.onStarted();
        front.onStarted();
        front.watch(counts);
        front.onStoppedToBeRebuilt();
        front.onStarted();
        front.onRebuilt();
        front.onStopped();
        assertTrue(front.inFront());
        front.onStopped();
        assertFalse(front.inFront());
        assertEquals(1, changes);
    }

    @Test public void aRebuildNoStopCameBeforeCountsForNothing() {
        front.watch(counts);
        front.onStoppedToBeRebuilt();
        front.onRebuilt();
        front.onRebuilt();
        assertFalse(front.inFront());
        assertEquals(0, changes);
        front.onStarted();
        front.onRebuilt();
        assertTrue(front.inFront());
        assertEquals(1, changes);
    }

    @Test public void aWatcherThatLeftIsToldNothing() {
        front.watch(counts);
        front.stopWatching(counts);
        front.onStarted();
        assertEquals(0, changes);
    }

    /** A service that ends after the next one began to watch does not silence it. */
    @Test public void onlyTheWatcherInPlaceCanLeave() {
        Runnable other = () -> { };
        front.watch(counts);
        front.stopWatching(other);
        front.onStarted();
        assertEquals(1, changes);
    }
}
