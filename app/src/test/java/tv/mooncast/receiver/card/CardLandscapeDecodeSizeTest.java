package tv.mooncast.receiver.card;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** A same-shape landscape needs no crop buffer; other shapes keep only visible pixels. */
public class CardLandscapeDecodeSizeTest {
    @Test public void televisionShapesDoNotRequestAFullFrameCrop() {
        for (int[] screen : new int[][] {{1920, 1080}, {1280, 720}, {2560, 1440}, {3840, 2160}}) {
            int[] decoded = CardSceneGeometry.decodedSize(2560, 1440, screen[0], screen[1]);
            assertNull(CardSceneGeometry.cropIfNeeded(decoded[0], decoded[1],
                    screen[0], screen[1]));
        }
    }

    @Test public void differentShapesKeepTheCentredVisiblePixelsWithinTheScreenSize() {
        for (int[] screen : new int[][] {{1080, 2400}, {2560, 1080}, {960, 1200}, {800, 600}}) {
            int[] decoded = CardSceneGeometry.decodedSize(2560, 1440, screen[0], screen[1]);
            int[] crop = CardSceneGeometry.cropIfNeeded(decoded[0], decoded[1],
                    screen[0], screen[1]);
            assertArrayEquals(CardSceneGeometry.decodedCrop(decoded[0], decoded[1],
                    screen[0], screen[1]), crop);
            assertTrue(crop[2] - crop[0] <= screen[0]);
            assertTrue(crop[3] - crop[1] <= screen[1]);
            assertTrue(crop[0] > 0 || crop[1] > 0 || crop[2] < decoded[0] || crop[3] < decoded[1]);
        }
    }
}
