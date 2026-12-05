package tv.mooncast.receiver;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

import android.animation.TimeInterpolator;
import android.content.Context;
import android.content.res.Resources;
import android.view.View;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.card.CardCurve;

/** Runs the production HUD adapter; only Android's animator and view boundary is recorded. */
public final class HudMotionTest {
    @Test public void theFullHudRisesAndFadesWithItsVeilThenSinksBeforeRemoval() throws Exception {
        Rig r = new Rig(true, true);
        r.show(true);
        assertEquals(View.VISIBLE, r.controls.visibility);
        assertEquals(0, r.controls.alpha, 0);
        assertEquals(334f, r.controls.y, .0001f);
        assertEquals(300, r.duration());
        for (int millis = 0; millis <= 300; millis += 15) {
            r.frame(millis / 300f);
            float eased = CardCurve.EASE_OUT.at(millis / 300f);
            assertEquals(eased, r.controls.alpha, .0001f);
            assertEquals(334f * (1 - eased), r.controls.y, .0001f);
            assertEquals(r.controls.alpha, r.veil.alpha, 0);
            assertEquals(0, r.veil.y, 0);
        }
        r.end();
        r.show(false);
        assertEquals(250, r.duration());
        assertEquals(View.VISIBLE, r.controls.visibility);
        for (int millis = 0; millis <= 250; millis += 10) {
            r.frame(millis / 250f);
            float eased = CardCurve.EASE_IN.at(millis / 250f);
            assertEquals(1 - eased, r.controls.alpha, .0001f);
            assertEquals(334f * eased, r.controls.y, .0001f);
            assertEquals(r.controls.alpha, r.veil.alpha, 0);
        }
        r.end();
        assertEquals(View.INVISIBLE, r.controls.visibility);
        assertEquals(View.INVISIBLE, r.veil.visibility);
    }

    @Test public void onlyTheMeasuredBottomBandTravelsWhileTitleAndVeilFadeInPlace()
            throws Exception {
        Rig r = new Rig(true, true, true);
        r.show(true);
        for (int ms = 0; ms <= 300; ms += 16) {
            r.frame(ms / 300f);
            assertEquals(0, r.controls.y, 0);
            assertEquals(0, r.veil.y, 0);
            assertEquals(334 * (1 - r.controls.alpha), r.moving.y, .0001);
            assertEquals(r.controls.alpha, r.veil.alpha, 0);
        }
        r.end();
        r.show(false);
        for (int ms = 0; ms <= 250; ms += 16) {
            r.frame(ms / 250f);
            assertEquals(0, r.controls.y, 0);
            assertEquals(334 * (1 - r.controls.alpha), r.moving.y, .0001);
        }
    }

    @Test public void motionUsesItsOwnTelevisionDurationsAndMeasuredCaptionClearance()
            throws Exception {
        String resources = new String(java.nio.file.Files.readAllBytes(java.nio.file.Path.of(
                "src/main/res/values/hud.xml")), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(resources.contains("<integer name=\"hud_enter_millis\">300</integer>"));
        assertTrue(resources.contains("<integer name=\"hud_leave_millis\">250</integer>"));
        assertTrue(resources.contains("<dimen name=\"hud_motion_caption_gap\">12dp</dimen>"));
    }

    @Test public void reversingAMoveKeepsTheRenderedPositionAndOpacity() throws Exception {
        for (boolean veil : new boolean[] {false, true}) {
            Rig r = new Rig(true, veil);
            r.show(true);
            r.frame(.3f);
            float alpha = r.controls.alpha, y = r.controls.y;
            Object old = r.current();
            r.show(false);
            r.frame(0);
            assertEquals(alpha, r.controls.alpha, 0);
            assertEquals(y, r.controls.y, 0);
            r.frame(.4f);
            alpha = r.controls.alpha;
            y = r.controls.y;
            r.show(true);
            r.frame(0);
            assertEquals(alpha, r.controls.alpha, 0);
            assertEquals(y, r.controls.y, 0);
            r.call(old, "end");
            assertEquals("retired animation hid the recalled HUD", View.VISIBLE,
                    r.controls.visibility);
            r.frame(1);
            r.end();
            assertEquals(1, r.controls.alpha, 0);
            assertEquals(0, r.controls.y, 0);
        }
    }

    @Test public void repeatedOverlaysDoNotRestartEitherHud() throws Exception {
        for (boolean veil : new boolean[] {false, true}) {
            Rig r = new Rig(true, veil);
            r.show(true);
            r.frame(.5f);
            Object move = r.current();
            float alpha = r.controls.alpha, y = r.controls.y;
            r.show(true);
            assertSame(move, r.current());
            assertEquals(alpha, r.controls.alpha, 0);
            assertEquals(y, r.controls.y, 0);
            assertEquals(1, r.created());
        }
    }

    @Test public void animationsOffAreImmediateForBothHuds() throws Exception {
        for (boolean veil : new boolean[] {false, true}) {
            Rig r = new Rig(false, veil);
            r.show(true);
            assertEquals(View.VISIBLE, r.controls.visibility);
            assertEquals(1, r.controls.alpha, 0);
            assertEquals(0, r.controls.y, 0);
            r.show(false);
            assertEquals(View.INVISIBLE, r.controls.visibility);
            assertEquals(0, r.controls.alpha, 0);
            assertEquals(0, r.created());
        }
    }

    @Test public void clearingRetiresTheAnimationAndTheNextVideoEntersFromBelow() throws Exception {
        Rig r = new Rig(true, true);
        r.show(true);
        r.frame(.4f);
        Object old = r.current();
        r.clear.invoke(r.motion);
        assertEquals(View.INVISIBLE, r.controls.visibility);
        assertEquals(View.INVISIBLE, r.veil.visibility);
        r.show(true);
        r.call(old, "end");
        assertEquals(View.VISIBLE, r.controls.visibility);
        assertEquals(0, r.controls.alpha, 0);
        assertEquals(334f, r.controls.y, .0001f);
    }

    @Test public void theTopArrowReservesItsWholeRoomBeforeEntryUntilDepartureEnds()
            throws Exception {
        Rig r = new Rig(true, true);
        Method drawn = r.motion.getClass().getDeclaredMethod("drawn");
        drawn.setAccessible(true);
        r.show(true);
        for (int ms = 0; ms <= 300; ms += 16) {
            r.frame(ms / 300f);
            assertTrue("the first frame must already keep top captions clear", (boolean) drawn.invoke(r.motion));
        }
        r.end();
        r.show(false);
        for (int ms = 0; ms <= 250; ms += 16) {
            r.frame(ms / 250f);
            assertTrue("top captions must wait for the last arrow frame", (boolean) drawn.invoke(r.motion));
        }
        r.end();
        assertFalse((boolean) drawn.invoke(r.motion));
        String source = new String(java.nio.file.Files.readAllBytes(java.nio.file.Path.of(
                "src/main/java/tv/mooncast/receiver/MediaOverlays.java")),
                java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(source.contains("above(hud.fullDrawn() ? Overlay.Hud.FULL : Overlay.Hud.HIDDEN)"));
    }

    @Test public void aSharedPositionCanOnlyBeSetByTheTwoHudRelay() throws Exception {
        Method shared = HudMotion.class.getDeclaredMethod("show", boolean.class, float.class);
        assertTrue(java.lang.reflect.Modifier.isPrivate(shared.getModifiers()));
    }

    static final class Rig {
        final Surface controls = allocate(Surface.class), veil = allocate(Surface.class),
                moving = allocate(Surface.class);
        final AndroidBoundaries runtime = new AndroidBoundaries(name ->
                name.startsWith("tv.mooncast.receiver.HudMotion"))
                .replace("android.animation.Animator", Animation.class)
                .replace("android.animation.Animator$AnimatorListener", Listener.class)
                .replace("android.animation.AnimatorListenerAdapter", Adapter.class)
                .replace("android.animation.ValueAnimator", Values.class)
                .replace("android.animation.ValueAnimator$AnimatorUpdateListener", Update.class);
        final Class<?> values = runtime.loadClass("android.animation.ValueAnimator");
        final Object motion;
        final Method show, clear;
        Rig(boolean animate, boolean withVeil) throws Exception {
            this(animate, withVeil, false);
        }
        Rig(boolean animate, boolean withVeil, boolean child) throws Exception {
            this(animate, withVeil, child, 310);
        }
        Rig(boolean animate, boolean withVeil, boolean child, int bandHeight) throws Exception {
            controls.resources = allocate(Dimensions.class);
            controls.visibility = veil.visibility = View.GONE;
            Class<?> type = runtime.loadClass("tv.mooncast.receiver.HudMotion");
            Constructor<?> constructor = type.getDeclaredConstructor(
                    View.class, View.class, View.class, java.util.function.IntSupplier.class);
            constructor.setAccessible(true);
            motion = constructor.newInstance(controls, withVeil ? veil : null,
                    child ? moving : controls, (java.util.function.IntSupplier) () -> bandHeight);
            show = type.getDeclaredMethod("show", boolean.class);
            show.setAccessible(true);
            clear = type.getDeclaredMethod("clear");
            clear.setAccessible(true);
            values.getField("enabled").setBoolean(null, animate);
        }
        void show(boolean up) throws Exception { show.invoke(motion, up); }
        Object current() throws Exception { return values.getField("last").get(null); }
        int created() throws Exception { return values.getField("created").getInt(null); }
        long duration() throws Exception { return values.getField("duration").getLong(current()); }
        void frame(float fraction) throws Exception {
            values.getMethod("frame", float.class).invoke(current(), fraction);
        }
        void end() throws Exception { call(current(), "end"); }
        void call(Object target, String name) throws Exception {
            target.getClass().getMethod(name).invoke(target);
        }
    }

    public interface Listener {
        void onAnimationEnd(Animation ended);
    }
    public static class Adapter implements Listener {
        @Override public void onAnimationEnd(Animation ended) {}
    }
    public static class Animation {
        final List<Listener> listeners = new ArrayList<>();
        public void addListener(Listener listener) { listeners.add(listener); }
        public void cancel() { end(); }
        public void end() { for (Listener listener : listeners) listener.onAnimationEnd(this); }
    }
    public interface Update { void onAnimationUpdate(Values values); }
    public static final class Values extends Animation {
        public static boolean enabled;
        public static Values last;
        public static int created;
        public long duration;
        private float value;
        private TimeInterpolator curve;
        private Update update;
        public static boolean areAnimatorsEnabled() { return enabled; }
        public static Values ofFloat(float... ignored) {
            created++;
            return last = new Values();
        }
        public Values setDuration(long millis) { duration = millis; return this; }
        public void setInterpolator(TimeInterpolator interpolator) { curve = interpolator; }
        public void addUpdateListener(Update listener) { update = listener; }
        public Object getAnimatedValue() { return value; }
        public void start() { frame(0); }
        public void frame(float fraction) {
            value = curve.getInterpolation(fraction);
            update.onAnimationUpdate(this);
        }
    }
    public static final class Surface extends View {
        Resources resources;
        int visibility;
        float alpha, y;
        Surface(Context context) { super(context); }
        @Override public Resources getResources() { return resources; }
        @Override public void setAlpha(float value) { alpha = value; }
        @Override public float getAlpha() { return alpha; }
        @Override public void setTranslationY(float value) { y = value; }
        @Override public float getTranslationY() { return y; }
        @Override public void setVisibility(int value) { visibility = value; }
        @Override public int getVisibility() { return visibility; }
    }
    public static final class Dimensions extends Resources {
        Dimensions() { super(null, null, null); }
        @Override public int getInteger(int id) {
            if (id == R.integer.hud_enter_millis) return 300;
            assertEquals(R.integer.hud_leave_millis, id);
            return 250;
        }
        @Override public float getDimension(int id) {
            if (id == R.dimen.hud_fit_captions_bottom) return 334;
            assertEquals(R.dimen.hud_motion_caption_gap, id);
            return 24;
        }
    }
}
