package tv.mooncast.receiver.card;

import android.content.Intent;

/**
 * The sums of the scene of MoonCast ({@link CardScene}), without Android: where the
 * landscape is drawn so that it covers the screen, how large it is worth decoding, where
 * the corner and the clock stand, and what turns the clock.
 */
public final class CardSceneGeometry {
    private CardSceneGeometry() {}

    /**
     * Where an image {@code imageWidth} by {@code imageHeight} is drawn to cover a screen
     * {@code width} by {@code height}, as left, top, right and bottom: as small as it can
     * be while it fills the screen, its middle in the middle, what overflows cut off on
     * both sides alike (object-fit: cover, the design).
     */
    public static float[] cover(int imageWidth, int imageHeight, int width, int height) {
        float[] result = new float[4];
        cover(imageWidth, imageHeight, width, height, result);
        return result;
    }

    /** Draw-time form; the scene keeps these coordinates between frames. */
    static void cover(int imageWidth, int imageHeight, int width, int height, float[] result) {
        float scale = coverScale(imageWidth, imageHeight, width, height);
        float drawnWidth = imageWidth * scale;
        float drawnHeight = imageHeight * scale;
        float left = (width - drawnWidth) / 2;
        float top = (height - drawnHeight) / 2;
        result[0] = left;
        result[1] = top;
        result[2] = left + drawnWidth;
        result[3] = top + drawnHeight;
    }

    /**
     * The size to decode that image to, width and height, for that screen: the size it is
     * drawn at, and never larger than the file itself. What is drawn larger is stretched
     * from it by the drawing.
     */
    public static int[] decodedSize(int imageWidth, int imageHeight, int width, int height) {
        float scale = Math.min(1, coverScale(imageWidth, imageHeight, width, height));
        return new int[] {Math.max(1, Math.round(imageWidth * scale)),
                Math.max(1, Math.round(imageHeight * scale))};
    }

    /** The centred visible part of that decode: neither dimension exceeds the screen. */
    public static int[] decodedCrop(int decodedWidth, int decodedHeight, int width, int height) {
        float scale = coverScale(decodedWidth, decodedHeight, width, height);
        int visibleWidth = Math.min(decodedWidth, Math.min(width, Math.round(width / scale)));
        int visibleHeight = Math.min(decodedHeight, Math.min(height, Math.round(height / scale)));
        int left = (decodedWidth - visibleWidth) / 2;
        int top = (decodedHeight - visibleHeight) / 2;
        return new int[] {left, top, left + visibleWidth, top + visibleHeight};
    }

    /** A full-frame crop would make ImageDecoder allocate an unnecessary scratch image. */
    static int[] cropIfNeeded(int decodedWidth, int decodedHeight, int width, int height) {
        int[] crop = decodedCrop(decodedWidth, decodedHeight, width, height);
        return crop[0] == 0 && crop[1] == 0 && crop[2] == decodedWidth
                && crop[3] == decodedHeight ? null : crop;
    }

    private static float coverScale(int imageWidth, int imageHeight, int width, int height) {
        return Math.max((float) width / imageWidth, (float) height / imageHeight);
    }

    /**
     * What Android sends when the time it shows changes: a new minute, which it tells while
     * it is awake, a time set by hand or by the network, a new zone. The format of 12 or 24
     * hours is a setting, watched apart.
     */
    public static final String[] CLOCK_TURNS = {Intent.ACTION_TIME_TICK,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED};

    /**
     * Where a text {@code textWidth} wide starts on a screen {@code width} wide when its
     * right edge stands {@code fromRight} of that width from the right edge of the screen:
     * the clock, "right:4.5%".
     */
    public static float leftOfRightAligned(float width, float fromRight, float textWidth) {
        return width * (1 - fromRight) - textWidth;
    }

    /**
     * The top of something {@code height} high in a row {@code rowHeight} high starting at
     * {@code rowTop}, set in its middle, as a row of CSS with align-items: center.
     */
    public static float centredTop(float rowTop, float rowHeight, float height) {
        return rowTop + (rowHeight - height) / 2;
    }
}
