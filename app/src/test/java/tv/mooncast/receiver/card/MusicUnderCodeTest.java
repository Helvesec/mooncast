package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import android.graphics.Bitmap;
import org.junit.Test;

/** Another card clears the music words, while its picture and track state keep advancing. */
public final class MusicUnderCodeTest {
    @Test public void aCodeKeepsTheFadeAndNewTracksRunningUnderItsOwnVeil() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.visible(true);
        f.animations(false);
        f.track("First", allocate(Bitmap.class));
        f.complete();
        f.animations(true);
        f.time(100);
        f.track("Second", allocate(Bitmap.class));
        f.complete();
        f.time(650);
        f.frame();
        float alpha = f.transition.alpha();
        Object activity = allocate(f.runtime.loadClass("tv.mooncast.receiver.MusicActivity"));
        field(activity, "card", f.screen);
        activity.getClass().getMethod("onOtherCard", boolean.class).invoke(activity, true);
        assertEquals("the veil belongs to the code window", 0,
                f.runtime.loadClass("android.view.View").getField("visibility").getInt(f.screen));
        assertEquals(alpha, f.transition.alpha(), 0);
        f.time(2_400);
        f.frame();
        assertEquals(1, f.transition.alpha(), 0);
        assertEquals("Second", content(f).title());
        f.time(2_500);
        f.track("Third", allocate(Bitmap.class));
        f.complete();
        f.time(4_800);
        f.frame();
        assertEquals("Third", content(f).title());
        Object picture = f.transition.shown();
        activity.getClass().getMethod("onOtherCard", boolean.class).invoke(activity, false);
        assertSame("uncovering does not restart an old snapshot", picture, f.transition.shown());
        assertEquals(1, f.transition.alpha(), 0);
    }

    @Test public void anOpaqueCodeKeepsCurrentStateWithoutDrawingTheHiddenMusic() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.visible(true);
        f.animations(false);
        f.track("First", allocate(Bitmap.class));
        f.complete();
        f.animations(true);
        Object activity = allocate(f.runtime.loadClass("tv.mooncast.receiver.MusicActivity"));
        field(activity, "card", f.screen);
        f.runtime.loadClass("tv.mooncast.receiver.OverlayAccess")
                .getField("allowed").setBoolean(null, false);
        Class<?> codesType = f.runtime.loadClass("tv.mooncast.receiver.PairingCodeBoard");
        Object codes = codesType.getConstructor().newInstance();
        codesType.getField("showing").setBoolean(codes, true);
        field(activity, "codes", codes);
        activity.getClass().getMethod("onOtherCard", boolean.class).invoke(activity, true);
        assertFalse("a request is not yet an opaque window",
                (boolean) MusicSceneRig.value(f.screen, "coveredByOpaqueCard"));
        activity.getClass().getMethod("onCodeCover", boolean.class).invoke(activity, true);
        Class<?> view = f.runtime.loadClass("android.view.View");
        java.lang.reflect.Field draws = view.getField("invalidations");
        java.lang.reflect.Field frames = view.getField("animationPosts");
        draws.setInt(f.screen, 0);
        draws.setInt(f.scene, 0);
        frames.setInt(f.screen, 0);
        f.time(100);
        f.track("Second", allocate(Bitmap.class));
        f.complete();
        f.time(2400);
        f.refresh();
        assertEquals("Second", content(f).title());
        assertEquals(0, draws.getInt(f.screen));
        assertEquals(0, draws.getInt(f.scene));
        assertEquals(0, frames.getInt(f.screen));
        Class<?> pen = f.runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen");
        ((java.util.List<?>) pen.getField("texts").get(null)).clear();
        java.lang.reflect.Method draw = f.type.getDeclaredMethod("onDraw", android.graphics.Canvas.class);
        draw.setAccessible(true);
        draw.invoke(f.screen, allocate(MusicSceneRig.Canvas.class));
        assertTrue("a parent redraw also skips covered music primitives",
                ((java.util.List<?>) pen.getField("texts").get(null)).isEmpty());
        activity.getClass().getMethod("onCodeCover", boolean.class).invoke(activity, false);
        assertTrue("the code can still be logically shown during its departure",
                codesType.getField("showing").getBoolean(codes));
        assertEquals("Second", content(f).title());
        assertEquals(1, f.transition.alpha(), 0);
        assertTrue(draws.getInt(f.screen) > 0);
    }

    @Test public void codeAndFailureFadeTheMusicWordsButKeepItsCoverAndBackground()
            throws Exception {
        for (boolean code : new boolean[] {false, true}) {
            MusicSceneRig f = new MusicSceneRig();
            f.visible(true);
            f.animations(false);
            android.graphics.Bitmap cover = allocate(Bitmap.class);
            f.track("First", cover);
            f.complete();
            f.animations(true);
            Object activity = allocate(f.runtime.loadClass("tv.mooncast.receiver.MusicActivity"));
            field(activity, "card", f.screen);
            Class<?> codesType = f.runtime.loadClass("tv.mooncast.receiver.PairingCodeBoard");
            Object codes = codesType.getConstructor().newInstance();
            codesType.getField("showing").setBoolean(codes, code);
            field(activity, "codes", codes);
            f.time(100);
            activity.getClass().getMethod("onOtherCard", boolean.class).invoke(activity, true);
            assertEquals(1, titleAlpha(f), 0);
            f.time(190);
            f.frame();
            float halfway = titleAlpha(f);
            assertTrue(halfway > 0 && halfway < 1);
            f.time(280);
            f.frame();
            assertEquals(0, titleAlpha(f), 0);
            assertSame(cover, content(f).cover());
            assertEquals(1, f.transition.alpha(), 0);
            assertEquals(0, f.landscape(), 0);
            for (float alpha : textAlphas(f)) assertEquals(0, alpha, 0);
            activity.getClass().getMethod("onOtherCard", boolean.class).invoke(activity, false);
            f.time(370);
            f.frame();
            assertTrue(titleAlpha(f) > 0 && titleAlpha(f) < 1);
            f.time(460);
            f.frame();
            assertEquals(1, titleAlpha(f), 0);
        }
    }

    @Test public void coveringWordsWithoutAnimationsIsImmediate() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.animations(false);
        f.track("First", allocate(Bitmap.class));
        f.complete();
        f.type.getMethod("wordsCoveredByCard", boolean.class).invoke(f.screen, true);
        assertEquals(0, titleAlpha(f), 0);
        f.type.getMethod("wordsCoveredByCard", boolean.class).invoke(f.screen, false);
        assertEquals(1, titleAlpha(f), 0);
    }

    private static float titleAlpha(MusicSceneRig f) throws Exception {
        textAlphas(f);
        Class<?> pen = f.runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen");
        java.util.List<?> texts = (java.util.List<?>) pen.getField("texts").get(null);
        java.util.List<?> alphas = (java.util.List<?>) pen.getField("textAlphas").get(null);
        return (float) alphas.get(texts.indexOf("First"));
    }

    @SuppressWarnings("unchecked")
    private static java.util.List<Float> textAlphas(MusicSceneRig f) throws Exception {
        Class<?> pen = f.runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen");
        ((java.util.List<?>) pen.getField("texts").get(null)).clear();
        java.util.List<Float> alphas = (java.util.List<Float>) pen.getField("textAlphas").get(null);
        alphas.clear();
        java.lang.reflect.Method draw = f.type.getDeclaredMethod("onDraw", android.graphics.Canvas.class);
        draw.setAccessible(true);
        draw.invoke(f.screen, allocate(MusicSceneRig.Canvas.class));
        return alphas;
    }

    private static MusicScreenDrawing.Content content(MusicSceneRig rig) throws Exception {
        return (MusicScreenDrawing.Content) MusicSceneRig.value(rig.transition.shown(), "content");
    }
}
