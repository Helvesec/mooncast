package tv.mooncast.receiver.music;

/** The cover's broad colours, with a smooth tone curve and readable music words. */
public final class ArtworkBackdrop {
    public static final float ZOOM = 1.65f;
    private static final double[] LINEAR = new double[256];

    static {
        for (int i = 0; i < LINEAR.length; i++) LINEAR[i] = linear(i / 255.0);
    }

    private ArtworkBackdrop() { }

    /**
     * Runs once after the bounded blur, in place; the original cover is never changed.
     * Only a very bright backdrop needs a global exposure reduction. No individual
     * highlight is clipped to a flat luminance ceiling and no extra bitmap is allocated.
     */
    public static void finish(int[] pixels, int width, int height) {
        finish(pixels, width, height, .52f);
    }

    /** titleTop is the first word row in the presentation's current layout, relative to height. */
    public static void finish(int[] pixels, int width, int height, float titleTop) {
        if (width < 1 || height < 1 || width > ArtworkBlur.MAX_SIDE
                || height > ArtworkBlur.MAX_SIDE || pixels.length != width * height) {
            throw new IllegalArgumentException("Invalid bounded backdrop dimensions");
        }
        for (int i = 0; i < pixels.length; i++) pixels[i] = BackdropColour.of(pixels[i]);
        double exposure = 1;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                double alpha = BackdropShading.textAlpha(x, y, width, height, titleTop);
                if (alpha == 1) continue;
                int colour = pixels[y * width + x];
                if (shadedLuminance(colour, exposure, alpha)
                        <= BackdropShading.MAX_TEXT_LUMINANCE) continue;
                double low = 0, high = exposure;
                for (int step = 0; step < 16; step++) {
                    double middle = (low + high) / 2;
                    if (shadedLuminance(colour, middle, alpha)
                            <= BackdropShading.MAX_TEXT_LUMINANCE) low = middle;
                    else high = middle;
                }
                exposure = low;
            }
        }
        if (exposure < 1) {
            for (int i = 0; i < pixels.length; i++) pixels[i] = expose(pixels[i], exposure);
        }
    }

    private static int expose(int colour, double exposure) {
        return 0xff000000 | encoded(LINEAR[colour >>> 16 & 255] * exposure) << 16
                | encoded(LINEAR[colour >>> 8 & 255] * exposure) << 8
                | encoded(LINEAR[colour & 255] * exposure);
    }

    private static double shadedLuminance(int colour, double exposure, double alpha) {
        int exposed = expose(colour, exposure);
        // Black is composited on encoded sRGB channels, before luminance is measured.
        // Ceil includes the possible half-channel rounding of a real renderer.
        double red = Math.ceil((exposed >>> 16 & 255) * (1 - alpha)) / 255;
        double green = Math.ceil((exposed >>> 8 & 255) * (1 - alpha)) / 255;
        double blue = Math.ceil((exposed & 255) * (1 - alpha)) / 255;
        return .2126 * linear(red) + .7152 * linear(green) + .0722 * linear(blue);
    }

    private static int encoded(double value) {
        double srgb = value <= .0031308 ? value * 12.92
                : 1.055 * Math.pow(value, 1 / 2.4) - .055;
        return (int) Math.max(0, Math.min(255, Math.round(srgb * 255)));
    }

    private static double linear(double value) {
        return value <= .04045 ? value / 12.92 : Math.pow((value + .055) / 1.055, 2.4);
    }
}
