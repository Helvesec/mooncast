package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import java.lang.reflect.Method;
import java.util.List;
import org.junit.Test;

/** The real screen starts a turn when its shown cover changes, not while it is preparing. */
public final class MusicCoverTurnScreenTest {
    @Test public void aNewTrackTurnsOnlyWhenItsPreparedCoverStartsToAppear() throws Exception {
        MusicSceneRig rig = rig();
        Bitmap first = allocate(Bitmap.class), next = allocate(Bitmap.class);
        rig.track("First", first);
        assertNull(rig.transition.shown());
        rig.complete();
        assertEquals(0, angle(rig), 0);
        rig.time(275);
        rig.frame();
        assertEquals("opening on a known cover does not turn", 0, angle(rig), 0);
        assertEquals("its shadow follows the content's ordinary arrival",
                rig.transition.alpha(), shadow(rig), 0);
        rig.time(1500);
        rig.frame();
        assertEquals(0, angle(rig), 0);

        rig.time(2000);
        rig.track("Next", next);
        rig.complete();
        rig.time(3099);
        rig.frame();
        assertSame(first, content(rig).cover());
        assertEquals("preparing or departing is not a new cover arrival", 0, angle(rig), 0);
        rig.time(3100);
        rig.frame();
        assertSame(next, content(rig).cover());
        assertEquals(0, rig.transition.alpha(), 0);
        assertEquals(0, angle(rig), 0);
        rig.time(3375);
        rig.frame();
        assertTrue(angle(rig) > 0 && angle(rig) < 180);
    }

    @Test public void theLateJpegTurnsImmediatelyWithoutWaitingForItsBlur() throws Exception {
        MusicSceneRig rig = rig();
        rig.track("Waiting", null);
        assertTrue(content(rig).artworkWaiting());
        rig.time(560);
        Bitmap image = allocate(Bitmap.class);
        rig.music.onArtwork(image);
        rig.refresh();
        assertSame(image, content(rig).cover());
        assertFalse((boolean) MusicSceneRig.value(rig.screen, "artworkReady"));
        rig.time(835);
        rig.frame();
        float turning = angle(rig);
        assertTrue(turning > 0 && turning < 180);
        rig.complete();
        assertEquals("a completed blur does not restart the cover", turning, angle(rig), 0);
    }

    @Test public void aRepeatedAlbumCoverDoesNotTurnAgainAfterAnEmptyInterval() throws Exception {
        MusicSceneRig rig = rig();
        Bitmap image = allocate(Bitmap.class);
        int[] decodes = {0};
        Class<?> cacheType = Class.forName("tv.mooncast.receiver.TrackArtwork");
        var constructor = cacheType.getDeclaredConstructor(java.util.function.Function.class);
        constructor.setAccessible(true);
        Object cache = constructor.newInstance((java.util.function.Function<byte[], Bitmap>) bytes -> {
            decodes[0]++;
            return image;
        });
        Method read = cacheType.getDeclaredMethod("read", byte[].class);
        read.setAccessible(true);
        Bitmap first = (Bitmap) read.invoke(cache, new byte[] {1, 2, 3});
        rig.track("First", first);
        rig.complete();
        rig.time(1500);
        rig.frame();
        Bitmap repeated = (Bitmap) read.invoke(cache, new byte[] {1, 2, 3});
        assertSame(first, repeated);
        assertEquals("the same encoded bytes never allocate a new identity", 1, decodes[0]);
        rig.music.onArtwork(repeated);
        rig.refresh();
        rig.time(1600);
        rig.frame();
        assertEquals(0, angle(rig), 0);
        rig.time(2000);
        rig.track("Second", null);
        rig.time(3100);
        rig.frame();
        assertTrue(content(rig).artworkWaiting());
        rig.time(3200);
        rig.music.onArtwork(image);
        rig.refresh();
        rig.time(3475);
        rig.frame();
        assertSame(image, content(rig).cover());
        assertEquals("the last non-null album cover is still the same", 0, angle(rig), 0);
    }

    @Test public void theLatestShownCoverJoinsTheRunningTurnWithoutRestartingIt() throws Exception {
        MusicSceneRig rig = rig();
        rig.track("Current", null);
        rig.time(560);
        rig.music.onArtwork(allocate(Bitmap.class));
        rig.refresh();
        rig.time(800);
        Bitmap latest = allocate(Bitmap.class);
        rig.music.onArtwork(latest);
        rig.time(1100);
        rig.frame();
        float uninterrupted = angle(rig);
        float opacity = lastImageAlpha(rig);
        rig.host.clearArtwork();
        rig.refresh();
        assertSame(latest, content(rig).cover());
        assertEquals(uninterrupted, angle(rig), 0);
        assertEquals("joining never resets the visible cover to transparent",
                opacity, lastImageAlpha(rig), .00001f);
        assertSame(latest, turns(rig, "turnImages").get(turns(rig, "turnImages").size() - 1));
        for (long at = 1120; at <= 1660; at += 20) {
            rig.time(at);
            rig.frame();
            float nextOpacity = lastImageAlpha(rig);
            assertTrue("the joined image only becomes more visible", nextOpacity >= opacity);
            opacity = nextOpacity;
        }
        assertEquals("the turn still ends 1,100 ms after the first arrival", 0, angle(rig), 0);
        int posts = posts(rig);
        rig.time(1760);
        rig.frame();
        assertTrue("the chrome's return still requests animation frames",
                posts(rig) > posts);
    }

    @Test public void aTurningArrivalFadesThePreviousFaceUnderItsLens() throws Exception {
        for (boolean fromGlass : new boolean[] {true, false}) {
            MusicSceneRig rig = rig();
            Bitmap old = allocate(Bitmap.class), incoming = allocate(Bitmap.class);
            if (fromGlass) rig.track("Current", null);
            else {
                rig.animations(false);
                rig.track("Current", old);
                rig.complete();
                rig.animations(true);
            }
            long began = fromGlass ? 560 : 2300;
            rig.time(began - (fromGlass ? 0 : 300));
            rig.music.onArtwork(incoming);
            rig.time(began);
            rig.host.clearArtwork();
            rig.refresh();
            if (!fromGlass) rig.complete();
            assertNotNull("the ordinary artwork fade still has an outgoing snapshot",
                    MusicSceneRig.value(rig.screen, "beforeArtwork"));
            rig.time(began + 275);
            rig.frame();
            turns(rig, "images").clear();
            Class<?> pen = rig.runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen");
            pen.getField("glassCovers").setInt(null, 0);
            assertTrue(angle(rig) > 0);
            assertEquals(fromGlass ? 1 : 2, turns(rig, "images").size());
            assertSame(incoming, turns(rig, "images").get(fromGlass ? 0 : 1));
            assertEquals("the outgoing glass still fades under the turning lens",
                    fromGlass ? 1 : 0, pen.getField("glassCovers").getInt(null));
            if (fromGlass) {
                rig.complete();
                turns(rig, "images").clear();
                assertTrue(angle(rig) > 0);
                assertEquals("a blur-only callback cannot put the same flat face behind the lens",
                        1, turns(rig, "images").size());
                assertSame(incoming, turns(rig, "images").get(0));
            }
        }
    }

    @Test public void aDepartingTrackNeverBrightensBecauseItsCoverWasStillArriving()
            throws Exception {
        for (long arrivedFor : new long[] {200, 300}) {
            MusicSceneRig rig = rig();
            rig.track("Current", null);
            rig.time(560);
            rig.music.onArtwork(allocate(Bitmap.class));
            rig.refresh();
            long departure = 560 + arrivedFor;
            rig.time(departure);
            rig.frame();
            float previous = lastImageAlpha(rig);
            assertTrue(previous > 0 && previous < 1);
            rig.track("Next", null);
            assertTrue(rig.transition.leaving());
            assertEquals("Current", content(rig).title());
            assertEquals("the departure begins at the exact opacity already shown",
                    previous, lastImageAlpha(rig), .00001f);
            for (long at = departure + 20; at < departure + 1100; at += 20) {
                rig.time(at);
                rig.frame();
                assertEquals("the outgoing image keeps its own track", "Current",
                        content(rig).title());
                float opacity = lastImageAlpha(rig);
                assertTrue("the turn cannot brighten artwork that is leaving",
                        opacity <= previous + .00001f);
                previous = opacity;
            }
            rig.time(departure + 1100);
            rig.frame();
            assertEquals("Next", content(rig).title());
        }
    }

    @Test public void theShadowReturnsForFourHundredMillisecondsAfterTheOnlyTurn()
            throws Exception {
        MusicSceneRig rig = rig();
        rig.track("Current", null);
        rig.music.onArtwork(allocate(Bitmap.class));
        rig.refresh();
        rig.complete();
        rig.time(275);
        rig.frame();
        assertEquals(0, shadow(rig), 0);
        int posts = posts(rig);
        rig.time(1100);
        rig.frame();
        assertFalse("the content has finished its own fade", rig.transition.moving());
        assertNull("no second artwork fade can keep the frames alive",
                MusicSceneRig.value(rig.screen, "beforeArtwork"));
        assertTrue("chrome alone still requests frames", posts(rig) > posts);
        rig.time(1300);
        rig.frame();
        float returning = shadow(rig);
        assertTrue(returning > 0 && returning < 1);
        rig.time(1500);
        rig.frame();
        assertEquals(1, shadow(rig), 0);

        rig.time(2000);
        rig.music.onArtwork(allocate(Bitmap.class));
        rig.host.clearArtwork();
        rig.refresh();
        rig.complete();
        rig.time(2275);
        rig.frame();
        assertEquals(1 - CardCurve.FAST_OUT_SLOW_IN.at(.25f), shadow(rig), .00001f);
        rig.animations(false);
        rig.frame();
        assertEquals("disabled animation restores the whole shadow immediately",
                1, shadow(rig), 0);
    }

    @Test public void hiddenTimeDoesNotConsumeTheTurnAndDetachReleasesItsState() throws Exception {
        MusicSceneRig rig = rig();
        rig.track("First", null);
        rig.music.onArtwork(allocate(Bitmap.class));
        rig.refresh();
        rig.complete();
        rig.time(275);
        rig.frame();
        float before = angle(rig);
        rig.visible(false);
        int posts = posts(rig);
        rig.time(10_000);
        rig.refresh();
        assertEquals(before, angle(rig), .0001f);
        assertEquals(posts, posts(rig));
        rig.visible(true);
        assertEquals(before, angle(rig), .0001f);
        rig.time(10_825);
        rig.frame();
        assertEquals(0, angle(rig), 0);
        rig.invoke("onDetachedFromWindow");
        assertNull(rig.transition.shown());
        assertEquals(0, turnValue(rig, "angle"), 0);
        assertEquals(1, turnValue(rig, "chrome"), 0);
    }

    @Test public void disablingAnimationsSettlesTheTurnAndDoesNotReplayItWhenEnabled()
            throws Exception {
        MusicSceneRig rig = rig();
        rig.track("Current", null);
        rig.music.onArtwork(allocate(Bitmap.class));
        rig.refresh();
        rig.complete();
        rig.time(275);
        rig.frame();
        assertTrue(angle(rig) > 0);
        rig.animations(false);
        int posts = posts(rig);
        rig.frame();
        assertEquals(0, angle(rig), 0);
        assertEquals(1, turnValue(rig, "chrome"), 0);
        assertEquals(posts, posts(rig));
        rig.music.onArtwork(allocate(Bitmap.class));
        rig.host.clearArtwork();
        rig.refresh();
        rig.complete();
        assertEquals(0, angle(rig), 0);
        rig.animations(true);
        rig.time(600);
        rig.frame();
        assertEquals("an arrival seen with animations disabled owes no later turn", 0, angle(rig), 0);
    }

    @Test public void theSharedFlatCoverDrawingDoesNotTurnTheBubble() throws Exception {
        var pen = new MusicScreenPreparationTest.RecordingPen(null, null);
        MusicScreenPreparationTest.RecordingPen.turnAngles.clear();
        MusicScreenDrawing.drawCoverImage(pen, MusicScreenDrawing.layout(1920, 1080, 2),
                new MusicScreenDrawing.Content(new Object(), "Track", "Artist", "Album", false));
        for (float degrees : MusicScreenPreparationTest.RecordingPen.turnAngles)
            assertEquals(0, degrees, 0);
        for (String file : new String[] {"MusicCard", "MusicCardArtwork"}) {
            String source = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(
                    "src/main/java/tv/mooncast/receiver/card/" + file + ".java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            assertFalse("the bubble owns no turn state", source.contains("MusicCoverTurn"));
        }
    }

    private static MusicSceneRig rig() throws Exception {
        MusicSceneRig rig = new MusicSceneRig();
        rig.host.now = () -> rig.nowMs * 1_000_000L;
        return rig;
    }

    private static MusicScreenDrawing.Content content(MusicSceneRig rig) throws Exception {
        return (MusicScreenDrawing.Content) MusicSceneRig.value(rig.transition.shown(), "content");
    }

    private static List<?> turns(MusicSceneRig rig, String name) throws Exception {
        return (List<?>) rig.runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen")
                .getField(name).get(null);
    }

    private static float angle(MusicSceneRig rig) throws Exception {
        turns(rig, "turnImages").clear();
        List<?> angles = turns(rig, "turnAngles");
        angles.clear();
        Method draw = rig.type.getDeclaredMethod("onDraw", Canvas.class);
        draw.setAccessible(true);
        draw.invoke(rig.screen, new Object[] {null});
        return angles.isEmpty() ? 0 : (float) angles.get(angles.size() - 1);
    }

    private static float lastImageAlpha(MusicSceneRig rig) throws Exception {
        List<?> alphas = turns(rig, "imageAlphas");
        alphas.clear();
        angle(rig);
        assertFalse("a cover is painted", alphas.isEmpty());
        return (float) alphas.get(alphas.size() - 1);
    }

    private static float shadow(MusicSceneRig rig) throws Exception {
        List<?> shadows = turns(rig, "shadowAlphas");
        shadows.clear();
        angle(rig);
        return shadows.isEmpty() ? 0 : (float) shadows.get(shadows.size() - 1);
    }

    private static int posts(MusicSceneRig rig) throws Exception {
        return rig.runtime.loadClass("android.view.View").getField("animationPosts")
                .getInt(rig.screen);
    }

    private static float turnValue(MusicSceneRig rig, String method) throws Exception {
        Object turn = MusicSceneRig.value(rig.screen, "coverTurn");
        if (turn == null) return method.equals("chrome") ? 1 : 0;
        Method value = turn.getClass().getDeclaredMethod(method, long.class, boolean.class);
        value.setAccessible(true);
        return (float) value.invoke(turn, rig.nowMs, (boolean) rig.runtime
                .loadClass("android.animation.ValueAnimator").getField("enabled").get(null));
    }
}
