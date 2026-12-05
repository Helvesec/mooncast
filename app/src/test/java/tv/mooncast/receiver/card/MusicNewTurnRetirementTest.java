package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

import android.graphics.Bitmap;
import org.junit.Test;

/** A new track retires the preceding lens while that turn's frame is still returning. */
public final class MusicNewTurnRetirementTest {
    @Test public void aNewTracksFirstFrameRetiresTheLensBeforeItsOwnPreparation() throws Exception {
        MusicSceneRig rig = new MusicSceneRig();
        rig.host.now = () -> rig.nowMs * 1_000_000L;
        Bitmap first = allocate(Bitmap.class), turning = allocate(Bitmap.class);
        Bitmap next = allocate(Bitmap.class);
        rig.track("First", first);
        rig.complete();
        rig.time(1600);
        rig.frame();
        rig.music.onArtwork(turning);
        rig.host.clearArtwork();
        rig.refresh();
        rig.complete();

        rig.time(1800);
        rig.track("Next", next);
        rig.complete();
        rig.time(2899);
        rig.frame();
        Class<?> pen = rig.runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen");
        int before = pen.getField("clearedCovers").getInt(null);
        assertSame(turning, contentCover(rig));

        // The preceding turn began at 1600. It remains moving until 3100, although its
        // revolution finished at 2700. Only the new-turn boundary can retire its lens.
        rig.time(2900);
        rig.frame();
        assertSame(next, contentCover(rig));
        assertEquals("retire the old pixels before preparing the new lens", before + 1,
                pen.getField("clearedCovers").getInt(null));
        rig.time(2916);
        rig.frame();
        assertEquals("subsequent frames retain the pending new lens", before + 1,
                pen.getField("clearedCovers").getInt(null));
    }

    private static Object contentCover(MusicSceneRig rig) throws Exception {
        Object content = MusicSceneRig.value(rig.transition.shown(), "content");
        return content.getClass().getMethod("cover").invoke(content);
    }
}
