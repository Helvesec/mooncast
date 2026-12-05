package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import android.graphics.Bitmap;
import org.junit.Test;

public final class MusicSceneOpeningTest {
    @Test public void aPendingKnownCoverDoesNotMeanALandscapeAndArrivesInAFade() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.track("First", allocate(Bitmap.class));
        assertNull(f.transition.shown());
        assertNotNull(MusicSceneRig.value(f.scene, "artworkBackground"));
        assertEquals(0, f.landscape(), 0);
        assertEquals(0, f.credit(), 0);
        f.time(400);
        f.complete();
        assertEquals(0, f.transition.alpha(), 0);
        assertTrue(f.transition.moving());
        f.time(950);
        f.frame();
        assertTrue(f.transition.alpha() > 0 && f.transition.alpha() < 1);
        assertEquals(0, f.landscape(), 0);
        f.time(1500);
        f.frame();
        assertEquals(1, f.transition.alpha(), 0);
    }

    @Test public void stoppingKeepsTheLastSceneUntilItsWindowDetaches() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.animations(false);
        f.track("First", allocate(Bitmap.class));
        f.complete();
        Object shown = f.transition.shown();
        Object backdrop = MusicSceneRig.value(f.scene, "artworkBackground");
        f.invoke("stopFollowing");
        assertSame(shown, f.transition.shown());
        assertSame(backdrop, MusicSceneRig.value(f.scene, "artworkBackground"));
        assertEquals(0, f.landscape(), 0);
        f.invoke("onDetachedFromWindow");
        assertNull(f.transition.shown());
    }
}
