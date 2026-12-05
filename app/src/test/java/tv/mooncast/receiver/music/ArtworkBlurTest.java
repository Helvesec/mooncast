package tv.mooncast.receiver.music;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Random;
import org.junit.Test;

public final class ArtworkBlurTest {
    @Test public void theCopyNeverGrowsWithTheTelevisionOrTheSourceArtwork() {
        assertArrayEquals(new int[] {320, 320}, ArtworkBlur.dimensions(8192, 8192));
        assertArrayEquals(new int[] {320, 180}, ArtworkBlur.dimensions(3840, 2160));
        assertArrayEquals(new int[] {180, 320}, ArtworkBlur.dimensions(2160, 3840));
        assertArrayEquals(new int[] {1, 320}, ArtworkBlur.dimensions(1, Integer.MAX_VALUE));
        assertArrayEquals(new int[] {64, 90}, ArtworkBlur.dimensions(64, 90));
        assertEquals(320, ArtworkBlur.MAX_SIDE);
        assertEquals(2_048_000, ArtworkBlur.MAX_WORKING_BYTES);
        assertTrue("Pixel storage, including cached covers, stays below 2 MiB",
                ArtworkBlur.MAX_WORKING_BYTES < 2 * 1024 * 1024);
    }

    @Test public void invalidOrUnboundedPixelBuffersAreRejectedBeforeScratchAllocation() {
        assertThrows(IllegalArgumentException.class, () -> ArtworkBlur.dimensions(0, 1));
        assertThrows(IllegalArgumentException.class, () -> ArtworkBlur.dimensions(1, -1));
        assertThrows(IllegalArgumentException.class, () -> ArtworkBlur.blur(new int[1], 0, 1));
        assertThrows(IllegalArgumentException.class,
                () -> ArtworkBlur.blur(new int[321], 321, 1));
        assertThrows(IllegalArgumentException.class,
                () -> ArtworkBlur.blur(new int[321], 1, 321));
        assertThrows(IllegalArgumentException.class,
                () -> ArtworkBlur.blur(new int[1], Integer.MAX_VALUE, Integer.MAX_VALUE));
        assertThrows(IllegalArgumentException.class, () -> ArtworkBlur.blur(new int[9], 4, 4));
    }

    @Test public void flatLightDarkAndColouredCoversStayFlatIncludingTheEdges() {
        for (int colour : new int[] {0xffffffff, 0xff000000, 0xffa42d81}) {
            for (int[] size : new int[][] {{1, 1}, {1, 21}, {21, 1}, {320, 320}}) {
                int[] pixels = new int[size[0] * size[1]];
                Arrays.fill(pixels, colour);
                ArtworkBlur.blur(pixels, size[0], size[1]);
                for (int pixel : pixels) assertEquals(colour, pixel);
            }
        }
    }

    @Test public void theFastBlurMatchesIndependentNeighbourAveragesInBothDirections() {
        Random random = new Random(42);
        int width = 31, height = 23;
        int[] pixels = new int[width * height];
        for (int i = 0; i < pixels.length; i++) pixels[i] = 0xff000000 | random.nextInt(1 << 24);
        int[] expected = pixels.clone();
        for (int pass = 0; pass < 3; pass++) {
            expected = average(expected, width, height, true);
            expected = average(expected, width, height, false);
        }
        ArtworkBlur.blur(pixels, width, height);
        assertArrayEquals(expected, pixels);
    }

    @Test public void smallArtworkDetailsDisappearInsteadOfBeingEnlargedIntoTheBackdrop() {
        int width = 80, height = 60;
        int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                pixels[y * width + x] = ((x + y) & 1) == 0 ? 0xff000000 : 0xffffffff;
            }
        }
        ArtworkBlur.blur(pixels, width, height);
        for (int y = 22; y < height - 22; y++) {
            for (int x = 22; x < width - 22; x++) {
                int value = pixels[y * width + x] & 255;
                assertTrue("Fine details are averaged", value >= 125 && value <= 130);
            }
        }
    }

    private static int[] average(int[] source, int width, int height, boolean across) {
        int[] out = new int[source.length];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int result = 0xff000000;
                for (int shift : new int[] {16, 8, 0}) {
                    int sum = 0;
                    for (int offset = -24; offset <= 24; offset++) {
                        int xx = Math.max(0, Math.min(width - 1, x + (across ? offset : 0)));
                        int yy = Math.max(0, Math.min(height - 1, y + (across ? 0 : offset)));
                        sum += source[yy * width + xx] >>> shift & 255;
                    }
                    result |= (sum + 24) / 49 << shift;
                }
                out[y * width + x] = result;
            }
        }
        return out;
    }
}
