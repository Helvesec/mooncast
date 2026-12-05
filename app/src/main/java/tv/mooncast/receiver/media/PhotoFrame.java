package tv.mooncast.receiver.media;

import tv.mooncast.receiver.playback.LetterboxLayout;

/**
 * How a photo is put on the screen: the largest area with the photo's proportions that fits,
 * the photo filling it whole. A photo smaller than the screen is enlarged, as a television
 * shows it; none is ever stretched or cropped.
 */
public final class PhotoFrame {
    /** Size on screen, in pixels of the screen. */
    public final int width;
    public final int height;

    private PhotoFrame(int width, int height) {
        this.width = width;
        this.height = height;
    }

    /**
     * @param imageWidth width of the image as stored in its file
     * @param rotationDegrees how far the image must be turned to stand upright, as its file
     *        says: a phone held upright stores its photos lying down. A quarter turn, 90 or
     *        270, swaps the two sides.
     */
    public static PhotoFrame fit(int imageWidth, int imageHeight, int rotationDegrees,
            int screenWidth, int screenHeight) {
        boolean turned = quarterTurns(rotationDegrees) % 2 == 1;
        LetterboxLayout fit = LetterboxLayout.fit(turned ? imageHeight : imageWidth,
                turned ? imageWidth : imageHeight, screenWidth, screenHeight);
        return new PhotoFrame(fit.width, fit.height);
    }

    /**
     * By how much the decoder may shrink the image while it reads it: the largest power of
     * two that leaves both sides at least as large as the frame they are shown in. A photo
     * of 48 megapixels would otherwise take 190 MB of memory to fill a screen of two.
     */
    public static int sampleSize(int imageWidth, int imageHeight, int rotationDegrees,
            int screenWidth, int screenHeight) {
        PhotoFrame frame = fit(imageWidth, imageHeight, rotationDegrees, screenWidth,
                screenHeight);
        boolean turned = quarterTurns(rotationDegrees) % 2 == 1;
        int across = turned ? frame.height : frame.width;
        int down = turned ? frame.width : frame.height;
        int sample = 1;
        while (across > 0 && down > 0 && imageWidth / (sample * 2) >= across
                && imageHeight / (sample * 2) >= down) {
            sample *= 2;
        }
        return sample;
    }

    /**
     * The turn, in degrees, that stands an image upright, from the orientation its file
     * states in the numbering of Exif: 3 is upside down, 6 lies on its left side, 8 on its
     * right. The mirrored orientations (2, 4, 5, 7) are those of no camera and count as
     * upright, like a value that is absent or unknown.
     */
    public static int rotationOfOrientation(int exifOrientation) {
        switch (exifOrientation) {
            case 3: return 180;
            case 6: return 90;
            case 8: return 270;
            default: return 0;
        }
    }

    /** Whole quarter turns in {@code degrees}, from 0 to 3; any other angle counts as none. */
    public static int quarterTurns(int degrees) {
        int turned = ((degrees % 360) + 360) % 360;
        return turned % 90 == 0 ? turned / 90 : 0;
    }
}
