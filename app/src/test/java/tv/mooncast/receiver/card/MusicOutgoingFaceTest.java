package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import java.lang.reflect.Method;
import java.util.List;
import org.junit.Test;

/** The glass, note and old artwork remain continuous when the lens first appears. */
public final class MusicOutgoingFaceTest {
    @Test public void eachOutgoingFaceFadesUnderTheNewLensWithoutAFrameCut() throws Exception {
        for (int kind = 0; kind < 3; kind++) {
            MusicSceneRig rig = new MusicSceneRig();
            rig.host.now = () -> rig.nowMs * 1_000_000L;
            Bitmap old = kind == 2 ? allocate(Bitmap.class) : null;
            rig.track("Current", old);
            if (old != null) rig.complete();
            rig.time(2200); rig.frame();
            if (kind == 1) {
                rig.time(3000); rig.refresh();
                rig.time(4100); rig.frame();
            }
            long began = kind == 0 ? 2500 : 4500;
            rig.time(began);
            rig.music.onArtwork(allocate(Bitmap.class));
            rig.host.clearArtwork(); rig.refresh();
            if (kind == 2) rig.complete();
            float previous = 1;
            for (long elapsed = 0; elapsed <= 1120; elapsed += 16) {
                if (kind != 2 && elapsed == 160) {
                    rig.time(began + 150); rig.complete();
                }
                rig.time(began + elapsed); rig.frame();
                float alpha = outgoing(rig, old);
                assertTrue("face " + kind + " must not disappear in one frame: "
                        + previous + " -> " + alpha, previous - alpha <= .05f);
                assertTrue(alpha <= previous + .00001f);
                previous = alpha;
            }
            assertEquals(0, previous, 0);
        }
    }

    private static float outgoing(MusicSceneRig rig, Bitmap old) throws Exception {
        Class<?> pen = rig.runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen");
        List<?> images = (List<?>) pen.getField("images").get(null);
        List<?> alphas = (List<?>) pen.getField("imageAlphas").get(null);
        List<?> glass = (List<?>) pen.getField("glassAlphas").get(null);
        images.clear(); alphas.clear(); glass.clear();
        Method draw = rig.type.getDeclaredMethod("onDraw", Canvas.class);
        draw.setAccessible(true); draw.invoke(rig.screen, new Object[] {null});
        if (old == null) return glass.isEmpty() ? 0 : (float) glass.get(0);
        int index = images.indexOf(old);
        return index < 0 ? 0 : (float) alphas.get(index);
    }
}
