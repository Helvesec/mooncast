package tv.mooncast.receiver.music;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

/** Turns the image file of a cover into a picture no larger than the screen draws it. */
public final class ArtworkDecoder {
    private ArtworkDecoder() {}

    /**
     * @param shownSide the side of the square the cover is drawn in, in pixels
     * @return the picture, or null when the bytes are not an image this device reads or
     *         claim a size no cover has
     */
    public static Bitmap decode(byte[] image, int shownSide) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(image, 0, image.length, bounds);
            if (!ArtworkScale.accepts(bounds.outWidth, bounds.outHeight)) return null;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = ArtworkScale.sampleSize(bounds.outWidth, bounds.outHeight,
                    shownSide);
            return BitmapFactory.decodeByteArray(image, 0, image.length, options);
        } catch (RuntimeException | OutOfMemoryError unreadable) {
            return null;
        }
    }
}
