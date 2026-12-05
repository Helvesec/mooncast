package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import org.junit.Test;

/** Which screens count as a screen of a session in front of the home screen. */
public class SessionScreenWatchTest {
    /** The home screen, of which the system may build any number of instances. */
    private static final class Home extends Activity {}

    private final SessionFront front = new SessionFront();
    private int told;
    private final SessionScreenWatch watch = new SessionScreenWatch(front, Home.class);

    {
        front.watch(() -> told++);
    }

    /** The code, the mirror, a video or the music in front: it counts, and is told. */
    @Test public void anotherScreenOfTheAppInFrontCountsUntilItIsPaused() {
        Activity code = new Activity();
        watch.onActivityResumed(code);
        assertTrue(front.inFront());
        assertEquals(1, told);
        watch.onActivityPaused(code);
        assertFalse(front.inFront());
        assertEquals(1, told);
    }

    /** No instance of the home screen counts: not the one built again by the system either. */
    @Test public void noHomeScreenCounts() {
        Home home = new Home();
        watch.onActivityResumed(home);
        watch.onActivityResumed(new Home());
        assertFalse(front.inFront());
        watch.onActivityPaused(home);
        assertEquals(0, told);
    }

    /**
     * A home screen built again under the code is resumed, then paused: that pause takes
     * nothing from the screen of the session, which is still in front. Otherwise the count
     * would fall to 0, and the home screen built at the next turn would show its card under
     * the code.
     */
    @Test public void aHomeScreenPausedUnderASessionLeavesItInFront() {
        Activity code = new Activity();
        watch.onActivityResumed(code);
        Home rebuilt = new Home();
        watch.onActivityResumed(rebuilt);
        watch.onActivityPaused(rebuilt);
        assertTrue(front.inFront());
        assertEquals(1, told);
    }

    /** Started, stopped or built, a screen of a session is not in front. */
    @Test public void onlyResumingAndPausingCount() {
        Activity other = new Activity();
        watch.onActivityCreated(other, null);
        watch.onActivityStarted(other);
        assertFalse(front.inFront());
        watch.onActivityResumed(other);
        watch.onActivityStopped(other);
        watch.onActivityDestroyed(other);
        assertTrue(front.inFront());
        assertEquals(1, told);
    }
}
