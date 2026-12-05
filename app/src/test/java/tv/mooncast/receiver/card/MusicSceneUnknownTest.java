package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import android.graphics.Bitmap;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;

public final class MusicSceneUnknownTest {
    @Test public void anEmptySheetLeavesBeforeItsWaitingGlassThenQuestionAndLandscapeArrive() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.host.now = () -> f.nowMs * 1_000_000L;
        f.animations(false);
        f.track("Known", allocate(Bitmap.class));
        f.complete();
        Object first = f.transition.shown();
        f.animations(true);
        f.time(100);
        f.music.onTrackInfo(new TrackInfo("", "", ""), 100_000_000L);
        f.refresh();
        assertTrue(f.transition.moving());
        assertSame(first, f.transition.shown());
        assertEquals(0, f.landscape(), 0);
        f.time(124);
        f.music.onArtwork(null);
        f.host.clearArtwork();
        f.refresh();
        f.time(1200);
        f.frame();
        assertNotSame(first, f.transition.shown());
        assertEquals(0, f.transition.alpha(), 0);
        assertEquals(0, f.landscape(), 0);
        f.time(1750);
        f.frame();
        assertEquals("no landscape while the cover is undecided", 0, f.landscape(), 0);
        f.time(3100);
        f.refresh();
        assertEquals(0, f.landscape(), 0);
        f.time(3650);
        f.frame();
        assertTrue(f.landscape() > 0 && f.landscape() < 1);
        assertEquals(f.landscape(), f.credit(), 0);
    }
}
