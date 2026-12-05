package tv.mooncast.receiver.card;

import android.graphics.Bitmap;
import org.junit.Test;
import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

public final class MusicOverlappingFadeTest {
    @Test public void theArtworkMixtureStaysStillUntilItsTrackHasDeparted() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        Bitmap first = allocate(Bitmap.class), second = allocate(Bitmap.class);
        f.animations(false);
        f.track("First", first);
        f.complete();
        f.animations(true);
        f.time(100);
        f.track("First", second);
        f.complete();
        f.time(400);
        f.frame();
        Object outgoing = MusicSceneRig.value(f.screen, "beforeArtwork");
        float fraction = (float) MusicSceneRig.value(f.screen, "artworkFraction");
        assertNotNull(outgoing);
        f.track("Second", second);
        assertSame(outgoing, MusicSceneRig.value(f.screen, "beforeArtwork"));
        assertEquals(fraction, (float) MusicSceneRig.value(f.screen, "artworkFraction"), 0);
        f.time(1200);
        f.frame();
        assertSame(outgoing, MusicSceneRig.value(f.screen, "beforeArtwork"));
        assertEquals(fraction, (float) MusicSceneRig.value(f.screen, "artworkFraction"), 0);
        assertTrue(f.transition.leaving());
        f.time(1500);
        f.frame();
        assertNull("the frozen mixture leaves with its track",
                MusicSceneRig.value(f.screen, "beforeArtwork"));
    }

    @Test public void artworkReplacedDuringAnArrivalStartsItsOwnCrossFade() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.animations(false);
        Bitmap album = allocate(Bitmap.class);
        f.track("First", album);
        f.complete();
        f.animations(true);
        f.time(100);
        // The same album does not start a turn with the content's arrival.
        f.track("Second", album);
        f.complete();
        f.time(1400);
        f.frame();
        Object arriving = f.transition.shown();
        float alpha = f.transition.alpha();
        f.track("Second", allocate(Bitmap.class));
        f.complete();
        assertSame(arriving, MusicSceneRig.value(f.screen, "beforeArtwork"));
        assertEquals("the track arrival continues instead of restarting", alpha,
                f.transition.alpha(), 0);
        assertEquals(0, (float) MusicSceneRig.value(f.screen, "artworkFraction"), 0);
        f.time(1950);
        f.frame();
        assertEquals(CardCurve.FAST_OUT_SLOW_IN.at(.5f),
                (float) MusicSceneRig.value(f.screen, "artworkFraction"), .0001f);
    }

    @Test public void artworkJoiningAnArrivalTurnKeepsItsExistingMixture() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.animations(false);
        f.track("First", allocate(Bitmap.class));
        f.complete();
        f.animations(true);
        f.time(100);
        f.track("Second", allocate(Bitmap.class));
        f.complete();
        f.time(1400);
        f.frame();
        Object outgoing = MusicSceneRig.value(f.screen, "beforeArtwork");
        Object began = MusicSceneRig.value(f.screen, "artworkBegan");
        float alpha = f.transition.alpha();
        float reveal = (float) MusicSceneRig.value(f.screen, "artworkFraction");
        f.track("Second", allocate(Bitmap.class));
        f.complete();
        assertSame("a joined lens does not invent a flat outgoing face", outgoing,
                MusicSceneRig.value(f.screen, "beforeArtwork"));
        assertEquals(began, MusicSceneRig.value(f.screen, "artworkBegan"));
        assertEquals(alpha, f.transition.alpha(), 0);
        assertEquals(reveal, (float) MusicSceneRig.value(f.screen, "artworkFraction"), 0);
    }
}
