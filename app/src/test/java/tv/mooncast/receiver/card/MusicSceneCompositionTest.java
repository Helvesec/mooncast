package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

import android.graphics.Bitmap;
import java.lang.reflect.Method;
import java.util.List;
import org.junit.Test;

/** Calls the production View; the boundary records Android's layer and image commands. */
public final class MusicSceneCompositionTest {
    @Test public void enrichmentTurnsOneCoverWhileKeepingTheOutgoingBackdropWhole()
            throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        Bitmap oldCover = allocate(Bitmap.class), newCover = allocate(Bitmap.class);
        f.animations(false);
        f.track("Track", oldCover);
        f.complete();
        f.animations(true);
        f.time(100);
        f.track("Track", newCover);
        f.complete();
        f.time(650);
        f.frame();
        Class<?> pen = f.runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen");
        list(pen, "images").clear();
        list(pen, "imageAlphas").clear();
        pen.getField("shadows").setInt(null, 0);
        draw(f, "onDraw");
        assertEquals("the old face fades under the lens", List.of(oldCover, newCover),
                list(pen, "images"));
        float reveal = CardCurve.FAST_OUT_SLOW_IN.at(.5f);
        assertEquals(List.of(1 - reveal, reveal), list(pen, "imageAlphas"));
        assertEquals(180, (float) list(pen, "turnAngles").get(1), .001f);
        assertEquals(1 - reveal, (float) list(pen, "shadowAlphas").get(0), 0);
        assertEquals(1, pen.getField("shadows").getInt(null));
        pen.getField("translucent").set(null, newCover);
        list(pen, "imageAlphas").clear();
        draw(f, "onDraw");
        assertEquals("the outgoing face also fades under a transparent lens",
                List.of(1 - reveal, reveal), list(pen, "imageAlphas"));

        Class<?> canvas = MusicSceneRig.Canvas.class;
        list(canvas, "alphas").clear();
        canvas.getField("restores").setInt(null, 0);
        list(pen, "imageAlphas").clear();
        draw(f, "drawBackdrop");
        assertEquals(List.of(Math.round(reveal * 255)), list(canvas, "alphas"));
        assertEquals("shade and picture are composited together, not per primitive",
                List.of(1f, 1f), list(pen, "imageAlphas"));
        assertEquals(1, canvas.getField("restores").getInt(null));
    }

    @Test public void theRepeatedDecodedArtworkNeverStartsAnotherBackgroundFade()
            throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        Bitmap cover = allocate(Bitmap.class);
        f.animations(false);
        f.track("Track", cover);
        f.complete();
        f.animations(true);
        for (long now : new long[] {100, 650, 1200}) {
            f.time(now);
            f.track("Track", cover);
            assertNull(MusicSceneRig.value(f.screen, "beforeArtwork"));
            assertEquals(1, f.transition.alpha(), 0);
            Class<?> canvas = MusicSceneRig.Canvas.class;
            list(canvas, "alphas").clear();
            draw(f, "drawBackdrop");
            assertEquals("the opaque backdrop draws directly without another full-screen layer",
                    List.of(), list(canvas, "alphas"));
        }
    }

    @Test public void aMissingCoverLetsTheOldImageLeaveUnderTheTranslucentNote()
            throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.animations(false);
        f.track("Track", allocate(Bitmap.class));
        f.complete();
        f.animations(true);
        f.time(100);
        f.track("Track", null);
        f.time(650);
        f.frame();
        Class<?> pen = f.runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen");
        list(pen, "imageAlphas").clear();
        draw(f, "onDraw");
        assertEquals(List.of(1 - CardCurve.FAST_OUT_SLOW_IN.at(.5f)),
                list(pen, "imageAlphas"));
    }

    @Test public void failedBlurPreparationCoversTheWholePreviousBackdrop() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.animations(false);
        f.track("Track", allocate(Bitmap.class));
        f.complete();
        f.animations(true);
        f.time(100);
        f.track("Track", allocate(Bitmap.class));
        f.artwork.getClass().getMethod("complete", Bitmap.class)
                .invoke(f.artwork, new Object[] {null});
        f.time(650);
        f.frame();
        Class<?> canvas = MusicSceneRig.Canvas.class;
        list(canvas, "alphas").clear();
        draw(f, "drawBackdrop");
        float reveal = CardCurve.FAST_OUT_SLOW_IN.at(.5f);
        assertEquals(List.of(Math.round(reveal * 255)), list(canvas, "alphas"));
    }


    @Test public void failedBlurCoversALandscapeWithoutACutAtTheFinalFrame() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.animations(false);
        f.track("Track", null);
        f.animations(true);
        f.time(100);
        f.track("Track", allocate(Bitmap.class));
        f.artwork.getClass().getMethod("complete", Bitmap.class)
                .invoke(f.artwork, new Object[] {null});
        Class<?> pen = f.runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen");
        double previous = 0;
        for (long time : new long[] {1199, 1200}) {
            f.time(time);
            f.frame();
            list(pen, "fills").clear();
            list(MusicSceneRig.Canvas.class, "alphas").clear();
            draw(f, "drawBackdrop");
            int ground = (int) list(pen, "fills").get(0);
            assertEquals("each incoming scene starts with an opaque dark ground",
                    0xff080c12, ground);
            List<?> layers = list(MusicSceneRig.Canvas.class, "alphas");
            double reveal = layers.isEmpty() ? 1 : (int) layers.get(0) / 255.0;
            double pixel = .55 * f.landscape() * (1 - reveal) + (12.0 / 255) * reveal;
            if (time == 1199) previous = pixel;
            else assertEquals("the photo cannot disappear in the last millisecond",
                    previous, pixel, 1.0 / 255);
        }
    }

    @Test public void aDissolveFreezesItsMixtureAndDepartsAsOneGroup() throws Exception {
        for (boolean landscapeBefore : new boolean[] {false, true}) {
            MusicSceneRig f = new MusicSceneRig();
            Bitmap first = landscapeBefore ? null : allocate(Bitmap.class);
            Bitmap second = allocate(Bitmap.class);
            f.animations(false);
            f.track("First", first);
            if (first != null) f.complete();
            f.animations(true);
            f.time(100);
            f.track("First", second);
            f.complete();
            f.time(875); // The review's cover-before-sheet gap: 775 ms.
            f.track("Second", second);
            Class<?> pen = f.runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen");
            double previous = 0;
            for (long now : new long[] {1199, 1200}) {
                f.time(now);
                f.frame();
                float a = f.transition.alpha();
                float r = CardCurve.FAST_OUT_SLOW_IN.at(775f / 1100);
                list(pen, "imageAlphas").clear();
                draw(f, "onDraw");
                List<?> covers = list(pen, "imageAlphas");
                assertEquals("the outgoing face stays in its departing group",
                        landscapeBefore ? 1 : 2, covers.size());
                assertEquals("its own opacity is frozen under the departing group", a * r,
                        (float) covers.get(covers.size() - 1), .00001f);
                list(MusicSceneRig.Canvas.class, "alphas").clear();
                draw(f, "drawBackdrop");
                List<?> layers = list(MusicSceneRig.Canvas.class, "alphas");
                float incoming = (int) layers.get(layers.size() - 1) / 255f;
                float outgoing = landscapeBefore ? f.landscape() : (int) layers.get(0) / 255f;
                double pixel = .05 * (1 - outgoing) * (1 - incoming)
                        + .8 * outgoing * (1 - incoming) + .2 * incoming;
                double expected = .05 * (1 - a) + .8 * a * (1 - r) + .2 * a * r;
                assertEquals("both backdrops depart as one complete scene", expected, pixel,
                        1.0 / 255);
                if (now == 1199) previous = pixel;
                else assertEquals("no one-frame cut when the dissolve completes", previous,
                        pixel, .003);
                if (!landscapeBefore) {
                    assertEquals(Math.round(a * (1 - r) / (1 - a * r) * 255), layers.get(0));
                }
            }
        }
    }

    @Test public void aCoverToLandscapeDissolveAlsoFreezesAsOneDepartingGroup() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.host.now = () -> f.nowMs * 1_000_000L;
        f.animations(false);
        f.track("First", allocate(Bitmap.class));
        f.complete();
        f.animations(true);
        f.time(100);
        f.track("First", null);
        f.time(3100); f.refresh();
        f.time(3875);
        f.track("Second", null);
        double previous = 0;
        for (long now : new long[] {4199, 4200}) {
            f.time(now);
            f.frame();
            list(MusicSceneRig.Canvas.class, "alphas").clear();
            draw(f, "drawBackdrop");
            List<?> layers = list(MusicSceneRig.Canvas.class, "alphas");
            float outgoing = layers.isEmpty() ? 0 : (int) layers.get(0) / 255f;
            float incoming = f.landscape();
            float a = f.transition.alpha();
            float r = CardCurve.FAST_OUT_SLOW_IN.at(775f / 1100);
            double pixel = .05 * (1 - outgoing) * (1 - incoming)
                    + .8 * outgoing * (1 - incoming) + .2 * incoming;
            double expected = .05 * (1 - a) + .8 * a * (1 - r) + .2 * a * r;
            assertEquals(expected, pixel, 1.0 / 255);
            if (now == 4199) previous = pixel;
            else assertEquals(previous, pixel, .003);
        }
    }

    @Test public void unturnedArtworkKeepsTheSameDepartureAsTheNote() throws Exception {
        String draw = CardSource.body("MusicScreenView", "@Override protected void onDraw(");
        assertTrue(draw.contains("pen.isOpaque(cover)"));
        assertTrue(CardSource.body("AndroidMusicPen", "boolean isOpaque(")
                .contains("cover != null && !cover.hasAlpha()"));
        assertTrue(draw.contains("? outgoingArtwork() : 1 - artworkReveal()"));
        String covers = CardSource.body("MusicScreenDrawing",
                "public static float drawCoverTransition(Pen pen, Layout at, Content older");
        assertTrue(covers.contains("if (before != null)"));
        assertTrue(covers.contains("beforeAlpha * (turningArrival ? 1 - reveal : outgoing)"));
    }

    private static List<?> list(Class<?> type, String name) throws Exception {
        return (List<?>) type.getField(name).get(null);
    }

    private static void draw(MusicSceneRig f, String name) throws Exception {
        Class<?> canvas = MusicSceneRig.Canvas.class;
        Method draw = f.type.getDeclaredMethod(name, android.graphics.Canvas.class);
        draw.setAccessible(true);
        draw.invoke(f.screen, allocate(canvas));
    }
}
