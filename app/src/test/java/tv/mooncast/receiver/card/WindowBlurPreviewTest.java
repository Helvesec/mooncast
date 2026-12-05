package tv.mooncast.receiver.card;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;

/** Checks only the declared host approximation, never the system compositor. */
public final class WindowBlurPreviewTest {
    @Test public void aFlatHostKeepsItsColourAndSize() {
        int[] pixels = new int[37 * 23];
        Arrays.fill(pixels, 0xff31637d);
        AwtMusicPen.Picture result = WindowBlurPreview.soften(
                new AwtMusicPen.Picture(37, 23, pixels), 6);
        assertEquals(37, result.width());
        assertEquals(23, result.height());
        assertArrayEquals(pixels, result.pixels());
    }

    @Test public void thePreviewSoftensHostDetailWithoutAddingAColour() {
        int[] pixels = new int[123 * 77];
        for (int y = 0; y < 77; y++) for (int x = 0; x < 123; x++) {
            pixels[y * 123 + x] = x < 61 ? 0xff000000 : 0xffff0000;
        }
        AwtMusicPen.Picture source = new AwtMusicPen.Picture(123, 77, pixels);
        AwtMusicPen.Picture result = WindowBlurPreview.soften(source, 7);
        int left = result.pixels()[38 * 123 + 58] >>> 16 & 255;
        int right = result.pixels()[38 * 123 + 64] >>> 16 & 255;
        assertTrue(left > 30 && right < 225 && right > left);
        assertTrue("the detail loses its hard edge", right - left < 150);
        for (int pixel : result.pixels()) {
            assertEquals(0, pixel & 0xffff);
            assertEquals(255, pixel >>> 24);
        }
        assertEquals("source stays untouched", 0xff000000, pixels[38 * 123 + 58]);
    }

    @Test public void theWindowUsesTheHostPixelsAtItsActualCoordinates() {
        AwtMusicPen.Picture source = new AwtMusicPen.Picture(3, 2,
                new int[] {1, 2, 3, 4, 5, 6});
        AwtMusicPen.Picture crop = WindowBlurPreview.crop(source, new Box(1, 0, 3, 2));
        assertEquals(2, crop.width());
        assertEquals(2, crop.height());
        assertArrayEquals(new int[] {2, 3, 5, 6}, crop.pixels());
    }
}
