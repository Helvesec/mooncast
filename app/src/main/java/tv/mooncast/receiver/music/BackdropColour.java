package tv.mooncast.receiver.music;

/** Perceptual tone and chroma adjustment without steering the cover's hue. */
final class BackdropColour {
    private BackdropColour() { }

    static int of(int colour) {
        double r = linear(colour >>> 16 & 255), g = linear(colour >>> 8 & 255);
        double b = linear(colour & 255);
        double l = Math.cbrt(.4122214708 * r + .5363325363 * g + .0514459929 * b);
        double m = Math.cbrt(.2119034982 * r + .6806995451 * g + .1073969566 * b);
        double s = Math.cbrt(.0883024619 * r + .2817188376 * g + .6299787005 * b);
        double light = .2104542553 * l + .7936177850 * m - .0040720468 * s;
        double a = 1.9779984951 * l - 2.4285922050 * m + .4505937099 * s;
        double yellow = .0259040371 * l + .7827717662 * m - .8086757660 * s;
        light = Math.max(0, Math.min(1, (.5 + (light - .5) * 1.3) * .80));
        a *= 1.9;
        yellow *= 1.9;
        // Only the blue hue rays can cross a gap and re-enter sRGB. Blend a
        // continuous inner boundary around that cusp; elsewhere use the exact
        // boundary, preserving colours that already fit after the tone curve.
        double hue = Math.toDegrees(Math.atan2(yellow, a));
        if (hue < 0) hue += 360;
        double blue = smooth(250, 260, hue) * (1 - smooth(275, 285, hue));
        double limit = boundary(light, a, yellow, blue == 1);
        if (blue > 0 && blue < 1) {
            limit += blue * (boundary(light, a, yellow, true) - limit);
        }
        // The shoulder begins at the boundary. A small inward roll-off keeps
        // out-of-gamut gradients distinct instead of flattening at that limit.
        if (limit < 1) {
            double excess = (1 - limit) / limit;
            double scale = limit == 0 ? 0
                    : limit * (1 - .02 * -Math.expm1(-excess * excess / .02));
            a *= scale;
            yellow *= scale;
        }
        l = cube(light + .3963377774 * a + .2158037573 * yellow);
        m = cube(light - .1055613458 * a - .0638541728 * yellow);
        s = cube(light - .0894841775 * a - 1.2914855480 * yellow);
        return 0xff000000 | encoded(4.0767416621 * l - 3.3077115913 * m + .2309699292 * s) << 16
                | encoded(-1.2684380046 * l + 2.6097574011 * m - .3413193965 * s) << 8
                | encoded(-.0041960863 * l - .7034186147 * m + 1.7076147010 * s);
    }

    private static double smooth(double low, double high, double value) {
        double t = Math.max(0, Math.min(1, (value - low) / (high - low)));
        return t * t * (3 - 2 * t);
    }

    private static double boundary(double light, double a, double b, boolean bound) {
        if (inside(light, a, b, bound)) return 1;
        double low = 0, high = 1;
        for (int step = 0; step < 18; step++) {
            double middle = (low + high) / 2;
            if (inside(light, a * middle, b * middle, bound)) low = middle;
            else high = middle;
        }
        return low;
    }

    private static boolean inside(double light, double a, double b, boolean bound) {
        double l = .3963377774 * a + .2158037573 * b;
        double m = -.1055613458 * a - .0638541728 * b;
        double s = -.0894841775 * a - 1.2914855480 * b;
        return channel(light, l, m, s, 4.0767416621, -3.3077115913, .2309699292, bound)
                && channel(light, l, m, s, -1.2684380046, 2.6097574011, -.3413193965, bound)
                && channel(light, l, m, s, -.0041960863, -.7034186147, 1.7076147010, bound);
    }

    private static boolean channel(double light, double l, double m, double s,
                                   double x, double y, double z, boolean bound) {
        double neutral = cube(light);
        double first = 3 * light * light * (x * l + y * m + z * s);
        double second = 3 * light * (x * l * l + y * m * m + z * s * s);
        double third = x * cube(l) + y * cube(m) + z * cube(s);
        double endpoint = neutral + first + second + third;
        if (endpoint < 0 || endpoint > 1) return false;
        if (!bound) return true;
        // Retain some cancellation without allowing a tangent to open a gap.
        // At a root, positive terms contribute at most a quarter of the neutral
        // channel: even their cubic derivative cannot reverse the crossing.
        double negative = Math.min(0, first) + Math.min(0, second) + Math.min(0, third);
        double positive = Math.max(0, first) + Math.max(0, second) + Math.max(0, third);
        return neutral + negative + Math.min(positive, .25 * neutral) >= 0
                && neutral + positive + Math.max(negative, -.25 * (1 - neutral)) <= 1;
    }

    private static double cube(double n) { return n * n * n; }

    private static double linear(int channel) {
        double n = channel / 255.0;
        return n <= .04045 ? n / 12.92 : Math.pow((n + .055) / 1.055, 2.4);
    }

    private static int encoded(double n) {
        double srgb = n <= .0031308 ? n * 12.92 : 1.055 * Math.pow(n, 1 / 2.4) - .055;
        return (int) Math.max(0, Math.min(255, Math.round(srgb * 255)));
    }
}
