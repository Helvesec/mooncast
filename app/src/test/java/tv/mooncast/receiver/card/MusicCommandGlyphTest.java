package tv.mooncast.receiver.card;

import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;
import tv.mooncast.receiver.card.MusicScreenDrawing.Layout;

/** Visible dimensions of the packaged strokes, at the reference's screen size. */
public final class MusicCommandGlyphTest {
    @Test public void pauseHasTwoBroadWhiteBarsWithAQuietGap() {
        Layout at = MusicScreenDrawing.layout(1672, 941, 1672 / 960f);
        try (AwtMusicPen pen = new AwtMusicPen(1672, 941)) {
            pen.fill(at.screen(), 0xff000000, 0);
            pen.glyph("pause", at.round().inset(22 * at.unit()), 0xffffffff);
            int y = Math.round((at.round().top() + at.round().bottom()) / 2);
            int bars = 0, first = -1, last = -1;
            for (int x = (int) at.round().left(); x < at.round().right(); x++) {
                if ((pen.pixel(x, y) & 255) >= 220) {
                    if (first < 0) first = x;
                    last = x;
                    bars++;
                }
            }
            assertTrue("two strokes about 9.5 pixels wide", bars >= 18 && bars <= 20);
            int gap = last - first + 1 - bars;
            assertTrue("the clear gap is about seven pixels", gap >= 6 && gap <= 8);
            int x = first + 4, tall = 0;
            for (int row = (int) at.round().top(); row < at.round().bottom(); row++) {
                if ((pen.pixel(x, row) & 255) >= 128) tall++;
            }
            assertTrue("rounded bars stand about 33 pixels tall", tall >= 32 && tall <= 34);
        }
    }

    @Test public void theScreenSymbolFillsItsFrameAndItsTriangle() {
        Layout at = MusicScreenDrawing.layout(1672, 941, 1672 / 960f);
        try (AwtMusicPen pen = new AwtMusicPen(1672, 941)) {
            pen.fill(at.screen(), 0xff000000, 0);
            pen.glyph("airplay", at.airplay(), 0xffffffff);
            Box b = at.airplay();
            int left = 1672, right = 0, top = 941, bottom = 0;
            for (int y = (int) b.top(); y <= b.bottom(); y++) {
                for (int x = (int) b.left(); x <= b.right(); x++) {
                    if ((pen.pixel(x, y) & 255) < 128) continue;
                    left = Math.min(left, x); right = Math.max(right, x);
                    top = Math.min(top, y); bottom = Math.max(bottom, y);
                }
            }
            assertTrue("screen spans about 42 pixels", right - left >= 40);
            assertTrue("screen and triangle stand about 33 pixels", bottom - top >= 31);
            int middle = Math.round((b.left() + b.right()) / 2);
            for (int y = Math.round(b.top() + b.height() * .60f);
                    y < b.bottom() - 2; y++) {
                assertTrue("the triangle has a continuous white centre",
                        (pen.pixel(middle, y) & 255) >= 240);
            }
        }
    }

    @Test public void androidUsesTheSameMusicResourcesAsTheRaster() throws Exception {
        String glyph = CardSource.body("AndroidMusicPen", "@Override public void glyph(");
        assertTrue(glyph.contains("glyphInset(name, box, 0, color)"));
        String inset = CardSource.body("AndroidMusicPen", "@Override public void glyphInset(");
        assertTrue(inset.contains("case \"airplay\" -> R.drawable.music_airplay"));
        assertTrue(inset.contains("default -> R.drawable.music_pause"));
    }
}
