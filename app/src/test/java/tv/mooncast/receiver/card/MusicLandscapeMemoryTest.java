package tv.mooncast.receiver.card;

import android.graphics.Bitmap;
import java.lang.reflect.Method;
import java.util.function.ToLongFunction;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

/** The actual scene and music view retain a prepared photograph until it can be painted. */
public final class MusicLandscapeMemoryTest {
    private static final long PHOTO_BYTES = 8_294_400;

    @Test public void aTrimImmediatelyAfterDecodeKeepsTheZeroAlphaArrival() throws Exception {
        MusicSceneRig f = rig();
        f.landscapeDecoder(true);
        track(f, "First", null);
        f.time(160);
        Bitmap photo = allocate(Bitmap.class);
        f.landscapeComplete(photo);
        assertNotNull(f.transition.shown());
        assertEquals(0, f.landscape(), 0);
        assertEquals("the decoder reply belongs to the incoming music", 0, trim(f));
        assertSame(photo, current(f));
        f.time(176);
        f.frame();
        assertTrue(f.landscape() > 0);
        assertEquals("a photograph already being drawn remains protected", 0, trim(f));
        assertEquals(1, f.landscapeRequests());
    }

    @Test public void aTrimDuringDepartureKeepsThePreparedNextPhotograph() throws Exception {
        MusicSceneRig f = rig();
        f.animations(false);
        track(f, "First", allocate(Bitmap.class));
        f.complete();
        Object old = f.transition.shown();
        f.animations(true);
        f.landscapeDecoder(true);
        f.time(100);
        track(f, "Second", null);
        f.time(260);
        Bitmap photo = allocate(Bitmap.class);
        f.landscapeComplete(photo);
        assertTrue(f.transition.leaving());
        for (long now = 260; now <= 1360; now += 16) {
            f.time(now);
            f.frame();
            assertEquals("no photograph is visible while the previous track leaves", 0,
                    f.landscape(), 0);
            assertEquals("its successor is already reserved", 0, trim(f));
            assertSame(photo, current(f));
        }
        f.time(1376);
        f.frame();
        assertNotSame(old, f.transition.shown());
        assertTrue(f.landscape() > 0);
        assertEquals(1, f.landscapeRequests());
    }

    @Test public void aPreparedPhotoIsStillReleasableWhenTheMusicBecomesHidden() throws Exception {
        MusicSceneRig f = rig();
        f.landscapeDecoder(true);
        track(f, "First", null);
        f.landscapeComplete(allocate(Bitmap.class));
        assertEquals(0, f.landscape(), 0);
        f.visible(false);
        assertEquals(PHOTO_BYTES, trim(f));
        assertNull(current(f));
        f.time(2000);
        f.visible(true);
        assertEquals("returning after relief decodes again", 2, f.landscapeRequests());
    }

    @Test public void cancellingPreparationLetsGoOfThePhotoBeforeItsFirstFrame() throws Exception {
        MusicSceneRig f = rig();
        f.landscapeDecoder(true);
        track(f, "First", null);
        f.landscapeComplete(allocate(Bitmap.class));
        assertEquals(0, f.landscape(), 0);
        f.type.getMethod("stopFollowing").invoke(f.screen);
        assertEquals(PHOTO_BYTES, trim(f));
        assertNull(current(f));
    }

    @Test public void aCachedPhotoIsProtectedWhenAnotherTrackPreparesToUseIt() throws Exception {
        MusicSceneRig f = rig();
        f.animations(false);
        track(f, "First", null);
        Object photo = current(f);
        assertNotNull(photo);
        f.time(100);
        track(f, "Second", allocate(Bitmap.class));
        f.complete();
        assertEquals(0, f.landscape(), 0);
        f.animations(true);
        f.time(200);
        track(f, "Third", null);
        assertTrue(f.transition.leaving());
        assertEquals("a cached reply needs the same reservation as a fresh decode", 0, trim(f));
        assertSame(photo, current(f));
        assertEquals(1, f.landscapeRequests());
    }

    @Test public void aCoverWaitKeepsItsLandscapeAtTheZeroBetweenTwoCoverlessTracks()
            throws Exception {
        MusicSceneRig f = rig();
        f.animations(false);
        track(f, "First", null);
        Object photo = current(f);
        f.animations(true);
        f.time(100);
        f.music.onTrackInfo(new TrackInfo("Second", "Artist", "Album"), 100_000_000L);
        f.refresh();
        assertTrue(f.transition.leaving());
        f.time(123);
        f.music.onArtwork(null);
        f.refresh();
        f.time(423);
        f.host.clearArtwork();
        f.refresh();
        assertTrue("the sender's new sheet still awaits its cover", f.music.artworkWaiting());
        f.time(1200);
        f.frame();
        assertEquals(0, f.landscape(), 0);
        assertEquals(0, trim(f));
        assertSame(photo, current(f));
        f.time(1216);
        f.frame();
        assertTrue(f.landscape() > 0);
        assertEquals(1, f.landscapeRequests());
        f.time(3100);
        f.refresh();
        assertFalse(f.music.artworkWaiting());
        assertSame(photo, current(f));
        assertEquals(0, trim(f));
        f.visible(false);
        assertEquals("the request never protects a hidden window", PHOTO_BYTES, trim(f));
    }

    @Test public void aCoverWhoseBlurIsPendingKeepsTheLandscapeReservedOnTheHandOver()
            throws Exception {
        for (long arrival = 1050; arrival <= 1200; arrival += 50) {
            MusicSceneRig f = rig();
            f.animations(false);
            track(f, "First", null);
            Object photo = current(f);
            f.animations(true);
            f.time(100);
            f.music.onTrackInfo(new TrackInfo("Second", "Artist", "Album"), 100_000_000L);
            f.refresh();
            assertTrue(f.transition.leaving());
            boolean handedOver = false;
            for (long now = 112; now <= 1216; now += 16) {
                if (now - 16 < arrival && now >= arrival) {
                    f.time(arrival);
                    f.music.onArtwork(allocate(Bitmap.class));
                    f.refresh();
                }
                f.time(now);
                f.frame();
                if (f.landscape() == 0) {
                    handedOver = true;
                    assertEquals("a pending blur keeps the landscape in the next picture",
                            0, trim(f));
                    assertSame(photo, current(f));
                }
            }
            assertTrue("the hand-over frame was drawn", handedOver);
            f.complete();
            assertEquals(1, f.landscapeRequests());
            f.visible(false);
            assertEquals("hidden, the photograph still goes", PHOTO_BYTES, trim(f));
        }
    }

    private static MusicSceneRig rig() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.host.now = () -> f.nowMs * 1_000_000L;
        return f;
    }

    private static void track(MusicSceneRig f, String title, Bitmap cover) throws Exception {
        long established = (f.nowMs - 3_001) * 1_000_000L;
        f.music.onTrackInfo(new TrackInfo(title, "Artist", "Album"), established);
        f.host.now = () -> established;
        f.music.onArtwork(cover);
        f.host.now = () -> f.nowMs * 1_000_000L;
        f.host.clearArtwork();
        f.refresh();
    }

    private static long trim(MusicSceneRig f) throws Exception {
        Object sequence = MusicSceneRig.value(f.scene, "photographs");
        Method trim = sequence.getClass().getDeclaredMethod("forgetUnseen", ToLongFunction.class);
        trim.setAccessible(true);
        return (long) trim.invoke(sequence, (ToLongFunction<Object>) image -> PHOTO_BYTES);
    }

    private static Object current(MusicSceneRig f) throws Exception {
        return MusicSceneRig.value(MusicSceneRig.value(f.scene, "photographs"), "current");
    }
}
