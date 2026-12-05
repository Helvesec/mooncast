package tv.mooncast.receiver.card;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/** A bounded, cached halo raster. The actual wordmark and clock remain sharp vectors/text. */
final class CardMarkShadow {
    private final Paint image = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF destination = new RectF();
    private final int opacity;
    private Bitmap bitmap;
    private float oldWidth, oldHeight, margin, scale;

    CardMarkShadow(int opacity) { this.opacity = opacity; }

    void draw(Canvas canvas, float left, float top, float width, float height, int alpha) {
        if (alpha == 0 || width <= 0 || height <= 0) return;
        if (width != oldWidth || height != oldHeight) prepare(width, height);
        if (bitmap == null) return;
        destination.set(left - margin, top - margin,
                left - margin + bitmap.getWidth() / scale,
                top - margin + bitmap.getHeight() / scale);
        image.setAlpha(alpha);
        canvas.drawBitmap(bitmap, null, destination, image);
    }

    private void prepare(float width, float height) {
        clear();
        oldWidth = width;
        oldHeight = height;
        CardArtworkHeader.Raster raster = CardArtworkHeader.raster(width, height, opacity);
        margin = raster.margin();
        scale = raster.scale();
        try {
            bitmap = Bitmap.createBitmap(CardArtworkHeader.shadow(raster), raster.width(),
                    raster.height(), Bitmap.Config.ARGB_8888);
        } catch (OutOfMemoryError unavailable) {
            clear();
            oldWidth = width;
            oldHeight = height;
        }
    }

    void clear() {
        if (bitmap != null) bitmap.recycle();
        bitmap = null;
        oldWidth = oldHeight = 0;
    }
}
