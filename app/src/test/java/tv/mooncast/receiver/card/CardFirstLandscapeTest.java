package tv.mooncast.receiver.card;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;
import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

/** The real home background draws its decoded photo and attribution through the same fade. */
public final class CardFirstLandscapeTest {
    @Test public void aSlowColdHomeStartsItsPhotoAndCreditFadeOnlyAfterDecode() throws Exception {
        Fixture f = new Fixture();
        f.start();
        f.at(700);
        assertEquals(0, f.photo(), 0);
        assertEquals(0, f.credit(), 0);
        f.reply(true);
        assertEquals("a decoder reply is not a fully visible first frame", 0, f.photo(), 0);
        assertEquals(0, f.credit(), 0);
        f.at(1250);
        float middle = CardCurve.FAST_OUT_SLOW_IN.at(.5f);
        assertEquals(middle, f.photo(), 1f / 255);
        assertEquals(middle, f.credit(), 1f / 255);
        f.at(1800);
        assertEquals(1, f.photo(), 0);
        assertEquals(1, f.credit(), 0);
    }

    @Test public void musicOwnsThePreparedFirstPhotoFadeButNotALaterRetry() throws Exception {
        Fixture f = new Fixture();
        f.start();
        f.at(700);
        f.reply(true);
        f.type.getMethod("usePreparedLandscape").invoke(f.scene);
        float content = CardCurve.FAST_OUT_SLOW_IN.at(.5f);
        field(f.scene, "landscapeAlpha", content);
        field(f.scene, "creditAlpha", content);
        f.at(1250);
        assertEquals("one content fade, not content times photo fade", content, f.photo(), 1f / 255);
        assertEquals(content, f.credit(), 1f / 255);

        Fixture retry = new Fixture();
        retry.start();
        retry.reply(false);
        retry.type.getMethod("usePreparedLandscape").invoke(retry.scene);
        retry.at(30_000);
        retry.reply(true);
        assertEquals("a retry after the music arrived still fades its first photo", 0,
                retry.photo(), 0);
        retry.at(30_550);
        assertEquals(content, retry.photo(), 1f / 255);
    }

    @Test public void aFirstPhotoThatSucceedsAfterFailureArrivesFromTheDarkGround()
            throws Exception {
        Fixture f = new Fixture();
        f.start();
        f.at(700);
        f.reply(false);
        assertEquals(0, f.photo(), 0);
        assertEquals(0, f.credit(), 0);
        f.at(30_700);
        assertEquals(2, f.requests());
        f.at(31_000);
        f.reply(true);
        float previous = 0;
        for (long now = 31_000; now <= 32_100; now += 11) {
            f.at(now);
            float alpha = f.photo();
            assertEquals(alpha, f.credit(), 1f / 255);
            assertTrue("no one-frame arrival after a failed decode", alpha - previous < .04f);
            previous = alpha;
        }
        assertEquals(1, previous, 0);
    }

    @Test public void disabledAnimationsShowTheFirstDecodedPhotoImmediatelyAndStayStill()
            throws Exception {
        Fixture f = new Fixture();
        f.enabled(false);
        f.start();
        f.at(700);
        f.reply(true);
        assertEquals(1, f.photo(), 0);
        assertEquals(1, f.credit(), 0);
        f.at(1800);
        assertEquals(1, f.photo(), 0);
        assertEquals(1, f.credit(), 0);
    }

    @Test public void hidingPausesTheFirstPhotoWithoutRestartingItsFade() throws Exception {
        Fixture f = new Fixture();
        f.start();
        f.reply(true);
        f.at(400);
        float before = f.photo();
        f.shown(false);
        f.at(5_000);
        assertEquals(before, f.photo(), 0);
        f.shown(true);
        assertEquals(before, f.photo(), 0);
        f.at(5_700);
        assertEquals(1, f.photo(), 0);
    }

    private static final class Fixture {
        final AndroidBoundaries runtime = new AndroidBoundaries(name ->
                name.startsWith("tv.mooncast.receiver.card.CardScene")
                || name.startsWith("tv.mooncast.receiver.card.CardLandscape")
                || name.startsWith(Boundary.class.getName()))
                .replace("android.view.View", View.class)
                .replace("tv.mooncast.receiver.card.CardMarkShadow", MarkShadow.class)
                .replace("android.graphics.Bitmap", Bitmap.class)
                .replace("android.graphics.RectF", RectF.class)
                .replace("android.graphics.Paint", Paint.class)
                .replace("android.graphics.Canvas", Canvas.class)
                .replace("android.graphics.drawable.Drawable", Drawable.class);
        final Class<?> type = runtime.loadClass("tv.mooncast.receiver.card.CardScene");
        final Class<?> boundary = runtime.loadClass(Boundary.class.getName());
        final Class<?> canvasType = runtime.loadClass("android.graphics.Canvas");
        final Object scene = allocate(type);
        final Object canvas = canvasType.getConstructor().newInstance();
        final Object scenes = boundary.getMethod("create").invoke(null);

        Fixture() throws Exception {
            field(scene, "landscapes", scenes);
            field(scene, "photographs", MusicSceneRig.value(scenes, "sequence"));
            field(scene, "landscapeAlpha", 1f);
            field(scene, "creditAlpha", 1f);
            field(scene, "cover", new float[4]);
            field(scene, "drawn", runtime.loadClass("android.graphics.RectF")
                    .getConstructor().newInstance());
            field(scene, "time", "12:00");
            field(scene, "placedText", "");
            Class<?> paint = runtime.loadClass("android.graphics.Paint");
            for (String name : List.of("landscape", "gradient", "clock",
                    "attribution", "attributionGround")) field(scene, name,
                            paint.getConstructor().newInstance());
            for (String name : List.of("logoShadow", "clockShadow")) field(scene, name,
                    runtime.loadClass("tv.mooncast.receiver.card.CardMarkShadow")
                            .getConstructor().newInstance());
            field(scene, "logo", runtime.loadClass("android.graphics.drawable.Drawable")
                    .getConstructor().newInstance());
            field(scene, "clockMetrics", allocate(android.graphics.Paint.FontMetrics.class));
            field(scene, "creditMetrics", allocate(android.graphics.Paint.FontMetrics.class));
            field(scene, "landscapeChanged", (Runnable) () -> {
                try { invoke("landscapeChanged"); }
                catch (Exception failure) { throw new AssertionError(failure); }
            });
        }
        void start() throws Exception { shown(true); }
        void shown(boolean shown) throws Exception {
            field(scene, "sceneVisible", shown);
            invoke("showLandscapes");
        }
        void at(long now) throws Exception {
            boundary.getField("now").setLong(null, now);
            boundary.getMethod("advance").invoke(null);
        }
        void enabled(boolean enabled) throws Exception {
            boundary.getField("enabled").setBoolean(null, enabled);
        }
        void reply(boolean success) throws Exception {
            boundary.getMethod("reply", boolean.class).invoke(null, success);
        }
        int requests() throws Exception { return boundary.getField("requests").getInt(null); }
        float photo() throws Exception { draw(); return canvasType.getField("photo").getFloat(canvas); }
        float credit() throws Exception { draw(); return canvasType.getField("credit").getFloat(canvas); }
        void draw() throws Exception {
            canvasType.getMethod("reset").invoke(canvas);
            Method draw = type.getDeclaredMethod("onDraw", canvasType);
            draw.setAccessible(true);
            draw.invoke(scene, canvas);
        }
        void invoke(String name) throws Exception {
            Method method = type.getDeclaredMethod(name);
            method.setAccessible(true);
            method.invoke(scene);
        }
    }

    public static final class Boundary {
        public static long now;
        public static boolean enabled = true;
        public static int requests;
        private static Consumer<android.graphics.Bitmap> pending;
        private static CardLandscapeScenes<android.graphics.Bitmap> scenes;
        public static Object create() {
            scenes = new CardLandscapeScenes<>((photo, w, h, done) -> {
                requests++;
                pending = done;
            }, image -> {}, () -> now, () -> enabled, new CardLandscapeScenes.Scheduler() {
                public void cancel(Runnable turn) { }
                public void after(Runnable turn, long millis) { }
            });
            return scenes;
        }
        public static void advance() { scenes.sequence.advance(); }
        public static void reply(boolean success) throws Exception {
            Consumer<android.graphics.Bitmap> completed = pending;
            pending = null;
            completed.accept(success ? allocate(android.graphics.Bitmap.class) : null);
        }
    }
    public static class View {
        public View(android.content.Context context, android.util.AttributeSet attributes) { }
        public int getWidth() { return 1920; }
        public int getHeight() { return 1080; }
        public boolean isAttachedToWindow() { return true; }
        public void invalidate() { }
    }
    public static final class RectF {
        public void set(float l, float t, float r, float b) { }
    }
    public static final class Bitmap {
        public int getWidth() { return 1920; }
        public int getHeight() { return 1080; }
    }
    public static final class Paint {
        public int alpha = 255;
        public void setAlpha(int value) { alpha = value; }
        public float measureText(String text) { return text.length() * 12; }
        public float getFontMetrics(android.graphics.Paint.FontMetrics into) {
            into.ascent = -20;
            into.descent = 5;
            return 25;
        }
    }
    public static final class MarkShadow {
        public void draw(Canvas canvas, float left, float top, float width,
                float height, int alpha) {
            assertEquals("landscapes keep their own header gradient", 0, alpha);
        }
    }
    public static final class Drawable {
        public void draw(Canvas canvas) { }
    }
    public static final class Canvas {
        public float photo;
        public float credit;
        private float alpha = 1;
        private final List<Float> saved = new ArrayList<>();
        public void reset() { photo = credit = 0; alpha = 1; saved.clear(); }
        public void drawColor(int color) { }
        public void drawRect(float l, float t, float r, float b, Paint paint) { }
        public void drawBitmap(Bitmap image, android.graphics.Rect from, RectF to, Paint paint) {
            photo = alpha * paint.alpha / 255f;
        }
        public void drawRoundRect(RectF rect, float rx, float ry, Paint paint) { }
        public void drawText(String text, float x, float y, Paint paint) {
            if (text.contains(" · ")) credit = alpha;
        }
        public int save() { saved.add(alpha); return saved.size(); }
        public int saveLayerAlpha(float l, float t, float r, float b, int value) {
            int result = save(); alpha *= value / 255f; return result;
        }
        public void restoreToCount(int count) {
            alpha = saved.get(count - 1);
            while (saved.size() >= count) saved.remove(saved.size() - 1);
        }
        public void translate(float x, float y) { }
        public void scale(float x, float y) { }
    }
}
