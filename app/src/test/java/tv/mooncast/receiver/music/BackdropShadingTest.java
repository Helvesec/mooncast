package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class BackdropShadingTest {
    @Test public void thePoolsLeaveTheTopUntouchedAndCombineTheirSrgbAlpha() {
        assertEquals(0, BackdropShading.alphaAt(.5, .1), 0);
        double atLeft = BackdropShading.alphaAt(.15, .82);
        double middleDistance = Math.hypot((.15 - .64) / .60, (.82 - .72) / .30);
        double middle = (77 / 255.0) * (1 - middleDistance);
        assertEquals(1 - (1 - 117 / 255.0) * (1 - middle), atLeft, .000001);
        assertTrue(BackdropShading.alphaAt(.64, .72) > .30);
        assertEquals(0x75000000, BackdropShading.LEFT_COLOUR);
        assertEquals(0x4d000000, BackdropShading.MIDDLE_COLOUR);
        assertEquals(0x61000000, BackdropShading.TITLE_COLOUR);
        assertTrue("the left edge of a long title also has a quiet field",
                BackdropShading.alphaAt(.12, .52) > .30);
        assertTrue("the state below the panel is shaded too",
                BackdropShading.alphaAt(.17, .97) > .20);
    }

    @Test public void cropUsesTheLeftAnchoredZoomAndIncludesBilinearNeighbours() {
        assertEquals("a hidden top edge cannot affect word contrast", 1,
                BackdropShading.textAlpha(0, 0, 24, 24), 0);
        assertEquals("a hidden right edge cannot affect word contrast", 1,
                BackdropShading.textAlpha(23, 12, 24, 24), 0);
        assertTrue("the middle source rows supply the words",
                BackdropShading.textAlpha(8, 13, 24, 24) < 1);
        assertTrue("a one-pixel source covers all word regions",
                BackdropShading.textAlpha(0, 0, 1, 1) < .1);
    }

    @Test public void sampleBoundsNeverClaimMoreShadeThanAnyCoveredTextPoint() {
        for (int[] size : new int[][] {{16, 9}, {9, 16}, {24, 24}}) {
            int width = size[0], height = size[1];
            double scale = Math.max(16 * ArtworkBackdrop.ZOOM / width,
                    9 * ArtworkBackdrop.ZOOM / height);
            double offsetX = (16 * ArtworkBackdrop.ZOOM - width * scale) / 2;
            double offsetY = (9 - height * scale) / 2;
            for (double x = .12; x <= .88; x += .02) {
                for (double y = .52; y <= .97; y += .01) {
                    if (y > .66 && y < .67) continue;
                    if (y >= .67 && (x < .17 || x > .83)) continue;
                    double sourceX = (x * 16 - offsetX) / scale - .5;
                    double sourceY = (y * 9 - offsetY) / scale - .5;
                    for (int dx = 0; dx <= 1; dx++) {
                        for (int dy = 0; dy <= 1; dy++) {
                            int sx = Math.max(0, Math.min(width - 1, (int) Math.floor(sourceX) + dx));
                            int sy = Math.max(0, Math.min(height - 1, (int) Math.floor(sourceY) + dy));
                            assertTrue("each bilinear contributor is protected conservatively",
                                    BackdropShading.textAlpha(sx, sy, width, height)
                                            <= BackdropShading.alphaAt(x, y) + .000001);
                        }
                    }
                }
            }
        }
    }
}
