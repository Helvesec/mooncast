package tv.mooncast.receiver.card;

import android.graphics.Bitmap;
import java.lang.reflect.Method;
import org.junit.Test;
import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

/** Preparing the next scene does not subscribe an opaque artwork scene to rotations. */
public final class CardLandscapeRegistrationTest {
    @Test public void aCompletedPreparationIsCancelledWhenTheMusicStillHasArtwork() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.animations(false);
        f.track("Track", allocate(Bitmap.class));
        f.complete();
        f.landscapeDecoder(true);
        int[] ready = {0};
        assertFalse((boolean) f.scene.getClass().getMethod("prepareLandscape", Runnable.class)
                .invoke(f.scene, (Runnable) () -> {
                    ready[0]++;
                    try { f.refresh(); }
                    catch (Exception failure) { throw new AssertionError(failure); }
                }));
        f.time(300);
        f.landscapeComplete(allocate(Bitmap.class));
        assertEquals(1, ready[0]);
        assertEquals(0, f.landscape(), 0);
        assertNull(MusicSceneRig.value(f.scene, "landscapeReady"));
        int redraws = redraws(f);
        Object scenes = MusicSceneRig.value(f.scene, "landscapes");
        Method advance = scenes.getClass().getDeclaredMethod("advance");
        advance.setAccessible(true);
        for (long now = 400; now <= 60_400; now += 1000) {
            f.time(now);
            advance.invoke(scenes);
        }
        assertEquals("an opaque cover needs no rotating photo", 1, f.landscapeRequests());
        assertEquals("no redraws from an invisible landscape", redraws, redraws(f));
        assertFalse((boolean) MusicSceneRig.value(MusicSceneRig.value(scenes, "sequence"),
                "active"));
    }

    @Test public void cancellingPendingPreparationReleasesTheHiddenSceneSubscription()
            throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        field(f.scene, "landscapeAlpha", 0f);
        f.landscapeDecoder(true);
        f.scene.getClass().getMethod("prepareLandscape", Runnable.class)
                .invoke(f.scene, (Runnable) () -> fail("cancelled preparation"));
        f.scene.getClass().getMethod("cancelLandscapePreparation").invoke(f.scene);
        f.landscapeComplete(allocate(Bitmap.class));
        assertEquals(1, f.landscapeRequests());
        Object sequence = MusicSceneRig.value(f.scene, "photographs");
        assertNull(MusicSceneRig.value(sequence, "current"));
        assertFalse((boolean) MusicSceneRig.value(sequence, "active"));
    }

    private static int redraws(MusicSceneRig f) throws Exception {
        return f.runtime.loadClass("android.view.View").getField("invalidations").getInt(f.scene);
    }
}
