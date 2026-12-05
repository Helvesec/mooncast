package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.card.MusicScreenDrawing.Align;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;
import tv.mooncast.receiver.card.MusicScreenDrawing.Pen;
import tv.mooncast.receiver.music.ArtworkBackdrop;
import tv.mooncast.receiver.music.BackdropShading;

public final class BackdropRenderingTest {
    @Test public void theCoverAndAllExactShadingPoolsShareOneFade() {
        for (float width : new float[] {1920, 3840}) {
            Box screen = new Box(17, 29, 17 + width, 29 + width * 9 / 16);
            RecordingPen pen = new RecordingPen();
            Object cover = new Object();
            MusicScreenDrawing.drawBackdrop(pen, screen, cover, .37f);
            assertEquals(List.of("push", "image", "ellipse", "ellipse", "ellipse", "pop"), pen.calls);
            assertSame(cover, pen.cover);
            assertEquals(.37f, pen.imageAlpha, 0);
            assertEquals(1, pen.alpha, 0);
            assertEquals(screen.left(), pen.imageBox.left(), 0);
            assertEquals(screen.width() * ArtworkBackdrop.ZOOM, pen.imageBox.width(), .001f);
            assertEquals(screen.height() * ArtworkBackdrop.ZOOM, pen.imageBox.height(), .001f);
            assertPool(pen.pools.get(0), screen, BackdropShading.LEFT_COLOUR,
                    BackdropShading.LEFT_X, BackdropShading.LEFT_Y,
                    BackdropShading.LEFT_RX, BackdropShading.LEFT_RY);
            assertPool(pen.pools.get(1), screen, BackdropShading.MIDDLE_COLOUR,
                    BackdropShading.MIDDLE_X, BackdropShading.MIDDLE_Y,
                    BackdropShading.MIDDLE_RX, BackdropShading.MIDDLE_RY);
            assertPool(pen.pools.get(2), screen, BackdropShading.TITLE_COLOUR,
                    BackdropShading.TITLE_X, BackdropShading.TITLE_Y,
                    BackdropShading.TITLE_RX, BackdropShading.TITLE_RY);
        }
    }

    @Test public void androidDrawsTheEllipseWithItsTransformedRadialShader() throws Exception {
        String ellipse = CardSource.body("AndroidMusicPen", "@Override public void ellipse(");
        ordered(ellipse, "canvas.save();", "canvas.translate(x, y);", "canvas.scale(rx, ry);",
                "shaders.get(true, 0, 0, 1, 0, center, center & 0xFFFFFF)",
                "bounds.set((box.left() - x) / rx, (box.top() - y) / ry,",
                "(box.right() - x) / rx, (box.bottom() - y) / ry);",
                "canvas.drawRect(bounds, paint);",
                "canvas.restore();");
        String radial = CardSource.body("AndroidMusicPen", "@Override public void radial(");
        ordered(radial, "paint.setShader(shaders.get(true, x, y, radius, 0, center,",
                "center & 0xFFFFFF));", "canvas.drawRoundRect(");
    }

    private static void ordered(String source, String... pieces) {
        int next = 0;
        for (String piece : pieces) {
            int found = source.indexOf(piece, next);
            assertTrue("missing Android drawing step: " + piece, found >= next);
            next = found + piece.length();
        }
    }

    private static void assertPool(Pool pool, Box screen, int colour,
            float x, float y, float rx, float ry) {
        assertEquals(screen, pool.box);
        assertEquals(colour, pool.colour);
        assertEquals(screen.left() + screen.width() * x, pool.x, .001f);
        assertEquals(screen.top() + screen.height() * y, pool.y, .001f);
        assertEquals(screen.width() * rx, pool.rx, .001f);
        assertEquals(screen.height() * ry, pool.ry, .001f);
        assertEquals(.37f, pool.alpha, 0);
    }

    private record Pool(Box box, int colour, float x, float y, float rx, float ry, float alpha) { }

    private static final class RecordingPen implements Pen {
        final List<String> calls = new ArrayList<>();
        final List<Pool> pools = new ArrayList<>();
        float alpha = 1, imageAlpha;
        Object cover;
        Box imageBox;
        @Override public void pushAlpha(float value) { calls.add("push"); alpha *= value; }
        @Override public void popAlpha() { calls.add("pop"); alpha = 1; }
        @Override public void image(Object value, Box box, float corner, float valueAlpha) {
            calls.add("image"); cover = value; imageBox = box; imageAlpha = alpha * valueAlpha;
        }
        @Override public void ellipse(Box box, int colour, float x, float y, float rx, float ry) {
            calls.add("ellipse"); pools.add(new Pool(box, colour, x, y, rx, ry, alpha));
        }
        @Override public void fill(Box box, int color, float corner) { fail("unexpected fill"); }
        @Override public void gradient(Box b, int t, int d, float c) { fail("unexpected gradient"); }
        @Override public void stroke(Box b, int t, int d, float c, float w) { fail("unexpected stroke"); }
        @Override public void sheen(Box box, float corner) { fail("unexpected sheen"); }
        @Override public void text(String t, Box b, float s, int c, boolean bold, Align a) {
            fail("unexpected text");
        }
        @Override public void glyph(String name, Box box, int color) { fail("unexpected glyph"); }
        @Override public void shadow(Box b, float c, float blur, float drop, int color) {
            fail("unexpected shadow");
        }
    }
}
