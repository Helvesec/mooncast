package tv.mooncast.receiver.music;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;

/** Prepares the shared cover backdrop on a worker, never at the size of the television. */
public final class ArtworkBlurBitmap {
    private static final ArtworkBlurCache<Bitmap, Bitmap> CACHE = new ArtworkBlurCache<>();

    private ArtworkBlurBitmap() {}

    /**
     * Call on a worker. The same unchanged cover reuses its prepared music backdrop.
     * A discarded cache entry is not recycled: a fading view may still draw it.
     * No source cover is owned or recycled here, and unreadable images return null.
     */
    public static Bitmap prepare(Bitmap source) {
        return prepare(source, .52f);
    }

    public static Bitmap prepare(Bitmap source, float titleTop) {
        try {
            if (source == null || source.isRecycled()) return null;
            return CACHE.prepare(source, source.getGenerationId(), Float.floatToIntBits(titleTop),
                    () -> make(source, titleTop));
        } catch (RuntimeException | OutOfMemoryError unreadable) {
            return null;
        }
    }

    /** Memory pressure drops reusable backdrops, without recycling anything a view may draw. */
    public static long forget() {
        return CACHE.forget(Bitmap::getAllocationByteCount);
    }

    private static Bitmap make(Bitmap source, float titleTop) {
        Bitmap copy = null;
        try {
            int[] size = ArtworkBlur.dimensions(source.getWidth(), source.getHeight());
            copy = Bitmap.createBitmap(size[0], size[1], Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(copy);
            canvas.drawColor(0xff000000);
            Paint filtered = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            canvas.drawBitmap(source, null, new Rect(0, 0, size[0], size[1]), filtered);
            int[] pixels = new int[size[0] * size[1]];
            copy.getPixels(pixels, 0, size[0], 0, 0, size[0], size[1]);
            ArtworkBlur.blur(pixels, size[0], size[1]);
            ArtworkBackdrop.finish(pixels, size[0], size[1], titleTop);
            copy.setPixels(pixels, 0, size[0], 0, 0, size[0], size[1]);
            return copy;
        } catch (RuntimeException | OutOfMemoryError unreadable) {
            if (copy != null) copy.recycle();
            return null;
        }
    }
}
