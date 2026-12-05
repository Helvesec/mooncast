package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

import android.content.res.Resources;
import android.view.WindowManager;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;

/** The real surface calls recording framework edges; no Android drawing is simulated. */
public final class CardWindowSurfaceTest {
    @Test public void aLiveFillKeepsItsChoiceWhenTheWindowIsScaled() throws Exception {
        Rig rig = new Rig(false);
        assertEquals(CardGlass.Fill.BLURRED, rig.call("fill"));
        rig.call("open");
        assertEquals(1, rig.blur.getField("followed").getInt(null));
        @SuppressWarnings("unchecked")
        Consumer<Boolean> changed = (Consumer<Boolean>) rig.blur.getField("listener").get(null);
        changed.accept(false);
        assertEquals(CardGlass.Fill.PLAIN, rig.call("fill"));
        Object old = rig.background();
        rig.scale(1.5f);
        assertNotSame(old, rig.background());
        assertEquals(CardGlass.Fill.PLAIN, rig.call("fill"));
        assertEquals(1.5f, rig.background().getClass().getField("scale")
                .getFloat(rig.background()), .001f);
        rig.call("close");
        rig.call("close");
        assertEquals(1, rig.blur.getField("unfollowed").getInt(null));
        assertSame(changed, rig.blur.getField("removed").get(null));
    }

    @Test public void anOwnSurfaceKeepsItsIdentityAndNeverSubscribesToTheLegacyFill()
            throws Exception {
        Rig rig = new Rig(true);
        assertSame(rig.own, rig.background());
        rig.call("open");
        rig.scale(1.75f);
        assertSame(rig.own, rig.background());
        assertEquals(1750, rig.own.getClass().getField("level").getInt(rig.own));
        rig.call("close");
        assertEquals(0, rig.blur.getField("followed").getInt(null));
        assertEquals(0, rig.blur.getField("unfollowed").getInt(null));
    }

    private static final class Rig {
        final Class<?> type, blur;
        final Object surface, window, own;
        Rig(boolean custom) throws Exception {
            AndroidBoundaries runtime = new AndroidBoundaries(name ->
                    name.equals("tv.mooncast.receiver.card.CardWindowSurface")
                    || name.equals("tv.mooncast.receiver.card.MusicWindowBlurApi31"))
                    .replace("android.os.Build$VERSION", Version.class)
                    .replace("android.graphics.drawable.Drawable", RecordingDrawable.class)
                    .replace("android.view.Window", RecordingWindow.class)
                    .replace("tv.mooncast.receiver.card.CardGlassDrawable", RecordingGlass.class)
                    .replace("tv.mooncast.receiver.card.MusicCardGlassDrawable", RecordingMusic.class)
                    .replace("tv.mooncast.receiver.card.WindowBlur", RecordingBlur.class);
            Class<?> drawable = runtime.loadClass("android.graphics.drawable.Drawable");
            Class<?> windowType = runtime.loadClass("android.view.Window");
            window = windowType.getConstructor().newInstance();
            own = custom ? drawable.getConstructor().newInstance() : null;
            blur = runtime.loadClass("tv.mooncast.receiver.card.WindowBlur");
            type = runtime.loadClass("tv.mooncast.receiver.card.CardWindowSurface");
            Constructor<?> made = type.getDeclaredConstructor(Resources.class,
                    WindowManager.class, windowType, float.class, float.class, drawable);
            made.setAccessible(true);
            surface = made.newInstance(null, null, window, 22f, 1f, own);
        }
        Object call(String name) throws Exception {
            Method method = type.getDeclaredMethod(name);
            method.setAccessible(true);
            return method.invoke(surface);
        }
        void scale(float value) throws Exception {
            Method method = type.getDeclaredMethod("scale", float.class);
            method.setAccessible(true);
            method.invoke(surface, value);
        }
        Object background() throws Exception {
            return window.getClass().getField("background").get(window);
        }
    }

    public static class Version { public static int SDK_INT = 31; }
    public static class RecordingDrawable {
        public int level;
        public boolean setLevel(int value) { level = value; return true; }
    }
    public static class RecordingWindow {
        public RecordingDrawable background;
        public void setBackgroundBlurRadius(int ignored) { }
        public void setBackgroundDrawable(RecordingDrawable value) { background = value; }
    }
    public static class RecordingMusic extends RecordingDrawable {
        public void blurred(boolean ignored) { }
    }
    public static class RecordingGlass extends RecordingDrawable {
        public final float scale;
        public CardGlass.Fill chosen;
        public RecordingGlass(Resources ignored, float corner, CardGlass.Form form, float scale) {
            this.scale = scale;
        }
        public CardGlass.Fill fill() { return chosen; }
        public void setFill(CardGlass.Fill fill) { chosen = fill; }
    }
    public static class RecordingBlur {
        public static int followed, unfollowed;
        public static Consumer<Boolean> listener, removed;
        public static boolean enabled(WindowManager ignored) { return true; }
        public static boolean follow(WindowManager ignored, Consumer<Boolean> value) {
            followed++;
            listener = value;
            return true;
        }
        public static void unfollow(WindowManager ignored, Consumer<Boolean> value) {
            unfollowed++;
            removed = value;
        }
    }
}
