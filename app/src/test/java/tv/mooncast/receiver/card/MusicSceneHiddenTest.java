package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import android.graphics.Bitmap;
import org.junit.Test;

public final class MusicSceneHiddenTest {
    @Test public void anotherCardPausesTheVisibleFadeInsteadOfSkippingItsRemainder()
            throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.animations(false);
        f.track("First", null);
        f.animations(true);
        f.time(100);
        f.track("Second", allocate(Bitmap.class));
        f.complete();
        f.time(650);
        f.frame();
        float before = f.transition.alpha();
        f.type.getMethod("onVisibilityAggregated", boolean.class).invoke(f.screen, false);
        f.time(20_000);
        f.refresh();
        assertEquals(before, f.transition.alpha(), 0);
        assertEquals(before, f.landscape(), 0);
        f.type.getMethod("onVisibilityAggregated", boolean.class).invoke(f.screen, true);
        assertEquals(before, f.transition.alpha(), .00001f);
        assertEquals(before, f.landscape(), .00001f);
        f.time(20_550);
        f.frame();
        assertEquals(0, f.transition.alpha(), 0);
        assertEquals(0, f.landscape(), 0);
    }

    @Test public void switchingAnimationsOffWhileHiddenSettlesImmediately() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.animations(false);
        f.track("First", null);
        f.animations(true);
        f.time(100);
        f.track("Second", allocate(Bitmap.class));
        f.complete();
        f.type.getMethod("onVisibilityAggregated", boolean.class).invoke(f.screen, false);
        f.animations(false);
        f.time(20_000);
        f.refresh();
        assertFalse(f.transition.moving());
        assertEquals(0, f.landscape(), 0);
        f.type.getMethod("onVisibilityAggregated", boolean.class).invoke(f.screen, true);
        assertEquals(1, f.transition.alpha(), 0);
    }
}
