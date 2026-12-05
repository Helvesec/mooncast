package tv.mooncast.receiver;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

import android.animation.TimeInterpolator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.view.View;
import android.widget.ImageView;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.media.HudFocus;
import tv.mooncast.receiver.media.HudLook;
import tv.mooncast.receiver.media.HudTracks;
import tv.mooncast.receiver.media.Overlay;

/** Exercises the production HUD focus and its animator at the Android view boundary. */
public final class HudFocusDepartureTest {
    /**
     * The focus appearance fades with the control that carries it. When the full HUD goes, its controls
     * fade from wholly opaque; the focused play button must not lose its focus look (white
     * ground and rim) while it is still drawn opaque.
     */
    @Test public void theFocusedButtonKeepsItsLookWhileTheFullHudFadesOut() throws Exception {
        Rig r = new Rig();
        r.apply(Overlay.Hud.FULL, HudFocus.Control.PLAY);
        r.finishAll();
        assertEquals(View.VISIBLE, r.controls.visibility);
        assertEquals(1, r.controls.alpha, 0);
        assertTrue("the button shows its focus while the HUD is up", r.focused("play"));
        r.apply(Overlay.Hud.HIDDEN, HudFocus.Control.PLAY);
        for (int ms = 0; ms < 180; ms += 16) {
            r.frameAll(ms / 180f);
            assertTrue(r.controls.alpha > 0);
            assertTrue("the button's focus fades with its parent", r.focused("play"));
        }
    }

    /**
     * The viewer hides the HUD with its arrow (Up, then OK): the arrow's white disc and black
     * pictogram are its focus look; they must fade out with the HUD, not vanish first.
     */
    @Test public void theFocusedHideArrowKeepsItsDiscWhileTheHudFadesOut() throws Exception {
        Rig r = new Rig();
        r.apply(Overlay.Hud.FULL, HudFocus.Control.HIDE);
        r.finishAll();
        assertEquals(R.drawable.hud_icon_disc, r.arrow.background);
        assertTrue(r.arrow.tinted);
        assertTrue(r.focused("hideTile"));
        r.apply(Overlay.Hud.HIDDEN, HudFocus.Control.HIDE);
        r.frameAll(0);
        assertEquals(1, r.controls.alpha, 0);
        assertEquals("the white disc of the arrow vanished while the controls are opaque",
                R.drawable.hud_icon_disc, r.arrow.background);
    }

    /** The same on the minimal HUD that every video start shows for 2 s. */
    @Test public void theFocusedMinimalButtonKeepsItsLookWhileItFadesOut() throws Exception {
        Rig r = new Rig();
        r.apply(Overlay.Hud.MINIMAL, HudFocus.Control.PLAY);
        r.finishAll();
        assertTrue(r.focused("minimalPlay"));
        r.apply(Overlay.Hud.HIDDEN, HudFocus.Control.PLAY);
        r.frameAll(0);
        assertEquals(1, r.minimal.alpha, 0);
        assertTrue("the minimal button lost its focus look while still opaque",
                r.focused("minimalPlay"));
    }

    @Test public void theFocusedBarKeepsItsLookUntilTheDepartureEnds() throws Exception {
        Rig r = new Rig();
        r.apply(Overlay.Hud.FULL, HudFocus.Control.BAR);
        r.finishAll();
        r.apply(Overlay.Hud.HIDDEN, null);
        for (int ms = 0; ms < 180; ms += 16) {
            r.frameAll(ms / 180f);
            assertTrue(r.focused("bar"));
            assertTrue(r.controls.alpha > 0);
        }
        r.finishAll();
        assertEquals(View.INVISIBLE, r.controls.visibility);
        r.apply(Overlay.Hud.FULL, HudFocus.Control.PLAY);
        assertFalse(r.focused("bar"));
        assertTrue(r.focused("play"));
    }

    @Test public void theChoiceRowsKeepTheirFocusAppearanceThroughoutDeparture()
            throws Exception {
        HudFocus.Control[] controls = {HudFocus.Control.QUALITY, HudFocus.Control.AUDIO,
                HudFocus.Control.SUBTITLES, HudFocus.Control.SPEED};
        for (int index = 0; index < controls.length; index++) {
            Rig r = new Rig();
            r.apply(Overlay.Hud.FULL, controls[index]);
            r.finishAll();
            assertTrue(r.choiceFocused(index));
            r.apply(Overlay.Hud.HIDDEN, null);
            for (int millis = 0; millis < 250; millis += 16) {
                r.frameAll(millis / 250f);
                assertTrue("row focus changed before its fade ended", r.choiceFocused(index));
            }
            r.finishAll();
            r.apply(Overlay.Hud.FULL, HudFocus.Control.PLAY);
            assertFalse(r.choiceFocused(index));
        }
    }

    /** Animations off: both moves are immediate, as HudMotionTest says (control probe). */
    @Test public void animationsOffStayImmediate() throws Exception {
        Rig r = new Rig();
        r.animations(false);
        r.apply(Overlay.Hud.MINIMAL, HudFocus.Control.PLAY);
        assertEquals(View.VISIBLE, r.minimal.visibility);
        assertEquals(1, r.minimal.alpha, 0);
        r.apply(Overlay.Hud.FULL, HudFocus.Control.PLAY);
        assertEquals(View.INVISIBLE, r.minimal.visibility);
        assertEquals(View.VISIBLE, r.controls.visibility);
        assertEquals(1, r.controls.alpha, 0);
        assertEquals(0, r.controls.y, 0);
        r.apply(Overlay.Hud.HIDDEN, HudFocus.Control.PLAY);
        assertEquals(View.INVISIBLE, r.controls.visibility);
        assertEquals(0, r.made().size());
    }

    @Test public void theButtonStaysPutWhenTheFullHudTakesOverTheMinimalOne() throws Exception {
        Rig r = new Rig();
        r.apply(Overlay.Hud.MINIMAL, HudFocus.Control.PLAY);
        r.finishAll();
        r.apply(Overlay.Hud.FULL, HudFocus.Control.PLAY);
        for (int ms = 0; ms < 180; ms += 16) {
            r.frameAll(ms / 180f);
            assertEquals(0, r.controls.y, 0);
            assertEquals(0, r.minimal.y, 0);
            assertEquals(1, r.controls.alpha + r.minimal.alpha, .0001);
            assertTrue(r.focused("minimalPlay"));
            assertTrue(r.focused("play"));
        }
        r.finishAll();
        assertEquals(View.INVISIBLE, r.minimal.visibility);
        assertEquals(View.VISIBLE, r.controls.visibility);
    }

    @Test public void anEarlyRelayKeepsBothButtonsOnTheSameUnfinishedRise() throws Exception {
        Rig r = new Rig();
        r.apply(Overlay.Hud.MINIMAL, HudFocus.Control.PLAY);
        r.frameAll(.25f);
        float height = r.minimal.y;
        assertTrue(height > 0);
        r.apply(Overlay.Hud.FULL, HudFocus.Control.PLAY);
        for (int ms = 0; ms < 180; ms += 16) {
            r.frameAll(ms / 180f);
            assertEquals(r.minimal.y, r.controls.y, .0001);
            assertTrue(r.controls.y <= height);
            height = r.controls.y;
        }
        r.finishAll();
        assertEquals(0, r.controls.y, 0);
    }

    @Test public void aFullHudRequestedDuringMinimalDepartureSharesEveryPosition() throws Exception {
        Rig r = new Rig();
        r.apply(Overlay.Hud.MINIMAL, HudFocus.Control.PLAY);
        r.finishAll();
        r.apply(Overlay.Hud.HIDDEN, null);
        r.frameAll(64 / 250f);
        float before = r.minimal.y;
        r.apply(Overlay.Hud.FULL, HudFocus.Control.PLAY);
        assertEquals(before, r.controls.y, .0001);
        assertEquals(before, r.minimal.y, .0001);
        for (int ms = 0; ms <= 300; ms += 16) {
            r.frameAll(ms / 300f);
            assertEquals("the two visible play buttons separated", r.minimal.y, r.controls.y, .0001);
        }
    }

    @Test public void backDuringTheRelayTakesBothPlayButtonsDownTogether() throws Exception {
        Rig r = new Rig();
        r.apply(Overlay.Hud.MINIMAL, HudFocus.Control.PLAY);
        r.finishAll();
        r.apply(Overlay.Hud.FULL, HudFocus.Control.PLAY);
        r.frameAll(64 / 300f);
        r.apply(Overlay.Hud.HIDDEN, null);
        for (int ms = 0; ms <= 250; ms += 16) {
            r.frameAll(ms / 250f);
            assertEquals("the leaving relay split into two buttons", r.controls.y, r.minimal.y, .0001);
        }
        r.finishAll();
        assertEquals(View.INVISIBLE, r.minimal.visibility);
        assertEquals(View.INVISIBLE, r.controls.visibility);
    }

    static final class Rig {
        final Surface controls = allocate(Surface.class), veil = allocate(Surface.class),
                minimal = allocate(Surface.class);
        final AndroidBoundaries runtime = new AndroidBoundaries(name ->
                name.equals("tv.mooncast.receiver.MediaHud")
                        || name.equals("tv.mooncast.receiver.HudChoiceRows")
                        || name.startsWith("tv.mooncast.receiver.HudMotion"))
                .replace("android.animation.Animator", Animation.class)
                .replace("android.animation.Animator$AnimatorListener", Listener.class)
                .replace("android.animation.AnimatorListenerAdapter", Adapter.class)
                .replace("android.animation.ValueAnimator", Values.class)
                .replace("android.animation.ValueAnimator$AnimatorUpdateListener", Update.class)
                .replace("android.view.animation.PathInterpolator", Path.class)
                .replace("tv.mooncast.receiver.hud.FocusFrame", FocusRecording.class);
        final Class<?> values;
        final Object hud;
        final Class<?> hudType;
        final Method apply;
        final Constructor<?> overlay;
        Arrow arrow;
        final Object[] choiceRows;
        final Object speedChoice;

        Rig() throws Exception {
            values = runtime.loadClass("android.animation.ValueAnimator");
            animations(true);
            Resources sizes = allocate(Dimensions.class);
            for (Surface s : new Surface[] {controls, veil, minimal}) {
                s.resources = sizes;
                s.visibility = View.INVISIBLE;
                s.alpha = 1;
            }
            Class<?> motionType = runtime.loadClass("tv.mooncast.receiver.HudMotion");
            Constructor<?> motion = motionType.getDeclaredConstructor(
                    View.class, View.class, View.class, java.util.function.IntSupplier.class);
            motion.setAccessible(true);
            hudType = runtime.loadClass("tv.mooncast.receiver.MediaHud");
            Class<?> frameType = runtime.loadClass("tv.mooncast.receiver.hud.FocusFrame");
            hud = allocate(hudType);
            set("look", HudLook.NONE);
            set("controls", controls);
            set("shade", veil);
            set("minimal", minimal);
            set("fullMotion", motion.newInstance(controls, veil, controls,
                    (java.util.function.IntSupplier) () -> 310));
            Object minimalMotion = motion.newInstance(minimal, veil, minimal,
                    (java.util.function.IntSupplier) () -> 310);
            set("minimalMotion", minimalMotion);
            Method share = motionType.getDeclaredMethod("shareVeil", motionType, motionType);
            share.setAccessible(true);
            share.invoke(null, get("fullMotion"), minimalMotion);
            for (String name : new String[] {"play", "minimalPlay", "hideTile", "bar"}) {
                set(name, allocate(frameType));
            }
            Class<?> choiceType = runtime.loadClass("tv.mooncast.receiver.HudChoiceRows");
            Object choices = allocate(choiceType);
            choiceRows = (Object[]) java.lang.reflect.Array.newInstance(frameType, 3);
            for (int i = 0; i < choiceRows.length; i++) choiceRows[i] = allocate(frameType);
            AndroidBoundaries.field(choices, "rows", choiceRows);
            speedChoice = allocate(frameType);
            AndroidBoundaries.field(choices, "speed", speedChoice);
            set("choices", choices);
            arrow = allocate(Arrow.class);
            set("hide", arrow);
            set("iconFocused", allocate(ColorStateList.class));
            apply = hudType.getDeclaredMethod("apply", HudLook.class);
            apply.setAccessible(true);
            overlay = Overlay.class.getDeclaredConstructor(boolean.class, boolean.class,
                    boolean.class, Overlay.Hud.class, boolean.class, boolean.class, String.class,
                    String.class, int.class, String.class, boolean.class, HudTracks.class);
            overlay.setAccessible(true);
        }

        void animations(boolean on) throws Exception {
            values.getField("enabled").setBoolean(null, on);
        }

        @SuppressWarnings("unchecked")
        List<Object> made() throws Exception {
            return (List<Object>) values.getField("made").get(null);
        }

        private Object get(String name) throws Exception {
            Field field = hudType.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(hud);
        }

        private void set(String name, Object value) throws Exception {
            Field field = hudType.getDeclaredField(name);
            field.setAccessible(true);
            field.set(hud, value);
        }

        boolean choiceFocused(int index) throws Exception {
            Object row = index == choiceRows.length ? speedChoice : choiceRows[index];
            return row.getClass().getField("focusedNow").getBoolean(row);
        }

        boolean focused(String frame) throws Exception {
            Object recording = get(frame);
            return recording.getClass().getField("focusedNow").getBoolean(recording);
        }

        /** What MediaHud.show then MediaHud.focus hand to apply, the look of an overlay. */
        void apply(Overlay.Hud shown, HudFocus.Control focus) throws Exception {
            Overlay o = (Overlay) overlay.newInstance(false, true, false, shown, false, false,
                    "0:10", "1:00", 166, null, true, HudTracks.UNKNOWN);
            HudLook now = ((HudLook) get("look")).shown(o).focused(
                    shown == Overlay.Hud.HIDDEN ? null : focus);
            apply.invoke(hud, now);
        }

        void frameAll(float fraction) throws Exception {
            for (Object animator : made()) {
                if (!animator.getClass().getField("over").getBoolean(animator)) {
                    animator.getClass().getMethod("frame", float.class).invoke(animator, fraction);
                }
            }
        }

        void finishAll() throws Exception {
            frameAll(1);
            for (Object animator : new ArrayList<>(made())) {
                animator.getClass().getMethod("end").invoke(animator);
            }
        }
    }

    public static class FocusRecording extends View {
        public boolean focusedNow;
        FocusRecording(Context context) { super(context); }
        public void focused(boolean now) { focusedNow = now; }
    }

    public static final class Arrow extends ImageView {
        public int background;
        public boolean tinted;
        Arrow(Context context) { super(context); }
        @Override public void setBackgroundResource(int id) { background = id; }
        @Override public void setImageTintList(ColorStateList tint) { tinted = tint != null; }
    }

    public static final class Path implements android.view.animation.Interpolator {
        public Path(float a, float b, float c, float d) {}
        @Override public float getInterpolation(float input) { return input; }
    }

    public interface Listener {
        void onAnimationEnd(Animation ended);
    }
    public static class Adapter implements Listener {
        @Override public void onAnimationEnd(Animation ended) {}
    }
    public static class Animation {
        final List<Listener> listeners = new ArrayList<>();
        public boolean over;
        public void addListener(Listener listener) { listeners.add(listener); }
        public void cancel() { end(); }
        public void end() {
            if (over) return;
            over = true;
            for (Listener listener : listeners) listener.onAnimationEnd(this);
        }
    }
    public interface Update { void onAnimationUpdate(Values values); }
    public static final class Values extends Animation {
        public static boolean enabled = true;
        public static final List<Object> made = new ArrayList<>();
        public long duration;
        private float value;
        private TimeInterpolator curve;
        private Update update;
        public static boolean areAnimatorsEnabled() { return enabled; }
        public static Values ofFloat(float... ignored) {
            Values one = new Values();
            made.add(one);
            return one;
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
