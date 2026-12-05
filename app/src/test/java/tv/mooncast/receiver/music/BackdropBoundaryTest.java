package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class BackdropBoundaryTest {
    @Test public void coloursAlreadyInsideTheGamutKeepTheirFullChroma() {
        int checked = 0;
        for (int source : new int[] {0xffe0b090, 0xffc09080, 0xffb0a090,
                0xff9080a0, 0xffa08090, 0xff708080, 0xff7f7f7f}) {
            double[] tone = boosted(source);
            double[] rgb = rgb(tone[0], tone[1], tone[2]);
            for (double channel : rgb) assertTrue(Integer.toHexString(source)
                    + " fixture must fit: " + channel, channel >= 0 && channel <= 1);
            int expected = colour(rgb), shown = BackdropColour.of(source);
            assertEquals("no shoulder before the gamut boundary for "
                    + Integer.toHexString(source), expected, shown);
            checked++;
        }
        assertEquals(7, checked);
    }

    @Test public void warmColoursRetainNearlyAllTheirAvailableChroma() {
        for (int source : new int[] {0xffe1ad01, 0xffff8c00, 0xff8b4513,
                0xffc68642, 0xffd0a843, 0xffff3030}) {
            double[] tone = boosted(source);
            double low = 0, high = 1;
            for (int i = 0; i < 24; i++) {
                double middle = (low + high) / 2;
                if (inside(rgb(tone[0], tone[1] * middle, tone[2] * middle))) low = middle;
                else high = middle;
            }
            double[] actual = lab(BackdropColour.of(source));
            double expected = Math.hypot(tone[1], tone[2]) * low;
            assertTrue("warm boundary is not reduced by a blue-ray bound",
                    Math.hypot(actual[1], actual[2]) >= expected * .96);
        }
    }

    @Test public void oneChannelStepsStayBelowTheMeasuredPerceptualThreshold() {
        // The review's RGB cube: a single encoded step, sampled every six levels.
        // Ignore near-black outputs, where eight-bit quantisation dominates.
        int pairs = 0;
        for (int r = 0; r < 255; r += 6) for (int g = 0; g < 255; g += 6)
        for (int b = 0; b < 255; b += 6) {
            int source = 0xff000000 | r << 16 | g << 8 | b;
            double[] first = lab(BackdropColour.of(source));
            if (first[0] < .15) continue;
            for (int shift : new int[] {0, 8, 16}) {
                double[] second = lab(BackdropColour.of(source + (1 << shift)));
                double step = Math.sqrt(Math.pow(first[0] - second[0], 2)
                        + Math.pow(first[1] - second[1], 2)
                        + Math.pow(first[2] - second[2], 2));
                assertTrue(Integer.toHexString(source) + " perceptual step " + step, step < .009);
                pairs++;
            }
        }
        assertTrue(pairs > 230000);
    }

    private static double[] boosted(int colour) {
        double[] lab = lab(colour);
        return new double[] {Math.max(0, Math.min(1, (.5 + (lab[0] - .5) * 1.3) * .8)),
                lab[1] * 1.9, lab[2] * 1.9};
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

    private static double[] rgb(double light, double a, double b) {
        double l = Math.pow(light + .3963377774 * a + .2158037573 * b, 3);
        double m = Math.pow(light - .1055613458 * a - .0638541728 * b, 3);
        double s = Math.pow(light - .0894841775 * a - 1.2914855480 * b, 3);
        return new double[] {4.0767416621 * l - 3.3077115913 * m + .2309699292 * s,
                -1.2684380046 * l + 2.6097574011 * m - .3413193965 * s,
                -.0041960863 * l - .7034186147 * m + 1.7076147010 * s};
    }

    private static boolean inside(double[] rgb) {
        for (double channel : rgb) if (channel < 0 || channel > 1) return false;
        return true;
    }

    private static int colour(double[] rgb) {
        return 0xff000000 | encoded(rgb[0]) << 16 | encoded(rgb[1]) << 8 | encoded(rgb[2]);
    }

    private static int encoded(double n) {
        return (int) Math.round(255 * (n <= .0031308 ? n * 12.92
                : 1.055 * Math.pow(n, 1 / 2.4) - .055));
    }

    private static double linear(int channel) {
        double n = channel / 255.0;
        return n <= .04045 ? n / 12.92 : Math.pow((n + .055) / 1.055, 2.4);
    }
}
