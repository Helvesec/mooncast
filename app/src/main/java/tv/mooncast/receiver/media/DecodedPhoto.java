package tv.mooncast.receiver.media;

import android.graphics.Bitmap;

/**
 * A photo read into a picture ready for the screen, and the size of that picture. The size
 * is stated beside the picture, which only a device can make or measure: what the presenter
 * does with a photo is then tested with a size and no picture.
 */
final class DecodedPhoto {
    /** What the screen draws; a test has none. */
    final Bitmap picture;
    final int width;
    final int height;

    DecodedPhoto(Bitmap picture, int width, int height) {
        this.picture = picture;
        this.width = width;
        this.height = height;
    }

    /** {@code picture} with its size, or null for the null of bytes that are not an image. */
    static DecodedPhoto of(Bitmap picture) {
        return picture == null ? null
                : new DecodedPhoto(picture, picture.getWidth(), picture.getHeight());
    }
}
