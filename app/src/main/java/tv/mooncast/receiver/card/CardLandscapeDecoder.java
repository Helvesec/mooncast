package tv.mooncast.receiver.card;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.io.IOException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import tv.mooncast.receiver.LogcatLog;

/** Decodes one asset at a time off the UI thread, cropped to the part the screen can show. */
final class CardLandscapeDecoder {
    private static final Executor WORKER = Executors.newSingleThreadExecutor(work -> {
        Thread thread = new Thread(work, "MoonCast scene");
        thread.setDaemon(true);
        return thread;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private CardLandscapeDecoder() {}

    static void load(AssetManager assets, CardLandscape photo, int width, int height,
            Consumer<Bitmap> completed) {
        // A detached view's post waits for a new attachment. Complete on the main handler
        // even after detachment or allocation failure, to release the decode reservation.
        CardLandscapeWork.load(WORKER, MAIN::post,
                () -> decode(assets, photo, width, height), completed,
                failure -> Log.w(LogcatLog.TAG,
                        "the landscape of the scene could not be decoded", failure));
    }

    private static Bitmap decode(AssetManager assets, CardLandscape photo, int width, int height)
            throws IOException {
        ImageDecoder.Source source = ImageDecoder.createSource(assets, photo.asset);
        return ImageDecoder.decodeBitmap(source, (decoder, info, unused) -> {
            int[] size = CardSceneGeometry.decodedSize(info.getSize().getWidth(),
                    info.getSize().getHeight(), width, height);
            decoder.setTargetSize(size[0], size[1]);
            int[] crop = CardSceneGeometry.cropIfNeeded(size[0], size[1], width, height);
            if (crop != null) decoder.setCrop(new Rect(crop[0], crop[1], crop[2], crop[3]));
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
    }
}
