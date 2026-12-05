package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import android.graphics.Bitmap;
import org.junit.Test;

/** The real screen and scene retain their clocks while the worker is deliberately stalled. */
public final class MusicSlowBlurTest {
    @Test public void openingShowsWordsAfterOneSecondEvenWhenBlurTakesEight() throws Exception {
        for (boolean animate : new boolean[] {true, false}) {
            MusicSceneRig rig = new MusicSceneRig();
            rig.animations(animate);
            Bitmap cover = allocate(Bitmap.class);
            rig.track("First", cover);
            assertNull(rig.transition.shown());
            rig.time(999);
            rig.refresh();
            assertNull(rig.transition.shown());
            rig.time(1000);
            rig.refresh();
            assertNotNull(rig.transition.shown());
            assertSame(cover, content(rig).cover());
            assertEquals(0, rig.landscape(), 0);
            rig.time(2100);
            rig.frame();
            assertEquals(1, rig.transition.alpha(), 0);
            rig.time(8000);
            rig.complete();
            assertEquals("late pixels do not hide the words", 1, rig.transition.alpha(), 0);
            assertEquals(animate, MusicSceneRig.value(rig.screen, "beforeBackdrop") != null);
            if (animate) {
                assertEquals(0, (float) MusicSceneRig.value(rig.screen, "backdropFraction"), 0);
                rig.time(8550);
                rig.frame();
                float fraction = (float) MusicSceneRig.value(rig.screen, "backdropFraction");
                assertTrue(fraction > 0 && fraction < 1);
                rig.time(9100);
                rig.frame();
                assertNull(MusicSceneRig.value(rig.screen, "beforeBackdrop"));
            }
        }
    }

    @Test public void aNewTrackUsesTheBestPreparedGroundAndKeepsItsOwnCover() throws Exception {
        MusicSceneRig rig = new MusicSceneRig();
        rig.track("Before", allocate(Bitmap.class));
        rig.complete();
        rig.time(1100);
        rig.frame();
        Object oldBlur = MusicSceneRig.value(rig.transition.shown(), "blur");
        Bitmap after = allocate(Bitmap.class);
        rig.time(1200);
        rig.track("After", after);
        rig.time(2200);
        rig.refresh();
        assertTrue(rig.transition.leaving());
        rig.time(3300);
        rig.frame();
        assertEquals("After", content(rig).title());
        assertSame(after, content(rig).cover());
        assertSame(oldBlur, MusicSceneRig.value(rig.transition.shown(), "blur"));
        rig.time(4400);
        rig.frame();
        rig.complete();
        assertEquals(1, rig.transition.alpha(), 0);
        assertNotNull(MusicSceneRig.value(rig.screen, "beforeBackdrop"));
    }

    @Test public void waitingHasItsOwnDeadlineAndStopsFollowingCancelsIt() throws Exception {
        String refresh = CardSource.body("MusicScreenView", "public void refresh(");
        assertTrue(refresh.contains("postDelayed(preparationTimeout, PREPARATION_LIMIT_MS);"));
        assertTrue(refresh.contains("removeCallbacks(preparationTimeout);"));
        assertTrue(CardSource.body("MusicScreenView", "public void stopFollowing(")
                .contains("removeCallbacks(preparationTimeout);"));
    }

    private static MusicScreenDrawing.Content content(MusicSceneRig rig) throws Exception {
        return (MusicScreenDrawing.Content) MusicSceneRig.value(rig.transition.shown(), "content");
    }
}
