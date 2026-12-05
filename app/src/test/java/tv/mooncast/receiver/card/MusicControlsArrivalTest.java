package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import android.view.KeyEvent;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import tv.mooncast.receiver.music.NowPlaying;

/** Recorded callbacks exercise the real screen's quiet timer, rather than driving only frames. */
public final class MusicControlsArrivalTest {
    @Test public void okActsWhileAtLeastHalfTheCommandsAreStillDrawn() {
        for (long elapsed : new long[] {0, 50, 200, 300, 500, 900, 2200}) {
            MusicControlsVisibility controls = new MusicControlsVisibility(0);
            float alpha = controls.alpha(10000 + elapsed, true);
            assertEquals(alpha < .5f, controls.remote(10000 + elapsed, true));
        }
    }

    @Test public void theRealScreenArmsItsDeadlineAndRestartsOnlyForRemoteInput() throws Exception {
        Rig rig = new Rig();
        assertEquals(10000L, rig.delay());
        rig.screen.time(4200);
        rig.screen.type.getMethod("remoteKey", int.class, int.class)
                .invoke(rig.screen.screen, KeyEvent.KEYCODE_DPAD_UP, 0);
        assertEquals(10000L, rig.delay());
        rig.screen.visible(false);
        assertFalse(rig.pending());
        rig.screen.time(4500);
        rig.screen.visible(true);
        assertEquals(9700L, rig.delay());
        rig.screen.time(14200);
        rig.quiet.run();
        assertEquals(1, rig.alpha(), 0);
        rig.screen.time(14216);
        rig.screen.frame();
        assertTrue("the first frame must start the fade, not arrive at a late tick", rig.alpha() > .99);
        rig.screen.refresh();
        assertTrue("track refresh does not wake commands", rig.alpha() < 1);
    }

    @Test public void aLongAbsenceIsANewArrivalAndNeitherStopNorDetachKeepsTheTimer()
            throws Exception {
        Rig rig = new Rig();
        rig.screen.time(13000);
        rig.screen.frame();
        assertEquals(0, rig.alpha(), 0);
        rig.screen.visible(false);
        rig.screen.time(24000);
        rig.screen.visible(true);
        assertEquals(0, rig.alpha(), 0);
        rig.draw();
        rig.screen.time(24800); rig.screen.frame();
        assertEquals(1, rig.alpha(), 0);
        assertEquals(10000L, rig.delay());
        rig.screen.time(33999);
        assertEquals(1, rig.alpha(), 0);
        rig.screen.type.getMethod("stopFollowing").invoke(rig.screen.screen);
        assertFalse(rig.pending());
        Rig detached = new Rig();
        detached.screen.invoke("onDetachedFromWindow");
        assertFalse(detached.pending());
    }

    @Test public void anOpaqueCardCountsAsAnAbsenceOnlyAfterTenSeconds() throws Exception {
        for (boolean animate : new boolean[] {true, false}) {
            for (long absence : new long[] {1000, 6000, 10000, 10001, 14000}) {
                Rig rig = new Rig();
                rig.screen.animations(animate);
                rig.screen.time(13000); rig.screen.frame();
                assertEquals(0, rig.alpha(), 0);
                rig.cover(true);
                assertFalse(rig.pending());
                rig.screen.time(13500);
                rig.cover(true); // Duplicate cover reports must not restart the absence clock.
                rig.screen.time(13000 + absence);
                rig.cover(false);
                if (absence <= 10000) {
                    assertEquals(0, rig.alpha(), 0);
                    assertFalse(rig.pending());
                } else {
                    assertEquals(animate ? 0 : 1, rig.alpha(), 0);
                    rig.draw();
                    rig.screen.time(13000 + absence + 800); rig.screen.frame();
                    assertEquals(1, rig.alpha(), 0);
                    assertEquals(10000, rig.delay());
                    rig.screen.refresh();
                    rig.screen.time(13000 + absence + 10000);
                    rig.quiet.run();
                    rig.screen.time(13000 + absence + 12200); rig.screen.frame();
                    assertEquals(0, rig.alpha(), 0);
                }
            }
        }
    }

    private static final class Rig {
        final MusicSceneRig screen = new MusicSceneRig();
        final Runnable quiet = () -> {
            try { screen.frame(); } catch (Exception failure) { throw new AssertionError(failure); }
        };
        Rig() throws Exception {
            field(screen.screen, "quiet", quiet);
            screen.type.getMethod("follow", NowPlaying.class, BooleanSupplier.class, String.class)
                    .invoke(screen.screen, screen.music, (BooleanSupplier) () -> false, "TV");
        }
        @SuppressWarnings("unchecked") Map<Runnable, Long> callbacks() throws Exception {
            return (Map<Runnable, Long>) screen.screen.getClass().getField("callbacks")
                    .get(screen.screen);
        }
        void cover(boolean covered) throws Exception {
            screen.type.getMethod("coveredByOpaqueCard", boolean.class)
                    .invoke(screen.screen, covered);
        }
        boolean pending() throws Exception { return callbacks().containsKey(quiet); }
        long delay() throws Exception {
            assertTrue("the quiet callback was posted", pending());
            return callbacks().get(quiet);
        }
        void draw() throws Exception {
            var method = screen.type.getDeclaredMethod("onDraw", android.graphics.Canvas.class);
            method.setAccessible(true);
            method.invoke(screen.screen, new Object[] {null});
        }
        float alpha() throws Exception {
            var method = screen.type.getDeclaredMethod("commandsAlpha");
            method.setAccessible(true);
            return (float) method.invoke(screen.screen);
        }
    }
}
