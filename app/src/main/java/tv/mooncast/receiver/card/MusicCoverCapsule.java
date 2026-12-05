package tv.mooncast.receiver.card;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;

/** The cover's lens, sampled from a bounded crop prepared entirely away from drawing. */
final class MusicCoverCapsule {
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            task.run();
        }, "music-cover-capsule");
        thread.setDaemon(true);
        return thread;
    });
    private final MusicCoverPreparation<Bitmap, Snapshot> preparation;
    private Snapshot shown;
    private Runnable changed;

    MusicCoverCapsule() {
        Handler main = new Handler(Looper.getMainLooper());
        preparation = new MusicCoverPreparation<>(WORKER, task -> main.post(task),
                MusicCoverCapsule::snapshot, Snapshot::release, this::prepared);
    }

    /** Called between frames, never from onDraw. A failed image keeps the flat fallback. */
    void prepare(Bitmap cover, int width, int height, float corner, Runnable ready) {
        if (cover == null || cover.isRecycled() || width <= 0 || height <= 0) {
            close();
            return;
        }
        changed = ready;
        // A newer cover joins this turn when its lens is ready. The view retires the
        // old lens explicitly when another turn begins, never for an in-flight join.
        preparation.request(cover, cover.getGenerationId(), width, height, corner);
    }

    private void prepared(Snapshot result) {
        releaseShown();
        shown = result;
        if (changed != null) changed.run();
    }

    /** No snapshot, shader, path or array is created by a turned frame. */
    boolean draw(Canvas canvas, Box box, float degrees, float alpha) {
        Snapshot snapshot = shown;
        if (snapshot == null || degrees == 0) return false;
        MusicCoverMesh mesh = snapshot.mesh;
        mesh.project(degrees);
        snapshot.drawn = true;
        int opacity = Math.round(255 * Math.max(0, Math.min(1, alpha)));
        snapshot.textured.setAlpha(opacity);
        snapshot.glinting.setAlpha(opacity);
        canvas.save();
        canvas.translate(box.left(), box.top());
        canvas.scale(box.width() / snapshot.width, box.height() / snapshot.height);
        if (mesh.indexCount > 0) {
            vertices(canvas, mesh, null, snapshot.textured);
            if (mesh.glintPeak > 1) vertices(canvas, mesh, mesh.glints, snapshot.glinting);
        }
        canvas.restore();
        return true;
    }

    void close() {
        preparation.close();
        changed = null;
        releaseShown();
    }

    private void releaseShown() {
        if (shown != null) shown.release();
        shown = null;
    }

    private static Snapshot snapshot(MusicCoverPreparation.Request<Bitmap> request) {
        float scale = MusicCoverPreparation.resolution(request.width(), request.height());
        int width = Math.max(1, Math.round(request.width() * scale));
        int height = Math.max(1, Math.round(request.height() * scale));
        Bitmap bitmap = null;
        try {
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            Path clip = new Path();
            float corner = request.corner() * scale;
            clip.addRoundRect(new RectF(0, 0, width, height), corner, corner, Path.Direction.CW);
            canvas.clipPath(clip);
            Bitmap cover = request.source();
            float crop = Math.max(width / (float) cover.getWidth(),
                    height / (float) cover.getHeight());
            float w = cover.getWidth() * crop, h = cover.getHeight() * crop;
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            canvas.drawBitmap(cover, null,
                    new RectF((width - w) / 2, (height - h) / 2,
                            (width + w) / 2, (height + h) / 2), paint);
            Snapshot result = new Snapshot(bitmap, width, height);
            bitmap.prepareToDraw();
            return result;
        } catch (RuntimeException | OutOfMemoryError failure) {
            if (bitmap != null) bitmap.recycle();
            return null;
        }
    }

    private static void vertices(Canvas canvas, MusicCoverMesh mesh, int[] colors, Paint paint) {
        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, 2 * mesh.vertexCount,
                mesh.positions, 0, mesh.textures, 0, colors, 0,
                mesh.indices, 0, mesh.indexCount, paint);
    }

    private static final class Snapshot {
        final Bitmap bitmap;
        final int width;
        final int height;
        final MusicCoverMesh mesh;
        final Paint textured = new Paint(Paint.FILTER_BITMAP_FLAG);
        final Paint glinting = new Paint(Paint.FILTER_BITMAP_FLAG);
        boolean drawn;

        Snapshot(Bitmap bitmap, int width, int height) {
            this.bitmap = bitmap;
            this.width = width;
            this.height = height;
            mesh = new MusicCoverMesh(width, height);
            Shader shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            Shader white = new LinearGradient(0, 0, 1, 0, Color.WHITE, Color.WHITE,
                    Shader.TileMode.CLAMP);
            textured.setShader(shader);
            glinting.setShader(new ComposeShader(shader, white, BlendMode.SRC_IN));
            glinting.setBlendMode(BlendMode.PLUS);
        }

        void release() {
            textured.setShader(null);
            glinting.setShader(null);
            // Display lists may still own a drawn image. Android drops that pixel reference
            // once the list retires; never recycle it while the render thread may use it.
            if (!drawn) bitmap.recycle();
        }
    }
}
