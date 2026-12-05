package tv.mooncast.receiver.music;

import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

public final class BackdropGamutTest {
    @Test public void saturatedBlueBlurHasNeitherAChromaStepNorAFlatPatch() {
        int width = 320, height = 40;
        int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
            pixels[y * width + x] = colour(.44 + x * .0005 + y * .0003, .17, 262 + x * .02);
        }
        ArtworkBlur.blur(pixels, width, height);
        ArtworkBackdrop.finish(pixels, width, height);
        for (int y = 0; y < height; y++) {
            Set<Integer> colours = new HashSet<>();
            int flat = 1;
            for (int x = 1; x < width; x++) {
                int previous = pixels[y * width + x - 1], current = pixels[y * width + x];
                colours.add(current);
                flat = previous == current ? flat + 1 : 1;
                if (x > 20 && x < width - 20) {
                    assertTrue("no broad flat patch in the blue gradient: " + flat, flat <= 8);
                }
                for (int shift : new int[] {0, 8, 16}) {
                    int step = Math.abs((current >>> shift & 255) - (previous >>> shift & 255));
                    assertTrue("no channel step across the blue gamut cusp: " + step, step <= 3);
                }
            }
            assertTrue("the blurred blue keeps its colour range", colours.size() >= 90);
        }
    }

    @Test public void theGamutShoulderKeepsLightnessAndHueForWarmAndBlueColours() {
        for (double hue : new double[] {30, 55, 80, 263, 264, 265, 270}) {
            int previous = 0;
            for (int i = 0; i < 80; i++) {
                int source = colour(.5, .10 + i * .001, hue);
                int shown = BackdropColour.of(source);
                double[] before = lab(source), after = lab(shown);
                double expected = (.5 + (before[0] - .5) * 1.3) * .8;
                assertTrue("the shoulder keeps perceptual lightness",
                        Math.abs(expected - after[0]) < .003);
                double angle = Math.atan2(before[2], before[1]) - Math.atan2(after[2], after[1]);
                assertTrue("the shoulder keeps perceptual hue", Math.abs(Math.sin(angle)) < .035);
                if (i > 0) {
                    double[] prior = lab(previous);
                    double step = Math.sqrt(Math.pow(after[0] - prior[0], 2)
                            + Math.pow(after[1] - prior[1], 2)
                            + Math.pow(after[2] - prior[2], 2));
                    // A channel approaching zero has a steep sRGB transfer curve.
                    // Perceptual distance measures the warm boundary without
                    // penalising a colour merely for retaining its full chroma.
                    assertTrue("chroma compression stays continuous: " + step, step <= .009);
                }
                previous = shown;
            }
        }
    }

    private static int colour(double light, double chroma, double hue) {
        double a = chroma * Math.cos(Math.toRadians(hue));
        double b = chroma * Math.sin(Math.toRadians(hue));
        double l = Math.pow(light + .3963377774 * a + .2158037573 * b, 3);
        double m = Math.pow(light - .1055613458 * a - .0638541728 * b, 3);
        double s = Math.pow(light - .0894841775 * a - 1.2914855480 * b, 3);
        return 0xff000000 | encode(4.0767416621 * l - 3.3077115913 * m + .2309699292 * s) << 16
                | encode(-1.2684380046 * l + 2.6097574011 * m - .3413193965 * s) << 8
                | encode(-.0041960863 * l - .7034186147 * m + 1.7076147010 * s);
    }

    private static int encode(double value) {
        double channel = value <= .0031308 ? value * 12.92
                : 1.055 * Math.pow(value, 1 / 2.4) - .055;
        return (int) Math.round(255 * Math.max(0, Math.min(1, channel)));
    }

    private static double[] lab(int colour) {
        double r = linear(colour >>> 16 & 255), g = linear(colour >>> 8 & 255);
        double b = linear(colour & 255);
        double l = Math.cbrt(.4122214708 * r + .5363325363 * g + .0514459929 * b);
        double m = Math.cbrt(.2119034982 * r + .6806995451 * g + .1073969566 * b);
        double s = Math.cbrt(.0883024619 * r + .2817188376 * g + .6299787005 * b);
        return new double[] {.2104542553 * l + .7936177850 * m - .0040720468 * s,
                1.9779984951 * l - 2.4285922050 * m + .4505937099 * s,
                .0259040371 * l + .7827717662 * m - .8086757660 * s};
    }

    private static double linear(int channel) {
        double n = channel / 255.0;
        return n <= .04045 ? n / 12.92 : Math.pow((n + .055) / 1.055, 2.4);
    }
}
