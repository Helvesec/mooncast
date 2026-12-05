package tv.mooncast.receiver.card;

/** Broad local halos, independent of the letter contours; no screen-wide header veil. */
final class CardArtworkHeader {
    static final int MAX_WIDTH = 768;
    static final int MAX_HEIGHT = 256;
    static final int LOGO_OPACITY = 196;
    static final int CLOCK_OPACITY = 125;

    record Raster(int width, int height, int padding, float scale, float markWidth,
            float markHeight, float softness, int opacity) {
        float margin() { return padding / scale; }
    }

    private CardArtworkHeader() {}

    /** Include the entire diffuse falloff before limiting storage, including at 4K. */
    static Raster raster(float width, float height, int opacity) {
        if (!(width > 0 && height > 0 && Float.isFinite(width) && Float.isFinite(height))) {
            throw new IllegalArgumentException("Mark size");
        }
        float softness = height * 1.5f;
        float scale = Math.min(1, Math.min((MAX_WIDTH - 4) / (width + 6 * softness),
                (MAX_HEIGHT - 4) / (height + 6 * softness)));
        int padding = (int) Math.ceil(3 * softness * scale) + 1;
        return new Raster((int) Math.ceil(width * scale) + 2 * padding,
                (int) Math.ceil(height * scale) + 2 * padding, padding, scale,
                width * scale, height * scale, softness * scale, opacity);
    }

    /** A Gaussian around the middle of the line merges all letters into one diffuse halo. */
    static int[] shadow(Raster raster) {
        int[] pixels = new int[raster.width * raster.height];
        for (int y = 0; y < raster.height; y++) for (int x = 0; x < raster.width; x++) {
            float inset = Math.min(raster.markHeight / 2, raster.markWidth / 2);
            float dx = outside(x + .5f - raster.padding - inset,
                    raster.markWidth - 2 * inset);
            float dy = y + .5f - raster.padding - raster.markHeight / 2;
            double distance = (dx * dx + dy * dy) / (raster.softness * raster.softness);
            // Subtract the tail so the bounded bitmap joins the untouched cover at alpha zero.
            double falloff = Math.max(0, (Math.exp(-distance / 2) - Math.exp(-4.5))
                    / (1 - Math.exp(-4.5)));
            pixels[y * raster.width + x] = (int) Math.round(raster.opacity * falloff) << 24;
        }
        return pixels;
    }

    private static float outside(float at, float length) {
        return Math.max(0, Math.max(-at, at - length));
    }

    /** The landscape already shades its header, including during a music transition. */
    static int alpha(float landscapeAlpha) {
        return Math.round(255 * (1 - Math.max(0, Math.min(1, landscapeAlpha))));
    }
}
