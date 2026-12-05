package tv.mooncast.receiver.card;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import tv.mooncast.receiver.music.ArtworkBlurBitmap;

/** One latest cover per presentation, blurred off the UI thread on a single shared worker. */
public final class ArtworkBackground {
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread worker = new Thread(r, "music-artwork");
        worker.setDaemon(true);
        return worker;
    });
    private final ArtworkBackgroundWork<Bitmap> work;

    public ArtworkBackground() {
        Handler main = new Handler(Looper.getMainLooper());
        work = new ArtworkBackgroundWork<>(WORKER, task -> main.post(task),
                (source, top) -> ArtworkBlurBitmap.prepare(source, top));
    }

    /** Repeated refreshes of the same cover neither queue work nor recompute its blur. */
    public void request(Bitmap cover, Consumer<Bitmap> completed) {
        request(cover, .52f, completed);
    }

    public void request(Bitmap cover, float titleTop, Consumer<Bitmap> completed) {
        int version = cover == null || cover.isRecycled() ? 0 : cover.getGenerationId();
        work.request(cover, version, titleTop, completed);
    }

    /** An in-flight result can no longer reach a closed presentation. */
    public void close() { work.close(); }
}
