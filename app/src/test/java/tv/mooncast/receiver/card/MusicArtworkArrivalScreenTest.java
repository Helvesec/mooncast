package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import java.lang.reflect.Method;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;

/** The real screen and landscape scene see the same undecided cover as the card. */
public final class MusicArtworkArrivalScreenTest {
    @Test public void wordsArriveWithoutAPlaceholderOrLandscapeWhileTheCoverIsUndecided()
            throws Exception {
        for (boolean animate : new boolean[] {true, false}) {
            for (long delay : new long[] {20, 560, 1100, 2500}) {
                MusicSceneRig rig = rig(animate);
                rig.track("Current", null);
                assertEquals("Current", content(rig).title());
                assertTrue(content(rig).artworkWaiting());
                rig.time(delay - 1);
                rig.refresh();
                assertEquals(0, rig.landscapeRequests());
                assertEquals(0, rig.landscape(), 0);
                draw(rig);
                assertFalse(values(rig, "signs").contains("question"));
                assertFalse(values(rig, "signs").contains("music"));
                assertTrue(values(rig, "texts").contains("Current"));

                rig.time(delay);
                Bitmap cover = allocate(Bitmap.class);
                rig.music.onArtwork(cover);
                rig.refresh();
                assertSame("the JPEG does not wait for its blur", cover, content(rig).cover());
                assertFalse(content(rig).artworkWaiting());
                assertEquals(0, rig.landscapeRequests());
                rig.time(delay + 550);
                rig.frame();
                float fraction = (float) MusicSceneRig.value(rig.screen, "artworkFraction");
                assertTrue(animate ? fraction > 0 && fraction < 1 : fraction == 1);
            }
        }
    }

    @Test public void aMissingCoverBecomesTheExistingSymbolOnlyAfterThreeSeconds()
            throws Exception {
        for (boolean animate : new boolean[] {true, false}) {
            MusicSceneRig rig = rig(animate);
            rig.track("No cover", null);
            rig.time(2999);
            rig.refresh();
            assertTrue(content(rig).artworkWaiting());
            assertEquals(0, rig.landscapeRequests());
            rig.time(3000);
            rig.refresh();
            assertFalse(content(rig).artworkWaiting());
            assertTrue(rig.landscapeRequests() > 0);
            rig.time(4100);
            rig.frame();
            draw(rig);
            assertTrue(values(rig, "signs").contains("music"));
        }
    }

    @Test public void aPausedTrackKeepsTheLastGroundUntilItsNewBlurCallsBack()
            throws Exception {
        MusicSceneRig rig = rig(false);
        rig.track("Before", allocate(Bitmap.class));
        rig.complete();
        Object before = MusicSceneRig.value(rig.transition.shown(), "blur");
        field(rig.screen, "playing", (BooleanSupplier) () -> false);
        rig.time(1200);
        rig.track("After", null);
        assertEquals("After", content(rig).title());
        assertSame(before, MusicSceneRig.value(rig.transition.shown(), "blur"));
        assertEquals(0, rig.landscapeRequests());
        rig.time(3700);
        Bitmap cover = allocate(Bitmap.class);
        rig.music.onArtwork(cover);
        rig.refresh();
        assertSame(cover, content(rig).cover());
        assertSame(before, MusicSceneRig.value(rig.transition.shown(), "blur"));
        rig.animations(true);
        rig.time(5000);
        rig.complete();
        assertNotSame(before, MusicSceneRig.value(rig.transition.shown(), "blur"));
        assertNotNull(MusicSceneRig.value(rig.screen, "beforeBackdrop"));
        rig.time(6100);
        rig.frame();
        assertNull(MusicSceneRig.value(rig.screen, "beforeBackdrop"));
    }

    @Test public void anAlreadyVisibleLandscapeStaysUnderTheNextTracksEmptyGlass()
            throws Exception {
        MusicSceneRig rig = rig(false);
        rig.track("No cover", null);
        rig.time(3000);
        rig.refresh();
        assertEquals(1, rig.landscape(), 0);
        rig.time(4000);
        rig.track("Next", null);
        assertTrue(content(rig).artworkWaiting());
        assertEquals(1, rig.landscape(), 0);
        assertEquals(1, rig.credit(), 0);
    }

    @Test public void anEmptyIntervalCancelsTheOldBlurAndCanRequestTheSameImageAgain()
            throws Exception {
        MusicSceneRig rig = rig(false);
        Bitmap sameImage = allocate(Bitmap.class);
        rig.track("Before", sameImage);
        rig.complete();
        Object oldBlur = MusicSceneRig.value(rig.transition.shown(), "blur");
        assertEquals(1, MusicSceneRig.value(rig.artwork, "requests"));
        rig.time(1200);
        rig.track("After", null);
        assertTrue(content(rig).artworkWaiting());
        assertNull(MusicSceneRig.value(rig.artwork, "requested"));
        rig.complete(); // An already queued completion belongs to the canceled request.
        assertSame(oldBlur, MusicSceneRig.value(rig.transition.shown(), "blur"));
        rig.time(1760);
        rig.music.onArtwork(sameImage);
        rig.refresh();
        assertSame(sameImage, content(rig).cover());
        assertEquals(2, MusicSceneRig.value(rig.artwork, "requests"));
        assertSame(oldBlur, MusicSceneRig.value(rig.transition.shown(), "blur"));
        rig.complete();
        assertNotSame(oldBlur, MusicSceneRig.value(rig.transition.shown(), "blur"));
    }

    private static MusicSceneRig rig(boolean animate) throws Exception {
        MusicSceneRig rig = new MusicSceneRig();
        rig.host.now = () -> rig.nowMs * 1_000_000L;
        rig.animations(animate);
        return rig;
    }

    private static MusicScreenDrawing.Content content(MusicSceneRig rig) throws Exception {
        return (MusicScreenDrawing.Content) MusicSceneRig.value(rig.transition.shown(), "content");
    }

    private static java.util.List<?> values(MusicSceneRig rig, String name) throws Exception {
        return (java.util.List<?>) rig.runtime.loadClass(
                "tv.mooncast.receiver.card.AndroidMusicPen").getField(name).get(null);
    }

    private static void draw(MusicSceneRig rig) throws Exception {
        values(rig, "signs").clear();
        values(rig, "texts").clear();
        Method draw = rig.type.getDeclaredMethod("onDraw", Canvas.class);
        draw.setAccessible(true);
        draw.invoke(rig.screen, new Object[] {null});
    }
}
