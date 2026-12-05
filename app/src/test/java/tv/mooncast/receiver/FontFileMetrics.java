package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * What the layout of a line of Instrument Sans needs from the font file of the app, read from
 * the file itself: its height above and below the baseline, the height of its capitals, and
 * how far each character moves the pen, at its default instance (weight 400, full width).
 * Chrome and Android both give a line of this font "normal" height the ascent and descent of
 * its hhea table, which are those of its OS/2 table too: the file says to use them
 * (USE_TYPO_METRICS). Kerning is not read: a width summed here is that of the characters
 * alone.
 */
final class FontFileMetrics {
    private static final File FONT = new File("src/main/res/font/instrument_sans.ttf");

    private final ByteBuffer font;
    private final int unitsPerEm;
    /** Above the baseline, and below it, in units of the em: positive both. */
    final double ascent;
    final double descent;
    /** The height of a capital, in units of the em (OS/2), which no table varies by weight. */
    final double capHeight;

    private FontFileMetrics(ByteBuffer font) {
        this.font = font;
        unitsPerEm = font.getShort(table("head") + 18) & 0xFFFF;
        int hhea = table("hhea");
        ascent = font.getShort(hhea + 4) / (double) unitsPerEm;
        descent = -font.getShort(hhea + 6) / (double) unitsPerEm;
        assertEquals("no line gap is counted", 0, font.getShort(hhea + 8));
        int os2 = table("OS/2");
        assertTrue("an OS/2 table that has the height of the capitals",
                (font.getShort(os2) & 0xFFFF) >= 2);
        capHeight = font.getShort(os2 + 88) / (double) unitsPerEm;
    }

    static FontFileMetrics instrumentSans() throws Exception {
        return new FontFileMetrics(ByteBuffer.wrap(Files.readAllBytes(FONT.toPath())));
    }

    /** The height of a line "normal", in units of the em: what Android gives a TextView. */
    double line() {
        return ascent + descent;
    }

    /** How wide {@code text} is at a size of 1, characters alone. */
    double width(String text) {
        int hhea = table("hhea");
        int metrics = font.getShort(hhea + 34) & 0xFFFF;
        int hmtx = table("hmtx");
        double width = 0;
        for (int i = 0; i < text.length(); i++) {
            int glyph = glyph(text.charAt(i));
            int entry = Math.min(glyph, metrics - 1);
            width += (font.getShort(hmtx + 4 * entry) & 0xFFFF) / (double) unitsPerEm;
        }
        return width;
    }

    /** The glyph of {@code c}, by the Unicode subtable of format 4 of the cmap. */
    private int glyph(char c) {
        int cmap = table("cmap");
        int subtables = font.getShort(cmap + 2) & 0xFFFF;
        for (int s = 0; s < subtables; s++) {
            int record = cmap + 4 + 8 * s;
            int platform = font.getShort(record) & 0xFFFF;
            int encoding = font.getShort(record + 2) & 0xFFFF;
            int at = cmap + font.getInt(record + 4);
            if ((font.getShort(at) & 0xFFFF) != 4) continue;
            if (!(platform == 3 && encoding == 1) && platform != 0) continue;
            int segments = (font.getShort(at + 6) & 0xFFFF) / 2;
            int ends = at + 14;
            int starts = ends + 2 * segments + 2;
            int deltas = starts + 2 * segments;
            int offsets = deltas + 2 * segments;
            for (int g = 0; g < segments; g++) {
                int end = font.getShort(ends + 2 * g) & 0xFFFF;
                if (c > end) continue;
                int start = font.getShort(starts + 2 * g) & 0xFFFF;
                if (c < start) break;
                int delta = font.getShort(deltas + 2 * g);
                int offset = font.getShort(offsets + 2 * g) & 0xFFFF;
                if (offset == 0) return (c + delta) & 0xFFFF;
                int found = font.getShort(offsets + 2 * g + offset + 2 * (c - start)) & 0xFFFF;
                return found == 0 ? 0 : (found + delta) & 0xFFFF;
            }
            throw new AssertionError("the font has no " + c);
        }
        throw new AssertionError("the font has no Unicode cmap of format 4");
    }

    private int table(String tag) {
        int tables = font.getShort(4) & 0xFFFF;
        for (int i = 0; i < tables; i++) {
            int entry = 12 + 16 * i;
            String found = new String(new byte[] {font.get(entry), font.get(entry + 1),
                    font.get(entry + 2), font.get(entry + 3)}, StandardCharsets.US_ASCII);
            if (found.equals(tag)) return font.getInt(entry + 8);
        }
        throw new AssertionError("the font has no table " + tag);
    }
}
