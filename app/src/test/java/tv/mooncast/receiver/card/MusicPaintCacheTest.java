package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;
import tv.mooncast.receiver.card.MusicScreenDrawing.Pen;

public final class MusicPaintCacheTest {
    @Test public void theWholeGlassReusesItsShadersAcrossTicksAndChangingOpacity() {
        int[] made = {0};
        MusicPaintCache<Object> cache = new MusicPaintCache<>((radial, a, b, c, d, e, f) -> {
            made[0]++;
            return new Object();
        });
        Object first = cache.get(false, 0, 10, 0, 20, 0x80FFFFFF, 0x10FFFFFF);
        for (int frame = 0; frame < 200; frame++) {
            assertSame(first, cache.get(false, 0, 10, 0, 20, 0x80FFFFFF, 0x10FFFFFF));
            for (int stroke = 0; stroke < 100; stroke++) {
                cache.get(false, 0, stroke, 0, 200 - stroke, 0x40FFFFFF, 0x10FFFFFF);
            }
        }
        assertEquals("one shader per geometry and palette, not per alpha or frame", 101, made[0]);
        cache.get(false, 0, 10, 0, 20, 0x70FFFFFF, 0x10FFFFFF);
        cache.get(true, 0, 10, 20, 0, 0x70FFFFFF, 0x10FFFFFF);
        assertEquals(103, made[0]);
    }

    @Test public void theAndroidPenKeepsItsGlyphsGeometryAndPrimitiveAlphaStack() throws Exception {
        String glyph = CardSource.body("AndroidMusicPen", "@Override public void glyphInset(");
        assertTrue(glyph.contains("Drawable icon = glyphs[at]"));
        assertTrue(glyph.contains("if (icon == null) { glyphs[at] = icon = resources.getDrawable"));
        assertTrue(glyph.contains("icon.setAlpha(Math.round(255 * alpha))"));
        assertFalse(glyph.contains("setTint(faded"));
        String stroke = CardSource.body("AndroidMusicPen", "@Override public void strokeInset(");
        assertTrue(stroke.contains("shaders.get("));
        assertFalse(stroke.contains("new "));
        String clip = CardSource.body("AndroidMusicPen", "private void clip(float");
        assertTrue(clip.contains("clip.rewind()"));
        assertFalse(clip.contains("new "));
        String push = CardSource.body("AndroidMusicPen", "@Override public void pushAlpha(");
        assertTrue(push.contains("alphas[depth++] = this.alpha"));
        assertFalse(push.contains("push("));
        String text = CardSource.body("AndroidMusicPen", "@Override public void text(");
        assertTrue(text.contains("text.getFontMetrics(metrics)"));
        assertTrue(text.contains("Line line = line(value, box.width(), size, bold)"));
        assertFalse(text.contains("new "));
    }

    @Test public void theCoverShadowReusesEveryPatchUntilItsGeometryChanges() {
        MusicCoverShadow shadow = new MusicCoverShadow();
        Recording pen = new Recording();
        Box box = new Box(100, 80, 460, 440);
        shadow.paint(pen, box, 20, 80, 18, 0x99000000);
        Box[] first = pen.boxes.clone();
        for (int frame = 0; frame < 100; frame++) {
            pen.at = 0;
            shadow.paint(pen, box, 20, 80, 18, 0x99000000);
            for (int i = 0; i < 9; i++) assertSame(first[i], pen.boxes[i]);
        }
        pen.at = 0;
        shadow.paint(pen, new Box(200, 160, 920, 880), 40, 160, 36, 0x99000000);
        assertFalse(first[0] == pen.boxes[0]);
    }

    private static final class Recording implements Pen {
        final Box[] boxes = new Box[9];
        int at;
        void record(Box box) { boxes[at++] = box; }
        public void pushAlpha(float alpha) { }
        public void popAlpha() { }
        public void image(Object image, Box box, float corner, float alpha) { }
        public void fill(Box box, int colour, float corner) { record(box); }
        public void gradient(Box box, int top, int bottom, float corner) { record(box); }
        public void gradientAcross(Box box, int left, int right) { record(box); }
        public void radial(Box box, int colour, float x, float y, float radius, float corner) {
            record(box);
        }
        public void stroke(Box box, int top, int bottom, float corner, float width) { }
        public void sheen(Box box, float corner) { }
        public void text(String text, Box box, float size, int color, boolean bold,
                MusicScreenDrawing.Align align) { }
        public void glyph(String name, Box box, int color) { }
        public void shadow(Box box, float corner, float blur, float drop, int color) { }
    }
}
