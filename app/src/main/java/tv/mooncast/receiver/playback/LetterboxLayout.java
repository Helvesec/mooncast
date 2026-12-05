package tv.mooncast.receiver.playback;

/**
 * Size of the largest area with the picture's proportions that fits a container. The picture
 * is shown in that area, centred, and the rest of the container stays black: a picture is
 * never stretched.
 */
public final class LetterboxLayout {
    public final int width;
    public final int height;

    private LetterboxLayout(int width, int height) {
        this.width = width;
        this.height = height;
    }

    public static LetterboxLayout fit(int pictureWidth, int pictureHeight, int containerWidth,
            int containerHeight) {
        if (pictureWidth <= 0 || pictureHeight <= 0 || containerWidth <= 0
                || containerHeight <= 0) {
            return new LetterboxLayout(Math.max(0, containerWidth), Math.max(0, containerHeight));
        }
        // Compare the two ratios by cross-multiplying: no rounding decides which side is full.
        long pictureAcross = (long) pictureWidth * containerHeight;
        long containerAcross = (long) containerWidth * pictureHeight;
        if (pictureAcross >= containerAcross) {
            int height = (int) Math.max(1, (long) containerWidth * pictureHeight / pictureWidth);
            return new LetterboxLayout(containerWidth, height);
        }
        int width = (int) Math.max(1, (long) containerHeight * pictureWidth / pictureHeight);
        return new LetterboxLayout(width, containerHeight);
    }
}
