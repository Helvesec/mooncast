package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.nio.file.Files;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.Test;

public final class ArtworkBackdropTest {
    @Test public void paleAndDarkArtworkLeaveWhiteWordsReadableThroughTheClearGlass() {
        for (int red : new int[] {0, 96, 192, 255}) {
            for (int green : new int[] {0, 96, 192, 255}) {
                for (int blue : new int[] {0, 96, 192, 255}) {
                    int result = finish(0xff000000 | red << 16 | green << 8 | blue);
                    for (double x = .12; x <= .88; x += .04) {
                        for (double y = .52; y <= .97; y += .02) {
                            if (y > .66 && y < .67) continue;
                            if (y >= .67 && (x < .17 || x > .83)) continue;
                            int background = shade(result, x, y);
                            int words = MusicGlassRecipe.composite(0xf2ffffff, background);
                            assertTrue("secondary words above the glass",
                                    contrast(words, background) >= 4.5);
                            for (float down : new float[] {0, .25f, .5f, 1}) {
                                int glass = MusicGlassRecipe.over(background, down);
                                words = MusicGlassRecipe.composite(0xf2ffffff, glass);
                                assertTrue("secondary words over the glass",
                                        contrast(words, glass) >= 4.5);
                            }
                        }
                    }
                }
            }
        }
    }

    @Test public void theMiddleTonesDarkenWithoutAnAddedColourOrAGreyVeil() {
        for (int grey = 0; grey <= 255; grey++) {
            int result = finish(0xff000000 | grey << 16 | grey << 8 | grey);
            int red = result >>> 16 & 255, green = result >>> 8 & 255, blue = result & 255;
            assertEquals(red, green);
            assertEquals(green, blue);
            assertTrue("neutral darkness without a raised grey floor", red <= grey);
        }
        int green = finish(0xff507d60);
        int red = green >>> 16 & 255, dominant = green >>> 8 & 255, blue = green & 255;
        assertTrue("the green area stays green", dominant > blue && blue > red);
        assertTrue("colour separation survives the darkening", dominant - red >= 45);
    }

    @Test public void brightAreasOutsideTheTextCropKeepTheirRangeWithoutDimmingTheWholeCover() {
        int size = 24;
        int[] pixels = new int[size * size];
        Arrays.fill(pixels, 0xff646464);
        for (int x = 0; x < size; x++) {
            int grey = 185 + x * 3;
            pixels[x] = 0xff000000 | grey << 16 | grey << 8 | grey;
        }
        ArtworkBackdrop.finish(pixels, size, size);
        assertEquals("a hidden bright edge does not dim the visible centre",
                finish(0xff646464), pixels[12 * size + 12]);
        assertTrue("bright areas are no longer flattened at the old ceiling",
                luminance(pixels[23]) > .3);
        for (int x = 1; x < size; x++) {
            assertTrue("every bright step survives the smooth tone curve",
                    (pixels[x] & 255) > (pixels[x - 1] & 255));
        }
    }

    @Test public void blueVioletAndPinkKeepTheirOwnHueInsteadOfTurningGreen() {
        for (int colour : new int[] {0xff424b91, 0xff584579, 0xff579bce,
                0xffc769a8, 0xffa85ead}) {
            int result = finish(colour);
            int red = result >>> 16 & 255, green = result >>> 8 & 255, blue = result & 255;
            assertTrue("blue and violet retain more blue than green", blue > green + 8);
            assertEquals("the warm/cool balance is retained", (colour >>> 16 & 255) > (colour & 255),
                    red > blue);
        }
        int warm = finish(0xffcc9e42);
        assertTrue("yellow and orange remain warm", (warm >>> 16 & 255) > (warm >>> 8 & 255));
        assertTrue((warm >>> 8 & 255) > (warm & 255));
    }

    @Test public void perceptualHueSurvivesTheToneCurveAndGamutLimitForWarmAndCoolCovers() {
        int[] samples = {0xffe1ad01, 0xffff8c00, 0xff8b4513, 0xffc68642, 0xffd0a843,
                0xff2050c8, 0xff8040c0, 0xffe070a0, 0xff507d60};
        for (int colour : samples) {
            double hue = hue(colour), shown = hue(finish(colour));
            double difference = Math.abs(hue - shown);
            difference = Math.min(difference, 360 - difference);
            assertTrue(Integer.toHexString(colour) + " OKLCh hue drift " + difference,
                    difference <= 2);
        }
    }

    private static double hue(int colour) {
        double red = linear(colour >>> 16 & 255), green = linear(colour >>> 8 & 255);
        double blue = linear(colour & 255);
        double l = Math.cbrt(.4122214708 * red + .5363325363 * green + .0514459929 * blue);
        double m = Math.cbrt(.2119034982 * red + .6806995451 * green + .1073969566 * blue);
        double s = Math.cbrt(.0883024619 * red + .2817188376 * green + .6299787005 * blue);
        double a = 1.9779984951 * l - 2.4285922050 * m + .4505937099 * s;
        double b = .0259040371 * l + .7827717662 * m - .8086757660 * s;
        return Math.toDegrees(Math.atan2(b, a));
    }

    @Test public void exposureProtectsTheTextForBothPortraitAndLandscapeCopies() {
        for (int[] size : new int[][] {{8, 24}, {24, 8}, {24, 24}}) {
            int[] pixels = new int[size[0] * size[1]];
            Arrays.fill(pixels, 0xffffffff);
            ArtworkBackdrop.finish(pixels, size[0], size[1]);
            for (int pixel : pixels) {
                for (double x = .12; x <= .88; x += .02) {
                    int shaded = shade(pixel, x, .52);
                    assertTrue("white cover at the least shaded title edge",
                            contrast(MusicGlassRecipe.composite(0xf2ffffff, shaded), shaded) >= 4.5);
                }
            }
        }
    }

    @Test public void finishingRejectsAnUnboundedOrMismatchedCopy() {
        for (int[] size : new int[][] {{321, 1}, {1, 321}, {0, 1}, {2, 2}}) {
            try {
                ArtworkBackdrop.finish(new int[1], size[0], size[1]);
                fail("only an existing bounded pixel copy is accepted");
            } catch (IllegalArgumentException expected) { }
        }
    }

    @Test public void androidFinishesTheBoundedCopyOnceAfterItsBlur() throws Exception {
        String source = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/music/ArtworkBlurBitmap.java").toPath()),
                StandardCharsets.UTF_8);
        String call = "ArtworkBackdrop.finish(pixels, size[0], size[1], titleTop);";
        assertEquals(1, source.split(java.util.regex.Pattern.quote(call), -1).length - 1);
        assertTrue(source.indexOf("ArtworkBlur.blur(pixels,") < source.indexOf(call));
        assertTrue(source.indexOf(call) < source.indexOf("copy.setPixels(pixels,"));
        assertTrue(source.contains("ArtworkBlur.dimensions(source.getWidth(), source.getHeight())"));
    }

    private static int finish(int colour) {
        int[] pixels = {colour};
        ArtworkBackdrop.finish(pixels, 1, 1);
        return pixels[0];
    }

    private static int shade(int colour, double x, double y) {
        double keep = 1 - BackdropShading.alphaAt(x, y);
        return 0xff000000 | (int) Math.round((colour >>> 16 & 255) * keep) << 16
                | (int) Math.round((colour >>> 8 & 255) * keep) << 8
                | (int) Math.round((colour & 255) * keep);
    }

    private static double contrast(int text, int background) {
        return (luminance(text) + .05) / (luminance(background) + .05);
    }

    private static double luminance(int colour) {
        return .2126 * linear(colour >>> 16 & 255) + .7152 * linear(colour >>> 8 & 255)
                + .0722 * linear(colour & 255);
    }

    private static double linear(int value) {
        double v = value / 255.0;
        return v <= .04045 ? v / 12.92 : Math.pow((v + .055) / 1.055, 2.4);
    }
}
