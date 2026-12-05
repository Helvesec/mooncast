package tv.mooncast.receiver.card;

import android.graphics.Bitmap;
import android.widget.ImageView;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;
import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

/** Calls of the production image renderer, including its real frame scheduling. */
public final class MusicCardCoverFadeTest {
    @Test public void aLateCoverFadesOnceAndRefreshDoesNotRestartIt() throws Exception {
        Rig r = new Rig(true);
        r.show(null, true);
        Bitmap cover = allocate(Bitmap.class);
        r.show(cover, false);
        assertEquals(0, r.image.alpha, 0);
        assertNotNull(r.image.next);
        r.frame(550);
        assertEquals(CardCurve.FAST_OUT_SLOW_IN.at(.5f), r.image.alpha, .0001f);
        r.show(cover, false);
        r.frame(1_100);
        assertEquals(1, r.image.alpha, 0);
        assertNull(r.image.next);
    }

    @Test public void disablingAnimationsCompletesTheImageImmediately() throws Exception {
        Rig r = new Rig(false);
        r.show(allocate(Bitmap.class), false);
        assertEquals(1, r.image.alpha, 0);
        assertNull(r.image.next);
        r = new Rig(true);
        r.show(allocate(Bitmap.class), false);
        r.enabled(false);
        r.frame(20);
        assertEquals(1, r.image.alpha, 0);
        assertNull(r.image.next);
    }

    @Test public void removalCancelsTheImageFramesAndKeepsTheBoxEmpty() throws Exception {
        Rig r = new Rig(true);
        r.show(allocate(Bitmap.class), false);
        Runnable old = r.image.next;
        r.show(null, true);
        assertNull(r.image.next);
        old.run();
        assertNull(r.image.next);
        assertNull(r.image.bitmap);
        assertEquals(android.view.View.GONE, r.sign.visibility);
    }

    private static final class Rig {
        final AndroidBoundaries runtime = new AndroidBoundaries(name ->
                name.equals("tv.mooncast.receiver.card.MusicCardArtwork"))
                .replace("android.os.SystemClock", Clock.class)
                .replace("android.animation.ValueAnimator", Animations.class);
        final Class<?> type = runtime.loadClass("tv.mooncast.receiver.card.MusicCardArtwork");
        final Image image = allocate(Image.class), sign = allocate(Image.class);
        final Object renderer;
        final Method show;
        Rig(boolean animate) throws Exception {
            image.alpha = 1;
            Constructor<?> constructor = type.getDeclaredConstructor(ImageView.class, ImageView.class);
            constructor.setAccessible(true);
            renderer = constructor.newInstance(image, sign);
            show = type.getDeclaredMethod("show", Bitmap.class, boolean.class, boolean.class);
            show.setAccessible(true);
            enabled(animate);
            time(0);
        }
        void enabled(boolean value) throws Exception {
            runtime.loadClass("android.animation.ValueAnimator").getField("enabled")
                    .setBoolean(null, value);
        }
        void time(long millis) throws Exception {
            runtime.loadClass("android.os.SystemClock").getField("now").setLong(null, millis);
        }
        void show(Bitmap bitmap, boolean waiting) throws Exception {
            show.invoke(renderer, bitmap, false, waiting);
        }
        void frame(long millis) throws Exception {
            time(millis);
            Runnable next = image.next;
            assertNotNull(next);
            image.next = null;
            next.run();
        }
    }

    public static final class Clock {
        public static long now;
        public static long uptimeMillis() { return now; }
    }
    public static final class Animations {
        public static boolean enabled;
        public static boolean areAnimatorsEnabled() { return enabled; }
    }
    public static final class Image extends ImageView {
        float alpha;
        int visibility;
        Bitmap bitmap;
        Runnable next;
        private Image() { super(null); }
        @Override public boolean isAttachedToWindow() { return true; }
        @Override public void setAlpha(float value) { alpha = value; }
        @Override public void setImageBitmap(Bitmap value) { bitmap = value; }
        @Override public void setImageResource(int ignored) { }
        @Override public void setVisibility(int value) { visibility = value; }
        @Override public void postOnAnimation(Runnable action) { next = action; }
        @Override public boolean removeCallbacks(Runnable action) {
            if (next != action) return false;
            next = null;
            return true;
        }
    }
}
