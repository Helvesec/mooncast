package tv.mooncast.receiver.card;

import android.graphics.Bitmap;
import org.junit.Test;
import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

public final class CardSceneReuseTest {
    @Test public void unchangedMusicTicksDoNotRedrawTheScene() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.animations(false);
        f.track("Track", allocate(Bitmap.class));
        f.complete();
        int before = redraws(f);
        for (int i = 1; i <= 8; i++) {
            f.time(i * 500L);
            f.refresh();
        }
        assertEquals(before, redraws(f));
    }

    @Test public void theBackdropStillMovesBetweenCoversWhenItsSceneSharesStayUnchanged()
            throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.animations(false);
        f.track("Track", allocate(Bitmap.class));
        f.complete();
        f.animations(true);
        f.time(100);
        f.track("Track", allocate(Bitmap.class));
        f.complete();
        int before = redraws(f);
        f.time(500);
        f.frame();
        assertTrue(redraws(f) > before);
        assertEquals(0, f.landscape(), 0);
        assertEquals(0, f.credit(), 0);
    }

    @Test public void aNewCoverStillRedrawsWhenAnimationsAndBothLandscapeSharesAreOff()
            throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.animations(false);
        f.track("Track", allocate(Bitmap.class));
        f.complete();
        int before = redraws(f);
        f.track("Track", allocate(Bitmap.class));
        f.complete();
        assertTrue(redraws(f) > before);
        assertEquals(0, f.landscape(), 0);
        assertEquals(0, f.credit(), 0);
    }

    @Test public void repeatedCreditDrawingKeepsItsPlacementAndMetrics() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        Class<?> paintType = f.runtime.loadClass("android.graphics.Paint");
        Object paint = paintType.getConstructor().newInstance();
        tv.mooncast.receiver.AndroidBoundaries.field(f.scene, "attribution", paint);
        tv.mooncast.receiver.AndroidBoundaries.field(f.scene, "creditMetrics",
                allocate(android.graphics.Paint.FontMetrics.class));
        java.lang.reflect.Method place = f.scene.getClass().getDeclaredMethod(
                "creditPlacement", String.class, int.class, int.class);
        place.setAccessible(true);
        Object first = place.invoke(f.scene, "Photographer · CC0", 1920, 1080);
        for (int i = 0; i < 200; i++) {
            assertSame(first, place.invoke(f.scene, "Photographer · CC0", 1920, 1080));
        }
        assertEquals(1, paintType.getField("measurements").getInt(paint));
        assertEquals(1, paintType.getField("metrics").getInt(paint));
        assertNotSame(first, place.invoke(f.scene, "Another photographer · CC0", 1920, 1080));
        assertEquals(2, paintType.getField("measurements").getInt(paint));
    }

    public static final class Paint {
        public int measurements;
        public int metrics;
        public float measureText(String text) { measurements++; return text.length() * 12; }
        public float getFontMetrics(android.graphics.Paint.FontMetrics into) {
            metrics++;
            into.ascent = -20;
            into.descent = 5;
            return 25;
        }
    }

    @Test public void changingOnlyTheSceneAlphaDoesNotRepostItsLandscapeTimer() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.animations(false);
        f.track("Track", null);
        f.animations(true);
        f.time(100);
        f.track("Track", allocate(Bitmap.class));
        f.complete();
        Class<?> decoder = f.runtime.loadClass("tv.mooncast.receiver.card.MusicLandscapeBoundary");
        int scheduled = decoder.getField("scheduled").getInt(null);
        for (long now = 200; now < 1000; now += 16) {
            f.time(now);
            f.frame();
        }
        assertEquals(scheduled, decoder.getField("scheduled").getInt(null));
    }

    @Test public void drawingReusesTheCoverCoordinatesAndFontMetrics() throws Exception {
        String landscape = CardSource.body("CardScene", "private void drawLandscape(");
        assertFalse(landscape.contains("float[] cover ="));
        assertTrue(landscape.contains("getHeight(), cover)"));
        String clock = CardSource.body("CardScene", "private void drawClock(");
        assertFalse(clock.contains("getFontMetrics()"));
        assertTrue(clock.contains("getFontMetrics(clockMetrics)"));
        String credit = CardSource.body("CardScene", "private void drawCredit(");
        assertTrue(credit.contains("creditPlacement("));
        assertFalse(credit.contains("CardLandscapeCredit.place("));
    }

    private static int redraws(MusicSceneRig f) throws Exception {
        return f.runtime.loadClass("android.view.View").getField("invalidations").getInt(f.scene);
    }
}
