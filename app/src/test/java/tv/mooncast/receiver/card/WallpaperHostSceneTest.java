package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public final class WallpaperHostSceneTest {
    @Test public void theDefaultCloudShadowIsLocalAndAddsNoTint() {
        int[] pixels = new int[400 * 225];
        Arrays.fill(pixels, 0xffffffff);
        AwtMusicPen.Picture shaded = WallpaperHostScene.shade(
                new AwtMusicPen.Picture(400, 225, pixels));
        assertEquals(0xffffffff, shaded.pixels()[10 * 400 + 350]);
        int shelf = shaded.pixels()[220 * 400 + 76] & 255;
        assertTrue(shelf >= 40 && shelf <= 55);
        for (int pixel : shaded.pixels()) {
            assertEquals(pixel & 255, pixel >>> 8 & 255);
            assertEquals(pixel & 255, pixel >>> 16 & 255);
        }
        assertEquals("the photo is never overwritten", 0xffffffff, pixels[220 * 400 + 76]);
    }
}
