package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

import android.graphics.Bitmap;
import java.util.List;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;
import org.junit.Test;

/** The flat outgoing case keeps its shadow until that face has faded under the lens. */
public final class MusicCoverShadowTest {
    @Test public void shadowFollowsGlassNoteAndCoverAtEveryFrame() throws Exception {
        for (int kind = 0; kind < 4; kind++) {
            MusicSceneRig rig = MusicCoverMixtureTest.rig();
            Bitmap old = kind == 2 ? allocate(Bitmap.class) : null;
            rig.track("Current", old);
            MusicCoverMixtureTest.complete(rig);
            rig.time(2200); rig.frame();
            if (kind == 1 || kind == 3) {
                rig.time(3000); rig.refresh();
                rig.time(kind == 1 ? 4100 : 3300); rig.frame();
            }
            long start = kind == 0 ? 2500 : kind == 3 ? 3300 : 4500;
            rig.time(start);
            MusicCoverMixtureTest.cover(rig, allocate(Bitmap.class));
            MusicCoverMixtureTest.complete(rig);
            float previous = 1;
            for (long elapsed = 0; elapsed <= 1504; elapsed += 16) {
                rig.time(start + elapsed); rig.frame();
                List<Object> shadows = MusicCoverMixtureTest.list(rig, "shadowAlphas");
                shadows.clear();
                MusicCoverMixtureTest.Drawn drawn = MusicCoverMixtureTest.draw(rig);
                float shadow = (float) shadows.get(0);
                float face = elapsed >= 1100 ? 0
                        : 1 - CardCurve.FAST_OUT_SLOW_IN.at(elapsed / 1100f);
                float chrome = CardCurve.FAST_OUT_SLOW_IN.at((elapsed - 1100) / 400f);
                assertEquals("case " + kind + " at " + elapsed,
                        Math.max(face, chrome), shadow, .0001f);
                assertTrue("shadow cannot drop ahead of its face", shadow + .0001f >= drawn.note);
                float returnStep = chrome - CardCurve.FAST_OUT_SLOW_IN.at(
                        (elapsed - 16 - 1100) / 400f);
                assertTrue("shadow has no jump in either direction",
                        Math.abs(previous - shadow) <= Math.max(.05f, returnStep + .0001f));
                previous = shadow;
            }
        }
    }

    @Test public void aNewTurnDuringTheShadowReturnStartsAtItsLastDrawnOpacity()
            throws Exception {
        for (int kind = 0; kind < 3; kind++) {
            for (long gap = 1100; gap <= 1500; gap += 16) {
                for (long blurDelay : new long[] {0, 150}) {
                    MusicSceneRig rig = MusicCoverMixtureTest.rig();
                    rig.track("Current", kind == 1 ? null : allocate(Bitmap.class));
                    MusicCoverMixtureTest.complete(rig);
                    rig.time(2200); rig.frame();
                    shadow(rig);
                    long first = kind == 2 ? 4100 : 3000;
                    rig.time(3000);
                    if (kind == 2) rig.track("Next", allocate(Bitmap.class));
                    else MusicCoverMixtureTest.cover(rig, allocate(Bitmap.class));
                    MusicCoverMixtureTest.complete(rig);
                    long next = first + gap;
                    boolean arrived = false, ready = false, began = kind != 2;
                    float previous = shadow(rig);
                    for (long now = 3016; now <= next + blurDelay + 1520; now += 16) {
                        if (!began && now >= first) {
                            rig.time(first); rig.frame(); began = true;
                        }
                        if (!arrived && now >= next) {
                            rig.time(next);
                            MusicCoverMixtureTest.cover(rig, allocate(Bitmap.class));
                            arrived = true;
                        }
                        if (arrived && !ready && now >= next + blurDelay) {
                            rig.time(next + blurDelay);
                            MusicCoverMixtureTest.complete(rig);
                            ready = true;
                        }
                        rig.time(now); rig.frame();
                        float current = shadow(rig);
                        // The normal 400 ms chrome return has a larger slope than the face fade.
                        float bound = ready && now < next + blurDelay + 1100 ? .05f : .11f;
                        assertTrue("kind=" + kind + " gap=" + gap + " blur=" + blurDelay
                                + " t=" + now + " shadow " + previous + " -> " + current,
                                Math.abs(current - previous) <= bound);
                        previous = current;
                    }
                }
            }
        }
    }

    private static float shadow(MusicSceneRig rig) throws Exception {
        List<Object> shadows = MusicCoverMixtureTest.list(rig, "shadowAlphas");
        shadows.clear();
        MusicCoverMixtureTest.draw(rig);
        return (float) shadows.get(0);
    }

    @Test public void aBrightBackdropRevealsASmoothShadowInsteadOfConcentricBands() {
        for (int background : new int[] {0xffffffff, 0xff808080, 0xff7c9560}) {
            try (AwtMusicPen pen = shadow(background, 0)) {
                int start = background & 255;
                int previous = start, largestStep = 0, run = 0, longestRun = 0;
                Set<Integer> levels = new HashSet<>();
                for (int x = 42; x < 120; x++) {
                    int value = pen.pixel(x, 170) & 255;
                    assertTrue("the shadow darkens toward the cover", value <= previous + 1);
                    largestStep = Math.max(largestStep, previous - value);
                    run = value == previous ? run + 1 : 0;
                    longestRun = Math.max(longestRun, run);
                    levels.add(value);
                    previous = value;
                }
                assertTrue("the shadow remains visible", start - previous >= start * .18);
                assertTrue("no visible contours: " + largestStep, largestStep <= 3);
                assertTrue("the softness has many levels", levels.size() >= 20);
                assertTrue("no opaque plateau in the falloff: " + longestRun, longestRun <= 5);
            }
        }
    }

    @Test public void theNinePatchesMeetWithoutSeamsEvenBetweenDevicePixels() {
        for (int background : new int[] {0xffffffff, 0xff808080, 0xff7c9560}) {
            for (float fraction : new float[] {0, .25f, .5f, .75f}) {
                try (AwtMusicPen pen = shadow(background, fraction)) {
                    int[] pixels = pen.snapshot().pixels();
                    int largestStep = 0;
                    for (int y = 12; y < 355; y++) {
                        for (int x = 32; x < 390; x++) {
                            largestStep = Math.max(largestStep,
                                    difference(pixels[y * 420 + x], pixels[y * 420 + x + 1]));
                            largestStep = Math.max(largestStep,
                                    difference(pixels[y * 420 + x], pixels[(y + 1) * 420 + x]));
                        }
                    }
                    assertTrue("no patch seam on " + Integer.toHexString(background)
                            + " at " + fraction + ": " + largestStep, largestStep <= 3);
                }
            }
        }
    }

    @Test public void androidUsesTheSameBitmapFreeGradientsAndUnblendedPatchEdges()
            throws Exception {
        String source = source("AndroidMusicPen.java");
        assertTrue(source.contains("shadow.paint(this, box, corner, blur, drop, color)"));
        assertTrue(source.contains("shaders.get(false, box.left(), 0, box.right(), 0, left, right)"));
        assertTrue(source.contains("paint.setAntiAlias(false)"));
        assertTrue(source.contains("finally { paint.setAntiAlias(antialias); }"));
        String drawing = source("MusicCoverShadow.java");
        assertTrue(drawing.contains("pen.gradientAcross("));
        assertTrue(drawing.contains("pen.radial("));
        assertTrue(!drawing.contains("pen.stroke(") && !drawing.contains("Bitmap"));
    }

    private static AwtMusicPen shadow(int background, float fraction) {
        AwtMusicPen pen = new AwtMusicPen(420, 360);
        pen.fill(new Box(0, 0, 420, 360), background, 0);
        pen.shadow(new Box(120 + fraction, 80 + fraction, 300 + fraction, 260 + fraction),
                20, 80, 18, 0x99000000);
        return pen;
    }

    private static int difference(int first, int second) {
        int largest = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            largest = Math.max(largest, Math.abs((first >> shift & 255) - (second >> shift & 255)));
        }
        return largest;
    }

    private static String source(String file) throws Exception {
        return new String(Files.readAllBytes(Paths.get(
                "src/main/java/tv/mooncast/receiver/card/" + file)), StandardCharsets.UTF_8);
    }
}
