package tv.mooncast.receiver.music;

/** A strong, screen-independent cover blur, prepared once and enlarged only while drawing. */
public final class ArtworkBlur {
    public static final int MAX_SIDE = 320;
    public static final int RADIUS = 24;
    public static final int PASSES = 3;
    public static final int MAX_PIXELS = MAX_SIDE * MAX_SIDE;
    /** Pixel storage: two cached images, one being prepared, and its two pixel arrays. */
    public static final int MAX_WORKING_BYTES = 5 * MAX_PIXELS * Integer.BYTES;

    private ArtworkBlur() {}

    /** The cover's shape, reduced to at most 320 pixels on either side, never enlarged. */
    public static int[] dimensions(int width, int height) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Empty artwork");
        int longer = Math.max(width, height);
        if (longer <= MAX_SIDE) return new int[] {width, height};
        return new int[] {Math.max(1, (int) ((long) width * MAX_SIDE / longer)),
                Math.max(1, (int) ((long) height * MAX_SIDE / longer))};
    }

    /**
     * Blurs an opaque, reduced cover in place. Three box passes approximate a Gaussian;
     * a single scratch array is reused in both directions and for all three passes.
     */
    public static void blur(int[] pixels, int width, int height) {
        if (width <= 0 || height <= 0 || width > MAX_SIDE || height > MAX_SIDE
                || (long) width * height != pixels.length) {
            throw new IllegalArgumentException("Artwork blur exceeds its bounded copy");
        }
        int[] scratch = new int[pixels.length];
        for (int pass = 0; pass < PASSES; pass++) {
            sweep(pixels, scratch, width, height, true);
            sweep(scratch, pixels, width, height, false);
        }
    }

    private static void sweep(int[] from, int[] to, int width, int height, boolean across) {
        int lineLength = across ? width : height;
        int lineCount = across ? height : width;
        int step = across ? 1 : width;
        int span = RADIUS * 2 + 1;
        for (int line = 0; line < lineCount; line++) {
            int base = across ? line * width : line;
            int red = 0, green = 0, blue = 0;
            for (int offset = -RADIUS; offset <= RADIUS; offset++) {
                int pixel = from[base + bound(offset, lineLength) * step];
                red += pixel >>> 16 & 255;
                green += pixel >>> 8 & 255;
                blue += pixel & 255;
            }
            for (int at = 0; at < lineLength; at++) {
                to[base + at * step] = 0xff000000
                        | (red + span / 2) / span << 16
                        | (green + span / 2) / span << 8
                        | (blue + span / 2) / span;
                int arriving = from[base + bound(at + RADIUS + 1, lineLength) * step];
                int leaving = from[base + bound(at - RADIUS, lineLength) * step];
                red += (arriving >>> 16 & 255) - (leaving >>> 16 & 255);
                green += (arriving >>> 8 & 255) - (leaving >>> 8 & 255);
                blue += (arriving & 255) - (leaving & 255);
            }
        }
    }

    private static int bound(int coordinate, int length) {
        return Math.max(0, Math.min(length - 1, coordinate));
    }
}
