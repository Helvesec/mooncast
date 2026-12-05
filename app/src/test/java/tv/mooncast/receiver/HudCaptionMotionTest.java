package tv.mooncast.receiver;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

import android.content.res.Resources;
import android.view.View;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.card.CardCurve;
import tv.mooncast.receiver.media.Caption;
import tv.mooncast.receiver.media.CaptionLayout;

/** Actual animators drive caption layout; controls and captions never share visible ink. */
public final class HudCaptionMotionTest {
    @Test public void captionsShareEveryEntryAndDepartureFrameWithTheBottomBand()
            throws Exception {
        Rig r = new Rig();
        r.show(true);
        for (int ms = 0; ms <= 300; ms += 16) {
            r.frame(ms / 300f);
            assertEquals(CardCurve.EASE_OUT.at(ms / 300f), r.room(), .0001);
            assertEquals(334 * (1 - r.room()), r.controls.y, .0001);
            r.noOverlap();
        }
        r.end();
        r.show(false);
        for (int ms = 0; ms <= 250; ms += 16) {
            r.frame(ms / 250f);
            assertEquals(1 - CardCurve.EASE_IN.at(ms / 250f), r.room(), .0001);
            assertEquals(334 * (1 - r.room()), r.controls.y, .0001);
            r.noOverlap();
        }
        r.end();
        assertEquals(0, r.room(), 0);
    }

    @Test public void reversingKeepsCaptionsAndControlsTogetherWithoutASecondClock()
            throws Exception {
        Rig r = new Rig();
        r.show(true);
        r.frame(.4f);
        float room = r.room(), y = r.controls.y, alpha = r.controls.alpha;
        r.show(false);
        assertEquals(room, r.room(), 0);
        assertEquals(y, r.controls.y, 0);
        assertEquals(alpha, r.controls.alpha, 0);
        r.frame(.3f);
        room = r.room();
        y = r.controls.y;
        r.show(true);
        assertEquals(room, r.room(), 0);
        assertEquals(y, r.controls.y, 0);
        r.end();
        r.noOverlap();
        assertEquals(3, r.animations());
    }

    @Test public void repeatedOverlaysDoNotRestartTheCaptionsOrTheHud() throws Exception {
        Rig r = new Rig();
        r.show(true);
        r.frame(.4f);
        Object animation = r.last();
        r.show(true);
        assertSame(animation, r.last());
        r.end();
        r.show(true);
        assertEquals(1, r.room(), 0);
        assertEquals(1, r.animations());
    }

    @Test public void disabledAnimationsMoveBothBoundariesImmediately() throws Exception {
        Rig r = new Rig();
        r.values.getField("enabled").setBoolean(null, false);
        r.show(true);
        assertEquals(1, r.room(), 0);
        assertTrue(r.drawn());
        r.noOverlap();
        r.show(false);
        assertEquals(0, r.room(), 0);
        assertFalse(r.drawn());
        assertEquals(0, r.animations());
    }

    @Test public void captionsUseMeasuredBandHeightAndTitleDoesNotShareItsTranslation()
            throws Exception {
        String overlays = new String(Files.readAllBytes(Path.of("src/main/java/tv/mooncast/receiver/"
                + "MediaOverlays.java")), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(overlays.contains("hud.frames(captionMotion::hudMoved)"));
        assertTrue(overlays.contains("captionMotion.show()"));
        assertTrue(overlays.replaceAll("\\s+", "").contains("HudMotion.captionBoundary("
                + "below(videoHud),hud.distance(),captionMotion.room())"));
        assertTrue(overlays.contains("Math.round(hud.captionsBottom())"));
        String hud = new String(Files.readAllBytes(Path.of("src/main/java/tv/mooncast/receiver/"
                + "MediaHud.java")), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(hud.contains("new HudMotion(controls, shade, band, band::getHeight)"));
        assertTrue(hud.contains("new HudMotion(minimal, shade, minimal, band::getHeight)"));
        assertEquals(334, HudMotion.distance(310, 270, 24), 0);
        assertEquals("larger type moves the whole taller band", 624,
                HudMotion.distance(600, 270, 24), 0);
    }

    private static final class Rig {
        final HudMotionTest.Surface controls = allocate(HudMotionTest.Surface.class);
        final AndroidBoundaries runtime = new AndroidBoundaries(name ->
                name.startsWith("tv.mooncast.receiver.HudMotion")
                        || name.startsWith("tv.mooncast.receiver.HudCaptionMotion"))
                .replace("android.animation.Animator", HudFocusDepartureTest.Animation.class)
                .replace("android.animation.Animator$AnimatorListener",
                        HudFocusDepartureTest.Listener.class)
                .replace("android.animation.AnimatorListenerAdapter",
                        HudFocusDepartureTest.Adapter.class)
                .replace("android.animation.ValueAnimator", HudFocusDepartureTest.Values.class)
                .replace("android.animation.ValueAnimator$AnimatorUpdateListener",
                        HudFocusDepartureTest.Update.class);
        final Class<?> values = runtime.loadClass("android.animation.ValueAnimator");
        final Object hud, captions;
        final Method showHud, show, room, moved, hudRoom;
        boolean wanted;

        Rig() throws Exception {
            controls.resources = allocate(HudMotionTest.Dimensions.class);
            controls.visibility = View.GONE;
            Class<?> h = runtime.loadClass("tv.mooncast.receiver.HudMotion");
            Constructor<?> hc = h.getDeclaredConstructor(
                    View.class, View.class, View.class, java.util.function.IntSupplier.class);
            hc.setAccessible(true);
            hud = hc.newInstance(controls, null, controls,
                    (java.util.function.IntSupplier) () -> 310);
            hudRoom = method(h, "room");
            showHud = method(h, "show", boolean.class);
            Class<?> c = runtime.loadClass("tv.mooncast.receiver.HudCaptionMotion");
            Class<?> port = runtime.loadClass("tv.mooncast.receiver.HudCaptionMotion$Screen");
            Constructor<?> cc = c.getDeclaredConstructor(port);
            cc.setAccessible(true);
            Object screen = Proxy.newProxyInstance(runtime, new Class<?>[] {port},
                    (object, called, args) -> {
                        if (called.getName().equals("hudRoom")) return hudRoom.invoke(hud);
                        if (called.getName().equals("showHud")) showHud.invoke(hud, wanted);
                        return null;
                    });
            captions = cc.newInstance(screen);
            show = method(c, "show");
            room = method(c, "room");
            moved = method(c, "hudMoved");
            method(h, "frames", Runnable.class).invoke(hud, (Runnable) () -> {
                try { moved.invoke(captions); }
                catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            });
        }

        void show(boolean up) throws Exception {
            wanted = up;
            show.invoke(captions);
        }
        float room() throws Exception { return (float) room.invoke(captions); }
        boolean drawn() { return controls.visibility == View.VISIBLE && controls.alpha > 0; }
        @SuppressWarnings("unchecked") List<Object> made() throws Exception {
            return (List<Object>) values.getField("made").get(null);
        }
        Object last() throws Exception { return made().get(made().size() - 1); }
        int animations() throws Exception { return made().size(); }
        void frame(float at) throws Exception {
            Object last = last();
            assertEquals(wanted ? 300 : 250, values.getField("duration").getLong(last));
            values.getMethod("frame", float.class).invoke(last, at);
        }
        void end() throws Exception {
            Object last = last();
            values.getMethod("frame", float.class).invoke(last, 1);
            values.getMethod("end").invoke(last);
        }
        void noOverlap() throws Exception {
            Caption cue = Caption.atTheFoot("A caption");
            List<CaptionLayout.Block> laid = CaptionLayout.frame(1920, 1080, 1920, 1080)
                    .lay(List.of(cue), 334 * room(), 0, 58, 14,
                            words -> words.length() * 28);
            if (drawn()) {
                float quickTop = 1080 - 310 + controls.y;
                for (CaptionLayout.Block block : laid) {
                    assertTrue("caption ink reached Audio/Subtitles while drawn",
                            block.bottom < quickTop);
                }
            }
        }
        static Method method(Class<?> type, String name, Class<?>... parameters)
                throws Exception {
            Method m = type.getDeclaredMethod(name, parameters);
            m.setAccessible(true);
            return m;
        }
    }
}
