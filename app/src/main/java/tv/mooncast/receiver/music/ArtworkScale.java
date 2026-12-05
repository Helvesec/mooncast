package tv.mooncast.receiver.music;

/**
 * How the cover of a track, an image file a sender gave, is read: at which reduction, and
 * whether at all. The file says its own size, and a sender may say anything.
 */
public final class ArtworkScale {
    /** A cover whose file claims more than this on a side is not decoded. */
    public static final int MAX_SIDE = 8_192;

    private ArtworkScale() {}

    /** True for the size of an image that can be a cover. */
    public static boolean accepts(int width, int height) {
        return width > 0 && height > 0 && width <= MAX_SIDE && height <= MAX_SIDE;
    }

    /**
     * By how much each side is divided while decoding, a power of two as the decoder wants:
     * the largest that still leaves the longer side at {@code shownSide} or more, so that the
     * picture is never stretched and never much larger than what is drawn.
     */
    public static int sampleSize(int width, int height, int shownSide) {
        int longer = Math.max(width, height);
        int sample = 1;
        while (shownSide > 0 && longer / (sample * 2) >= shownSide) sample *= 2;
        return sample;
    }
}
