package tv.mooncast.receiver.card;

import android.graphics.Bitmap;
import org.junit.Test;
import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

/** Landscape preparation after the cover's three-second undecided interval has elapsed. */
public final class MusicLandscapePreparationTest {
    @Test public void openingWaitsForThePhotoThenFadesItAndItsCreditTogether() throws Exception {
        MusicSceneRig f = rig();
        f.landscapeDecoder(true);
        established(f, "First", null);
        assertEquals(1, f.landscapeRequests());
        assertNull(f.transition.shown());
        assertEquals(0, f.landscape(), 0);
        assertEquals(0, f.credit(), 0);
        f.time(700);
        f.frame();
        assertNull(f.transition.shown());
        f.landscapeComplete(allocate(Bitmap.class));
        assertNotNull(f.transition.shown());
        assertEquals(0, f.landscape(), 0);
        f.time(1250);
        f.frame();
        assertEquals(CardCurve.FAST_OUT_SLOW_IN.at(.5f), f.landscape(), .0001f);
        assertEquals(f.landscape(), f.credit(), 0);
        java.lang.reflect.Method reveal = f.scene.getClass().getDeclaredMethod("landscapeReveal");
        reveal.setAccessible(true);
        assertEquals("the actual scene applies no second fade", 1f, (float) reveal.invoke(f.scene), 0);
    }

    @Test public void disabledAnimationsDropTheOldCoverWithoutWaitingForALandscape()
            throws Exception {
        MusicSceneRig f = rig();
        f.animations(false);
        established(f, "First", allocate(Bitmap.class));
        f.complete();
        f.landscapeDecoder(true);
        f.time(100);
        f.music.onArtwork(null);
        f.music.onTrackInfo(new tv.mooncast.receiver.airplay.TrackInfo("Second", "Artist", ""), establishedAt(f));
        f.refresh();
        f.time(400);
        f.host.clearArtwork();
        f.refresh();
        MusicScreenDrawing.Content content = (MusicScreenDrawing.Content)
                MusicSceneRig.value(f.transition.shown(), "content");
        assertEquals("Second", content.title());
        assertNull("the sender's 300 ms cover gap is the only wait", content.cover());
        assertFalse(f.transition.moving());
        assertEquals(1, f.transition.alpha(), 0);
        f.time(1100);
        f.landscapeComplete(allocate(Bitmap.class));
        assertFalse(f.transition.moving());
        assertEquals(1, f.transition.alpha(), 0);
    }

    @Test public void aSlowPhotoKeepsTheWholeCoverUntilTheNextTrackCanDepart() throws Exception {
        MusicSceneRig f = rig();
        f.animations(false);
        established(f, "First", allocate(Bitmap.class));
        f.complete();
        Object cover = f.transition.shown();
        f.landscapeDecoder(true);
        f.animations(true);
        f.time(100);
        established(f, "Second", null);
        assertEquals(1, f.landscapeRequests());
        f.time(1500);
        f.frame();
        assertSame(cover, f.transition.shown());
        assertFalse(f.transition.moving());
        f.landscapeComplete(allocate(Bitmap.class));
        assertTrue(f.transition.moving());
        assertSame(cover, f.transition.shown());
        f.time(2600);
        f.frame();
        assertNotSame(cover, f.transition.shown());
        assertEquals(0, f.landscape(), 0);
    }

    @Test public void sameTrackWithdrawalWaitsEvenBeyondTheCrossFadeDuration() throws Exception {
        MusicSceneRig f = rig();
        f.animations(false);
        established(f, "Track", allocate(Bitmap.class));
        f.complete();
        Object cover = f.transition.shown();
        f.landscapeDecoder(true);
        f.animations(true);
        established(f, "Track", null);
        f.time(1500);
        f.frame();
        assertSame(cover, f.transition.shown());
        assertEquals(0, f.landscape(), 0);
        f.landscapeComplete(allocate(Bitmap.class));
        assertNotSame(cover, f.transition.shown());
        assertEquals(0, f.landscape(), 0);
        f.time(2050);
        f.frame();
        assertEquals(CardCurve.FAST_OUT_SLOW_IN.at(.5f), f.landscape(), .0001f);
    }

    @Test public void aSlowFirstLandscapeKeepsThePreviousTrackWholeUntilItCanFade()
            throws Exception {
        MusicSceneRig f = rig();
        Bitmap old = allocate(Bitmap.class);
        f.animations(false);
        established(f, "First", old);
        f.complete();
        f.animations(true);
        f.landscapeDecoder(true);
        f.time(100);
        f.music.onArtwork(null); // The old cover is retained for the sender's 300 ms gap.
        f.time(115);
        f.music.onTrackInfo(new tv.mooncast.receiver.airplay.TrackInfo("Second", "Artist", ""), establishedAt(f));
        f.refresh();
        Object outgoing = f.transition.shown();
        f.time(400);
        f.host.clearArtwork();
        f.refresh();
        f.time(1215);
        f.frame();
        assertSame("a pending landscape must not promote the stale waiting snapshot",
                outgoing, f.transition.shown());
        assertEquals("preparation keeps the complete outgoing track", 1,
                f.transition.alpha(), 0);
        f.time(1700);
        f.landscapeComplete(allocate(Bitmap.class));
        assertSame(outgoing, f.transition.shown());
        assertTrue(f.transition.leaving());
        f.time(2800);
        f.frame();
        Object picture = f.transition.shown();
        java.lang.reflect.Method content = picture.getClass().getDeclaredMethod("content");
        content.setAccessible(true);
        MusicScreenDrawing.Content shown = (MusicScreenDrawing.Content) content.invoke(picture);
        assertNull(shown.cover());
        assertEquals("Second", shown.title());
        assertEquals("arrival starts only with the new complete picture", 0,
                f.transition.alpha(), 0);
        assertNull("the departed cover must not start another dissolve under new words",
                MusicSceneRig.value(f.screen, "beforeArtwork"));
        f.time(3350);
        f.frame();
        assertEquals(CardCurve.FAST_OUT_SLOW_IN.at(.5f), f.transition.alpha(), .0001f);
    }

    @Test public void aFullyDepartedTrackSleepsUntilItsLandscapePreparationReturns()
            throws Exception {
        MusicSceneRig f = rig();
        f.animations(false);
        established(f, "First", allocate(Bitmap.class));
        f.complete();
        f.animations(true);
        f.landscapeDecoder(true);
        f.time(100);
        established(f, "Second", allocate(Bitmap.class));
        f.complete();
        assertTrue(f.transition.leaving());
        f.time(400);
        established(f, "Second", null);
        java.lang.reflect.Field posted = f.runtime.loadClass("android.view.View")
                .getField("animationPosts");
        f.time(1200);
        posted.setInt(f.screen, 0);
        f.frame();
        assertEquals(0, f.transition.alpha(), 0);
        assertEquals("a held zero-alpha departure schedules no further frame", 0,
                posted.getInt(f.screen));
        f.time(1700);
        f.landscapeComplete(allocate(Bitmap.class));
        assertTrue("completion restarts the arrival frames", posted.getInt(f.screen) > 0);
        f.time(2250);
        f.frame();
        assertEquals(CardCurve.FAST_OUT_SLOW_IN.at(.5f), f.transition.alpha(), .0001f);
    }

    @Test public void aNewBlurCanReplaceAWaitingTargetWithoutShowingItsOldCover()
            throws Exception {
        MusicSceneRig f = rig();
        f.animations(false);
        established(f, "First", allocate(Bitmap.class));
        f.complete();
        f.animations(true);
        f.time(100);
        established(f, "Second", allocate(Bitmap.class));
        f.complete();
        Object outgoing = f.transition.shown();
        f.time(400);
        established(f, "Third", allocate(Bitmap.class));
        f.time(1500);
        f.frame();
        assertSame(outgoing, f.transition.shown());
        assertEquals(0, f.transition.alpha(), 0);
        f.complete();
        Object picture = f.transition.shown();
        java.lang.reflect.Method content = picture.getClass().getDeclaredMethod("content");
        content.setAccessible(true);
        assertEquals("Third", ((MusicScreenDrawing.Content) content.invoke(picture)).title());
        assertEquals(0, f.transition.alpha(), 0);
        assertNull(MusicSceneRig.value(f.screen, "beforeArtwork"));
    }

    @Test public void hidingDuringTheFirstDecodeDoesNotMakeItsDeadlineAReadyPhoto()
            throws Exception {
        MusicSceneRig f = rig();
        f.landscapeDecoder(true);
        established(f, "First", null);
        assertEquals(1, f.landscapeRequests());
        f.time(100);
        f.visible(false);
        f.time(500);
        f.visible(true);
        assertNull("resuming the landscape clock does not complete its pending decode",
                f.transition.shown());
        assertEquals(0, f.credit(), 0);
        f.landscapeComplete(allocate(Bitmap.class));
        assertNull("the obsolete reply only starts the replacement decode", f.transition.shown());
        assertEquals(2, f.landscapeRequests());
        f.time(1200);
        f.landscapeComplete(allocate(Bitmap.class));
        assertNotNull(f.transition.shown());
        assertEquals(0, f.landscape(), 0);
        f.time(1750);
        f.frame();
        assertEquals(CardCurve.FAST_OUT_SLOW_IN.at(.5f), f.landscape(), .0001f);
        assertEquals(f.landscape(), f.credit(), 0);
    }

    @Test public void aStoppedScreenCancelsItsLandscapePreparation() throws Exception {
        MusicSceneRig f = rig();
        f.landscapeDecoder(true);
        established(f, "First", null);
        assertNotNull(MusicSceneRig.value(f.scene, "landscapeReady"));
        f.type.getMethod("stopFollowing").invoke(f.screen);
        assertNull(MusicSceneRig.value(f.scene, "landscapeReady"));
    }

    @Test public void failedPhotoSettlesAndDisabledAnimationsDoNotMoveAfterCompletion()
            throws Exception {
        MusicSceneRig f = rig();
        f.landscapeDecoder(true);
        f.animations(false);
        established(f, "First", null);
        assertNotNull(f.transition.shown());
        f.time(700);
        f.landscapeComplete(null);
        assertNotNull(f.transition.shown());
        assertFalse(f.transition.moving());
        assertEquals(1, f.landscape(), 0);
        f.time(5000);
        f.frame();
        assertEquals(1, f.landscape(), 0);
        assertEquals(1, f.landscapeRequests());
    }

    @Test public void theCoverGraceUsesTheSameClockOriginAsTheTrack() throws Exception {
        for (long origin : new long[] {0, 120_000}) {
            MusicSceneRig f = rig();
            f.time(origin);
            f.landscapeDecoder(true);
            f.track("New", null);
            assertEquals("a fresh title keeps its empty cover glass", 0, f.landscapeRequests());
            f.time(origin + 2_999);
            f.refresh();
            assertEquals(0, f.landscapeRequests());
            f.time(origin + 3_000);
            f.refresh();
            assertEquals("the undecided interval ends on the model clock", 1,
                    f.landscapeRequests());
        }
    }

    private static MusicSceneRig rig() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.host.now = () -> f.nowMs * 1_000_000L;
        return f;
    }

    /** These landscape cases begin after the sender's cover grace, on the simulated clock. */
    private static long establishedAt(MusicSceneRig f) {
        return (f.nowMs - 3_001) * 1_000_000L;
    }

    private static void established(MusicSceneRig f, String title, Bitmap cover) throws Exception {
        f.music.onTrackInfo(new tv.mooncast.receiver.airplay.TrackInfo(title, "Artist", "Album"),
                establishedAt(f));
        // This helper starts after both the sheet and image/none grace have elapsed.
        f.host.now = () -> establishedAt(f);
        f.music.onArtwork(cover);
        f.host.now = () -> f.nowMs * 1_000_000L;
        f.host.clearArtwork();
        f.refresh();
    }

}
