package tv.mooncast.receiver.music;

/** Soft black pools under the music words; coordinates are fractions of the screen. */
public final class BackdropShading {
    public static final float LEFT_X = .15f, LEFT_Y = .82f;
    public static final float LEFT_RX = .42f, LEFT_RY = .30f;
    public static final int LEFT_COLOUR = 0x75000000;
    public static final float MIDDLE_X = .64f, MIDDLE_Y = .72f;
    public static final float MIDDLE_RX = .60f, MIDDLE_RY = .30f;
    public static final int MIDDLE_COLOUR = 0x4d000000;
    public static final float TITLE_X = .12f, TITLE_Y = .56f;
    public static final float TITLE_RX = .30f, TITLE_RY = .20f;
    public static final int TITLE_COLOUR = 0x61000000;
    // Leaves a margin for the slightly translucent secondary text and integer compositing.
    static final double MAX_TEXT_LUMINANCE = .16;

    private BackdropShading() { }

    /** The black alpha after the gradients have been composited in sRGB. */
    public static double alphaAt(double x, double y) {
        double left = pool(x, y, LEFT_X, LEFT_Y, LEFT_RX, LEFT_RY, LEFT_COLOUR);
        double middle = pool(x, y, MIDDLE_X, MIDDLE_Y, MIDDLE_RX, MIDDLE_RY, MIDDLE_COLOUR);
        double title = pool(x, y, TITLE_X, TITLE_Y, TITLE_RX, TITLE_RY, TITLE_COLOUR);
        return 1 - (1 - left) * (1 - middle) * (1 - title);
    }

    /** Weakest shading over the part of a source sample's footprint beneath words. */
    static double textAlpha(int x, int y, int width, int height) {
        return textAlpha(x, y, width, height, .52f);
    }

    static double textAlpha(int x, int y, int width, int height, float titleTop) {
        double scale = Math.max(16 * ArtworkBackdrop.ZOOM / width,
                9 * ArtworkBackdrop.ZOOM / height);
        double offsetX = (16 * ArtworkBackdrop.ZOOM - width * scale) / 2;
        double offsetY = (9 - height * scale) / 2;
        // Bilinear filtering lets a pixel contribute up to one source pixel from its centre.
        double left = (offsetX + (x - .5) * scale) / 16;
        double right = (offsetX + (x + 1.5) * scale) / 16;
        double top = (offsetY + (y - .5) * scale) / 9;
        double bottom = (offsetY + (y + 1.5) * scale) / 9;
        double title = region(left, top, right, bottom, .12, Math.min(.52, titleTop), .88, .66);
        double panel = region(left, top, right, bottom, .17, .67, .83, .89);
        double state = region(left, top, right, bottom, .17, .89, .83, .97);
        return Math.min(title, Math.min(panel, state));
    }

    private static double region(double left, double top, double right, double bottom,
            double regionLeft, double regionTop, double regionRight, double regionBottom) {
        left = Math.max(left, regionLeft);
        top = Math.max(top, regionTop);
        right = Math.min(right, regionRight);
        bottom = Math.min(bottom, regionBottom);
        if (left > right || top > bottom) return 1;
        double first = weakest(left, top, right, bottom,
                LEFT_X, LEFT_Y, LEFT_RX, LEFT_RY, LEFT_COLOUR);
        double second = weakest(left, top, right, bottom,
                MIDDLE_X, MIDDLE_Y, MIDDLE_RX, MIDDLE_RY, MIDDLE_COLOUR);
        double title = weakest(left, top, right, bottom,
                TITLE_X, TITLE_Y, TITLE_RX, TITLE_RY, TITLE_COLOUR);
        return 1 - (1 - first) * (1 - second) * (1 - title);
    }

    private static double weakest(double left, double top, double right, double bottom,
            double x, double y, double rx, double ry, int colour) {
        // The farthest corner minimizes this radial alpha. Taking each pool's minimum
        // separately is conservative even when their farthest corners differ.
        double farX = Math.abs(left - x) > Math.abs(right - x) ? left : right;
        double farY = Math.abs(top - y) > Math.abs(bottom - y) ? top : bottom;
        return pool(farX, farY, x, y, rx, ry, colour);
    }

    private static double pool(double atX, double atY, double x, double y,
            double rx, double ry, int colour) {
        double dx = (atX - x) / rx, dy = (atY - y) / ry;
        return (colour >>> 24) / 255.0 * Math.max(0, 1 - Math.sqrt(dx * dx + dy * dy));
    }
}
