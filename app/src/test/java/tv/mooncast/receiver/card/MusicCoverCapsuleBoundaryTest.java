package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import org.junit.Test;

/** The native drawing adapter is not executed by the JVM bench; hold its binding explicitly. */
public final class MusicCoverCapsuleBoundaryTest {
    @Test public void aTurnOnlyProjectsAndDrawsAlreadyPreparedArrays() throws Exception {
        String draw = CardSource.body("MusicCoverCapsule", "boolean draw(");
        assertFalse(draw.contains("new "));
        assertFalse(draw.contains("snapshot("));
        assertFalse(draw.contains("prepare("));
        assertFalse(draw.contains(".get("));
        assertTrue(draw.contains("snapshot == null || degrees == 0"));
        assertTrue(draw.contains("mesh.project(degrees)"));
        assertTrue(draw.contains("vertices(canvas, mesh, null, snapshot.textured)"));
        assertTrue(draw.contains("vertices(canvas, mesh, mesh.glints, snapshot.glinting)"));
        String vertices = CardSource.body("MusicCoverCapsule", "private static void vertices(");
        assertTrue(vertices.contains("canvas.drawVertices("));
        assertFalse(vertices.contains("new "));
    }

    @Test public void pixelsMeshShadersAndTextureUploadArePreparedOffTheUiThread() throws Exception {
        String source = new String(Files.readAllBytes(Path.of(
                "src/main/java/tv/mooncast/receiver/card/MusicCoverCapsule.java")),
                StandardCharsets.UTF_8);
        assertTrue(source.contains("Executors.newSingleThreadExecutor"));
        assertTrue(source.contains("Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)"));
        assertTrue(source.contains("new Handler(Looper.getMainLooper())"));
        assertTrue(source.contains("new MusicCoverPreparation<>(WORKER, task -> main.post(task),"));
        assertTrue(source.contains("MusicCoverCapsule::snapshot, Snapshot::release, this::prepared"));
        String prepare = CardSource.body("MusicCoverCapsule", "void prepare(");
        assertFalse(prepare.contains("Bitmap.createBitmap"));
        assertFalse(prepare.contains("new MusicCoverMesh"));
        assertFalse(prepare.contains("releaseShown();"));
        String snapshot = CardSource.body("MusicCoverCapsule", "private static Snapshot snapshot(");
        assertTrue(snapshot.contains("MusicCoverPreparation.resolution("));
        assertTrue(snapshot.contains("clip.addRoundRect("));
        assertTrue(snapshot.contains("canvas.clipPath(clip)"));
        assertTrue(snapshot.contains("float crop = Math.max("));
        assertTrue(snapshot.contains("new Snapshot(bitmap, width, height)"));
        assertTrue(snapshot.contains("bitmap.prepareToDraw()"));
        assertFalse(source.contains("request.source().recycle()"));
        assertFalse(source.contains("cover.recycle()"));
        assertTrue(source.contains("if (!drawn) bitmap.recycle();"));
    }
}
