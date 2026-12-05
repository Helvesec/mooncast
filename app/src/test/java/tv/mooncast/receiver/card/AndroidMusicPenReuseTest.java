package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;
import tv.mooncast.receiver.card.MusicScreenDrawing.Pen;

/** Execute the Android adapter while counting the allocations at its framework boundary. */
public final class AndroidMusicPenReuseTest {
    @Test public void everyFadeFrameReusesTheNativeGradientsAndInflatedGlyph() throws Exception {
        checkGlass(810, false);
    }

    @Test public void aWide4kGlassKeepsEveryStrokeShaderAcrossItsFade() throws Exception {
        for (int width : new int[] {1353, 2020, 2706, 3840}) {
            checkGlass(width, false);
            checkGlass(width, true);
        }
    }

    private void checkGlass(int width, boolean blurred) throws Exception {
        AndroidBoundaries runtime = new AndroidBoundaries(name ->
                name.startsWith("tv.mooncast.receiver.card.AndroidMusicPen")
                        || name.startsWith("tv.mooncast.receiver.card.MusicPaintCache")
                        || name.equals("tv.mooncast.receiver.card.MusicCoverShadow"))
                .replace("android.content.res.Resources", Resources.class)
                .replace("android.graphics.Canvas", Canvas.class)
                .replace("android.graphics.RectF", Rect.class)
                .replace("android.graphics.Path", Path.class)
                .replace("android.graphics.Paint", Paint.class)
                .replace("android.graphics.Paint$FontMetrics", Metrics.class)
                .replace("android.graphics.Shader", Shader.class)
                .replace("android.graphics.LinearGradient", Linear.class)
                .replace("android.graphics.RadialGradient", Radial.class)
                .replace("android.text.TextPaint", Text.class)
                .replace("android.graphics.drawable.Drawable", Glyph.class);
        Class<?> resources = runtime.loadClass("android.content.res.Resources");
        Class<?> canvas = runtime.loadClass("android.graphics.Canvas");
        Class<?> type = runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen");
        Object framework = resources.getConstructor().newInstance();
        Object surface = canvas.getConstructor().newInstance();
        Pen pen = (Pen) type.getConstructor(resources).newInstance(framework);
        Box box = new Box(0, 0, width, width * 423f / 1353);
        int warmShaders = 0;
        for (int frame = 0; frame < 200; frame++) {
            type.getMethod("bind", canvas).invoke(pen, surface);
            pen.pushAlpha(frame / 199f);
            MusicCardGlassDrawable.drawGlass(pen, box, 22, 1, blurred);
            pen.glyph("airplay", box, 0xFFFFFFFF);
            pen.shadow(box, 20, 80, 18, 0x99000000);
            pen.popAlpha();
            type.getMethod("unbind").invoke(pen);
            int made = runtime.loadClass("android.graphics.Shader").getField("made").getInt(null);
            if (frame == 0) warmShaders = made;
            assertEquals("opacity never creates a new native gradient", warmShaders, made);
        }
        assertTrue("exercise the inner glass light and shadow shaders", warmShaders > 40);
        assertEquals(1, resources.getField("loaded").getInt(framework));
        assertEquals(1, runtime.loadClass("android.graphics.drawable.Drawable")
                .getField("tints").getInt(null));
        assertEquals(255, runtime.loadClass("android.graphics.drawable.Drawable")
                .getField("alpha").getInt(null));
        java.lang.reflect.Field held = type.getDeclaredField("canvas");
        held.setAccessible(true);
        assertEquals("a view never retains a completed frame's canvas", null, held.get(pen));
    }

    public static final class Resources {
        public int loaded;
        public Glyph getDrawable(int id, android.content.res.Resources.Theme theme) {
            loaded++;
            return new Glyph();
        }
    }
    public static class Shader {
        public static int made;
        public Shader() { made++; }
    }
    public static final class Linear extends Shader {
        public Linear(float x0, float y0, float x1, float y1, int a, int b,
                android.graphics.Shader.TileMode mode) { }
    }
    public static final class Radial extends Shader {
        public Radial(float x, float y, float r, int a, int b,
                android.graphics.Shader.TileMode mode) { }
    }
    public static class Paint {
        boolean antialias = true;
        public Paint(int flags) { }
        public Shader setShader(Shader shader) { return shader; }
        public void setColor(int colour) { }
        public void setAlpha(int alpha) { }
        public void setStyle(android.graphics.Paint.Style style) { }
        public void setStrokeWidth(float width) { }
        public boolean isAntiAlias() { return antialias; }
        public void setAntiAlias(boolean enabled) { antialias = enabled; }
    }
    public static final class Text extends Paint {
        public Text(int flags) { super(flags); }
        public void setFontFeatureSettings(String features) { }
    }
    public static final class Metrics {
        public float ascent, descent;
    }
    public static final class Rect {
        public void set(float l, float t, float r, float b) { }
    }
    public static final class Path {
        public void rewind() { }
        public void addRoundRect(Rect rect, float x, float y, android.graphics.Path.Direction d) { }
    }
    public static final class Canvas {
        public int save() { return 0; }
        public void restore() { }
        public boolean clipPath(Path path) { return true; }
        public void drawRect(Rect rect, Paint paint) { }
        public void drawRoundRect(Rect rect, float x, float y, Paint paint) { }
    }
    public static final class Glyph {
        public static int tints, alpha;
        public Glyph mutate() { return this; }
        public void setTint(int color) { tints++; }
        public void setAlpha(int value) { alpha = value; }
        public void setBounds(int l, int t, int r, int b) { }
        public void draw(Canvas canvas) { }
    }
}
