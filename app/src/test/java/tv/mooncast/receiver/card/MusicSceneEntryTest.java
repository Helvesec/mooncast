package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import android.graphics.Bitmap;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;

/** Installing the music scene precedes asynchronous service binding and the first layout. */
public final class MusicSceneEntryTest {
    @Test public void theInstalledMusicSceneCannotRevealItsDefaultLandscapeBeforeBinding()
            throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        field(f.screen, "music", null);
        f.refresh();
        assertEquals(0, f.landscape(), 0);
        assertEquals(0, f.credit(), 0);
        assertNotNull(MusicSceneRig.value(f.scene, "artworkBackground"));
        assertEquals(0, f.landscapeRequests());
    }

    @Test public void aKnownCoverBeforeLayoutWaitsForItsOwnGroundWithoutShowingALandscape()
            throws Exception {
        for (boolean animate : new boolean[] {true, false}) {
            MusicSceneRig f = new MusicSceneRig();
            f.animations(animate);
            Class<?> view = f.runtime.loadClass("android.view.View");
            view.getField("width").setInt(null, 0);
            view.getField("height").setInt(null, 0);
            Bitmap cover = allocate(Bitmap.class);
            f.track("Track", cover);
            assertNull(f.transition.shown());
            assertEquals(0, f.landscape(), 0);
            assertEquals(0, f.credit(), 0);
            assertEquals(0, f.landscapeRequests());

            view.getField("width").setInt(null, 1920);
            view.getField("height").setInt(null, 1080);
            f.refresh();
            assertNull(f.transition.shown());
            assertSame(cover, MusicSceneRig.value(f.screen, "requestedCover"));
            f.time(150);
            f.complete();
            assertNotNull(f.transition.shown());
            assertEquals(animate ? 0 : 1, f.transition.alpha(), 0);
            f.time(1250);
            f.frame();
            assertEquals(1, f.transition.alpha(), 0);
            assertEquals(0, f.landscape(), 0);
            assertEquals(0, f.landscapeRequests());
        }
    }

    @Test public void aGenuinelyAbsentCoverStillBringsItsPreparedLandscapeIn()
            throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.host.now = () -> f.nowMs * 1_000_000L;
        f.music.onTrackInfo(new TrackInfo("Track", "Artist", ""), 0);
        f.time(3001);
        f.refresh();
        assertEquals(0, f.landscape(), 0);
        f.time(4101);
        f.frame();
        assertEquals(1, f.landscape(), 0);
        assertEquals(1, f.credit(), 0);
    }
}
