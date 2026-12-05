package tv.mooncast.receiver.card;

import android.graphics.Bitmap;
import java.util.function.Consumer;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

/** Keeps only the decoder pending; the shared photograph sequence and scene stay real. */
public final class MusicLandscapeBoundary {
    public static Consumer<Bitmap> pending;
    public static int requests;
    public static int scheduled;

    public static Object create(boolean slow) {
        pending = null;
        requests = 0;
        scheduled = 0;
        return new CardLandscapeScenes<Bitmap>((photo, width, height, complete) -> {
            requests++;
            if (slow) pending = complete;
            else {
                try { complete.accept(allocate(Bitmap.class)); }
                catch (Exception failure) { throw new AssertionError(failure); }
            }
        }, image -> { }, android.os.SystemClock::uptimeMillis,
                new CardLandscapeScenes.Scheduler() {
            @Override public void cancel(Runnable turn) { }
            @Override public void after(Runnable turn, long delay) { scheduled++; }
        });
    }

    public static void complete(Bitmap image) {
        Consumer<Bitmap> reply = pending;
        pending = null;
        reply.accept(image);
    }
}
