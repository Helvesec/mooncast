package tv.mooncast.receiver.media;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import androidx.exifinterface.media.ExifInterface;
import java.io.ByteArrayInputStream;
import java.io.IOException;

/**
 * Turns the bytes of a photo into a picture ready for the screen: read at the scale the
 * screen needs, and stood upright.
 */
final class PhotoDecoder {
    private PhotoDecoder() {}

    /**
     * @return the picture, upright, or null when the bytes are not an image this device reads
     */
    static Bitmap decode(byte[] data, int screenWidth, int screenHeight) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        int rotation = rotation(data);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = PhotoFrame.sampleSize(bounds.outWidth, bounds.outHeight,
                rotation, screenWidth, screenHeight);
        Bitmap stored = BitmapFactory.decodeByteArray(data, 0, data.length, options);
        if (stored == null || rotation == 0) return stored;
        Matrix upright = new Matrix();
        upright.postRotate(rotation);
        Bitmap turned = Bitmap.createBitmap(stored, 0, 0, stored.getWidth(), stored.getHeight(),
                upright, true);
        if (turned != stored) stored.recycle();
        return turned;
    }

    /** How far the file says the image must be turned, in degrees; 0 when it says nothing. */
    private static int rotation(byte[] data) {
        try {
            int orientation = new ExifInterface(new ByteArrayInputStream(data))
                    .getAttributeInt(ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_NORMAL);
            return PhotoFrame.rotationOfOrientation(orientation);
        } catch (IOException | RuntimeException unreadable) {
            return 0;
        }
    }
}
