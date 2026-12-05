package tv.mooncast.receiver.card;

import android.graphics.Bitmap;
import java.lang.reflect.Method;
import org.junit.Test;
import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

/** A stalled landscape worker cannot keep a coverless track's words hidden. */
public final class MusicSlowLandscapeTest {
    @Test public void openingHasItsOwnOneSecondDeadlineBeforeTheViewTicks() throws Exception {
        MusicSceneRig r = new MusicSceneRig();
        r.landscapeDecoder(true);
        r.time(10_000);
        r.track("First", null);
        assertNull(r.transition.shown());
        assertEquals(1, r.landscapeRequests());
        Runnable deadline = pending(r);
        assertNotNull("a null artwork reply must not cancel the landscape deadline", deadline);
        r.time(10_999);
        r.refresh();
        assertNull(r.transition.shown());
        r.time(11_000);
        deadline.run();
        assertEquals("First", content(r).title());
        assertNull(content(r).cover());
        r.time(12_100);
        r.frame();
        assertEquals(1, r.transition.alpha(), 0);
        r.time(18_000);
        r.landscapeComplete(allocate(Bitmap.class));
        assertEquals("late photo does not restart the words", 1, r.transition.alpha(), 0);
        assertEquals(0, reveal(r), 0);
        r.time(18_550);
        assertEquals(CardCurve.FAST_OUT_SLOW_IN.at(.5f), reveal(r), .0001f);
        r.time(19_100);
        assertEquals(1, reveal(r), 0);
    }

    @Test public void aCoverlessSuccessorStartsItsDepartureAfterOneSecond() throws Exception {
        MusicSceneRig r = new MusicSceneRig();
        r.animations(false);
        r.track("Before", allocate(Bitmap.class));
        r.complete();
        Object old = r.transition.shown();
        r.animations(true);
        r.landscapeDecoder(true);
        r.time(500);
        r.track("After", null);
        Runnable deadline = pending(r);
        r.time(1499);
        r.refresh();
        assertSame(old, r.transition.shown());
        assertFalse(r.transition.leaving());
        r.time(1500);
        deadline.run();
        assertTrue(r.transition.leaving());
        r.time(2600);
        r.frame();
        assertEquals("After", content(r).title());
        assertNull(content(r).cover());
        r.time(3700);
        r.frame();
        assertEquals(1, r.transition.alpha(), 0);
    }

    @Test public void disabledAnimationsNeverWaitForTheLandscape() throws Exception {
        MusicSceneRig r = new MusicSceneRig();
        r.animations(false);
        r.landscapeDecoder(true);
        r.track("First", null);
        assertEquals("First", content(r).title());
        assertEquals(1, r.transition.alpha(), 0);
        assertNull(pending(r));
    }

    private static Runnable pending(MusicSceneRig r) throws Exception {
        return (Runnable) r.runtime.loadClass("android.view.View")
                .getField("pending").get(r.screen);
    }

    private static float reveal(MusicSceneRig r) throws Exception {
        Method method = r.scene.getClass().getDeclaredMethod("landscapeReveal");
        method.setAccessible(true);
        return (float) method.invoke(r.scene);
    }

    private static MusicScreenDrawing.Content content(MusicSceneRig r) throws Exception {
        return (MusicScreenDrawing.Content) MusicSceneRig.value(r.transition.shown(), "content");
    }
}
