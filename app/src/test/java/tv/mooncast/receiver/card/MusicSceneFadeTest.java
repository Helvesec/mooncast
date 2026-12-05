package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

import android.graphics.Bitmap;
import org.junit.Test;

public final class MusicSceneFadeTest {
    @Test public void theLandscapeAndItsCreditLeaveWithTheCoverlessTrack() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.animations(false);
        f.track("First", null);
        assertEquals(1, f.landscape(), 0);
        f.animations(true);
        f.time(100);
        f.track("Second", allocate(Bitmap.class));
        f.complete();
        f.time(650);
        f.frame();
        assertTrue(f.transition.alpha() > 0 && f.transition.alpha() < 1);
        assertEquals(f.transition.alpha(), f.landscape(), 0);
        assertEquals(f.landscape(), f.credit(), 0);
        f.time(1200);
        f.frame();
        assertEquals(0, f.landscape(), 0);
        assertEquals(0, f.credit(), 0);
    }

    @Test public void theLandscapeAndCreditArriveWithTheNextCoverlessTrack() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.animations(false);
        f.track("First", allocate(Bitmap.class));
        f.complete();
        f.animations(true);
        f.time(100);
        f.track("Second", null);
        f.time(1200);
        f.frame();
        assertEquals(0, f.landscape(), 0);
        f.time(1750);
        f.frame();
        assertTrue(f.landscape() > 0 && f.landscape() < 1);
        assertEquals(f.transition.alpha(), f.landscape(), 0);
        assertEquals(f.landscape(), f.credit(), 0);
        f.time(2300);
        f.frame();
        assertEquals(1, f.landscape(), 0);
    }

    @Test public void disablingAnimationsSettlesBothTheMusicAndSceneWithoutMoreMovement()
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
        f.animations(false);
        f.frame();
        assertFalse(f.transition.moving());
        assertEquals(1, f.transition.alpha(), 0);
        assertEquals(0, f.landscape(), 0);
        f.time(5000);
        f.frame();
        assertEquals(0, f.landscape(), 0);
        f.track("Third", null);
        assertEquals(1, f.landscape(), 0);
        assertEquals(1, f.credit(), 0);
        assertFalse(f.transition.moving());
    }

    @Test public void theHeaderShadeFollowsTheVisiblePhotoWhenACoverArrivesLate()
            throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.host.now = () -> f.nowMs * 1_000_000L;
        f.animations(false);
        f.track("First", null);
        f.time(3000); f.refresh();
        assertEquals(0, f.headerShade());
        f.animations(true);
        f.time(3100);
        f.track("First", allocate(Bitmap.class));
        f.complete();
        f.time(3650);
        f.frame();
        float coverShare = CardCurve.FAST_OUT_SLOW_IN.at(.5f);
        assertEquals("the outgoing layer stays opaque underneath", 1, f.landscape(), 0);
        assertEquals(1 - coverShare, f.credit(), .00001f);
        assertEquals("the visible cover already needs its header ground",
                Math.round(255 * coverShare), f.headerShade());
        f.time(4200);
        f.frame();
        assertEquals(255, f.headerShade());

        f.time(4300);
        f.track("First", null);
        f.time(7300); f.refresh();
        f.time(7850);
        f.frame();
        assertEquals(coverShare, f.credit(), .00001f);
        assertEquals(Math.round(255 * (1 - coverShare)), f.headerShade());
        f.time(8400);
        f.frame();
        assertEquals(0, f.headerShade());
    }

    @Test public void theSceneAppliesEachAlphaToItsWholeLayer() throws Exception {
        String photo = CardSource.body("CardScene", "private void drawLandscapeLayer(");
        assertTrue(photo.contains("Math.round(landscapeAlpha * 255)"));
        assertTrue(photo.indexOf("drawColor(ground)") < photo.indexOf("photographs.departing()"));
        assertTrue(photo.indexOf("saveLayerAlpha") < photo.indexOf("photographs.departing()"));
        assertTrue(photo.indexOf("drawColor(landscapeShade)") < photo.indexOf("restoreToCount"));
        String scene = CardSource.body("CardScene", "@Override protected void onDraw(");
        assertTrue(scene.contains("Math.round(shownCredit * 255)"));
        assertTrue(scene.indexOf("saveLayerAlpha") < scene.indexOf("drawCredit("));
    }
}
