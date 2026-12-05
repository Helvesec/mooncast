package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

import android.graphics.Bitmap;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import org.junit.Test;

/** The review's image/none order, measured at every drawn 16 ms frame. */
public final class MusicCoverWithdrawalTest {
    @Test public void aWithdrawnLensFinishesItsTurnBeforeTheEmptyCaseArrives() throws Exception {
        for (int origin = 0; origin < 3; origin++) {
            for (long gap : new long[] {300, 600, 900, 1100, 1200, 1400})
                exercise(origin, gap, -1, false, false);
        }
    }

    @Test public void aNewJpegJoinsTheHeldTurnAndItsLatestPixelsRemain() throws Exception {
        for (long gap : new long[] {300, 600}) exercise(0, gap, 100, false, false);
    }

    @Test public void hiddenOrCoveredTurnsKeepTheirPendingWithdrawal() throws Exception {
        exercise(0, 600, -1, true, false);
        exercise(0, 600, -1, false, true);
    }

    @Test public void disablingAnimationsAppliesTheWithdrawalImmediately() throws Exception {
        MusicSceneRig rig = initial(0);
        Bitmap image = allocate(Bitmap.class);
        rig.time(5000); MusicCoverMixtureTest.cover(rig, image); rig.complete();
        rig.time(5500); rig.frame(); draw(rig);
        MusicCoverMixtureTest.cover(rig, null);
        assertSame(image, shown(rig));
        rig.animations(false);
        rig.frame();
        assertNull(shown(rig));
        MusicCoverMixtureTest.Drawn after = draw(rig).faces;
        assertTrue("the removed image and lens are gone", after.images.isEmpty());
        assertEquals("the replacement image remains undecided", 0, after.note, 0);
        assertEquals("the empty glass has its full tint", 68 / 255f, after.glass, .000001f);
    }

    @Test public void aDifferentTrackDoesNotWaitForThePreviousTurn() throws Exception {
        MusicSceneRig rig = initial(0);
        rig.time(5000); MusicCoverMixtureTest.cover(rig, allocate(Bitmap.class)); rig.complete();
        rig.time(5300); rig.frame(); draw(rig);
        MusicCoverMixtureTest.cover(rig, null);
        assertTrue((boolean) MusicSceneRig.value(rig.screen, "coverWithdrawal"));
        rig.track("Next", null);
        assertFalse((boolean) MusicSceneRig.value(rig.screen, "coverWithdrawal"));
        assertTrue("the old title leaves normally", rig.transition.leaving());
        rig.type.getMethod("stopFollowing").invoke(rig.screen);
        assertFalse((boolean) MusicSceneRig.value(rig.screen, "coverWithdrawal"));
    }

    private static void exercise(int origin, long gap, long replace, boolean hidden,
            boolean covered) throws Exception {
        MusicSceneRig rig = initial(origin);
        Bitmap image = allocate(Bitmap.class), replacement = allocate(Bitmap.class);
        long start = 5000, blur = start + 150, withdrawn = blur + gap;
        boolean sent = false, blurred = false, removed = false, replaced = false, masked = false;
        boolean returned = false;
        long hiddenAt = 0;
        Sample previous = null;
        for (long time = start - 32; time <= withdrawn + 4000; time += 16) {
            if (!sent && time >= start) {
                rig.time(start); MusicCoverMixtureTest.cover(rig, image); sent = true;
            }
            if (!blurred && time >= blur) {
                rig.time(blur); MusicCoverMixtureTest.complete(rig); blurred = true;
                withdrawn = (long) MusicSceneRig.value(MusicSceneRig.value(
                        rig.screen, "coverTurn"), "began") + gap;
            }
            if (!removed && time >= withdrawn) {
                rig.time(withdrawn); MusicCoverMixtureTest.cover(rig, null); removed = true;
                if (gap < 1100) assertSame("the current turn retains its image", image, shown(rig));
            }
            if (removed && !replaced && replace >= 0 && time >= withdrawn + replace) {
                rig.time(withdrawn + replace);
                MusicCoverMixtureTest.cover(rig, replacement);
                MusicCoverMixtureTest.complete(rig);
                replaced = true;
            }
            if ((hidden || covered) && removed && !masked) {
                rig.time(time);
                if (hidden) rig.visible(false);
                else rig.type.getMethod("coveredByOpaqueCard", boolean.class).invoke(rig.screen, true);
                masked = true;
                previous = null;
                hiddenAt = time;
            }
            rig.time(time);
            if (masked && !returned) {
                if (time < hiddenAt + 500) continue;
                if (hidden) rig.visible(true);
                else rig.type.getMethod("coveredByOpaqueCard", boolean.class).invoke(rig.screen, false);
                returned = true;
            }
            rig.frame();
            Sample current = draw(rig);
            if (previous != null) continuous(previous, current,
                    "origin " + origin + ", removal +" + gap + ", t=" + time);
            previous = current;
        }
        assertSame(replace >= 0 ? replacement : null, shown(rig));
        assertFalse("the deferred removal is consumed", (boolean) MusicSceneRig.value(
                rig.screen, "coverWithdrawal"));
    }

    private static MusicSceneRig initial(int origin) throws Exception {
        MusicSceneRig rig = MusicCoverMixtureTest.rig();
        rig.track("Same", origin == 0 ? allocate(Bitmap.class) : null);
        MusicCoverMixtureTest.complete(rig);
        for (long t = 0; t < 4800; t += 16) {
            rig.time(t);
            if (t >= 3000 && t < 3016 && origin == 2) rig.refresh();
            rig.frame();
            draw(rig);
        }
        return rig;
    }

    private record Sample(MusicCoverMixtureTest.Drawn faces, float shadow, float chrome,
            long began) { }

    private static Sample draw(MusicSceneRig rig) throws Exception {
        MusicCoverMixtureTest.list(rig, "shadowAlphas").clear();
        MusicCoverMixtureTest.Drawn faces = MusicCoverMixtureTest.draw(rig);
        float shadow = (float) MusicCoverMixtureTest.list(rig, "shadowAlphas").get(0);
        Object turn = MusicSceneRig.value(rig.screen, "coverTurn");
        float chrome = (float) turn.getClass().getMethod("chrome", long.class, boolean.class)
                .invoke(turn, rig.nowMs, true);
        return new Sample(faces, shadow, chrome, (long) MusicSceneRig.value(turn, "began"));
    }

    private static Object shown(MusicSceneRig rig) throws Exception {
        Object content = MusicSceneRig.value(rig.transition.shown(), "content");
        return content.getClass().getMethod("cover").invoke(content);
    }

    private static void continuous(Sample before, Sample after, String where) {
        assertEquals(where + ": note", before.faces.note, after.faces.note, .05f);
        assertEquals(where + ": glass", before.faces.glass, after.faces.glass, .05f);
        boolean chromeReturn = before.began == after.began && after.chrome >= before.chrome
                && Math.abs(before.shadow - before.chrome) < .0001f
                && Math.abs(after.shadow - after.chrome) < .0001f;
        assertEquals(where + ": shadow", before.shadow, after.shadow, chromeReturn ? .11f : .05f);
        Map<Object, Float> left = MusicCoverMixtureTest.all(before.faces);
        Map<Object, Float> right = MusicCoverMixtureTest.all(after.faces);
        Set<Object> images = Collections.newSetFromMap(new IdentityHashMap<>());
        images.addAll(left.keySet()); images.addAll(right.keySet());
        Object oldLens = MusicCoverMixtureTest.last(before.faces);
        Object newLens = MusicCoverMixtureTest.last(after.faces);
        boolean joined = oldLens != null && newLens != null && oldLens != newLens
                && !right.containsKey(oldLens) && !left.containsKey(newLens);
        for (Object image : images) {
            if (joined && (image == oldLens || image == newLens)) continue;
            assertEquals(where + ": image", left.getOrDefault(image, 0f),
                    right.getOrDefault(image, 0f), .05f);
        }
        if (joined) assertEquals(where + ": joined lens", left.get(oldLens), right.get(newLens), .05f);
        if (oldLens != null && oldLens == newLens) {
            float angle = before.faces.angles.get(before.faces.angles.size() - 1);
            if (angle > 30 && angle < 330) assertTrue(where + ": lens never drops flat",
                    after.faces.angles.get(after.faces.angles.size() - 1) != 0);
        }
    }
}
