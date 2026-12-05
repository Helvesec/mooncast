package tv.mooncast.receiver.card;

import java.lang.reflect.Method;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackProgress;
import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

/** Actual screen frames when a sender's valid report follows the content's own arrival. */
public final class MusicLateProgressTest {
    @Test public void lateReportsUseTheContentCurveAtSixtyAndFiftyFramesPerSecond()
            throws Exception {
        for (double period : new double[] {16, 1000.0 / 60, 20}) {
            MusicSceneRig f = nextTrack();
            f.time(2600);
            report(f, 4_000, 249_000);
            assertEquals(0, rail(f), 0);
            int posted = posts(f);
            float previous = 0;
            long previousTime = 2600;
            for (int frame = 1; ; frame++) {
                long now = Math.min(3700, 2600 + Math.round(frame * period));
                f.time(now);
                f.frame();
                float value = rail(f);
                float contentStep = curve(now - 2600) - curve(previousTime - 2600);
                assertTrue("the same curve at " + period + " ms: " + now,
                        value - previous <= contentStep + .00001f);
                assertTrue(value <= f.transition.alpha());
                previous = value;
                previousTime = now;
                if (now == 3700) break;
            }
            assertTrue("times keep frames after the content settles", posts(f) > posted);
            assertEquals(1, rail(f), 0);
        }
    }

    @Test public void pauseThenNextThenResumeFadesTheTimesWhenTheirSoundFinallyPlays()
            throws Exception {
        MusicSceneRig f = nextTrack();
        Object stream = new Object();
        f.host.position = new tv.mooncast.receiver.playback.AudioPosition.Snapshot(
                1000, 1000, 100_000_000L, stream);
        f.music.onPlaybackState(tv.mooncast.receiver.airplay.TrackPlaybackState.PAUSED,
                100_000_000L);
        f.time(500);
        f.music.onProgress(new TrackProgress(0, 249_000, 500_000_000L, 3000, 1000),
                500_000_000L);
        f.refresh();
        f.time(5000);
        f.frame();
        assertEquals(0, rail(f), 0);
        f.music.onPlaybackState(tv.mooncast.receiver.airplay.TrackPlaybackState.PLAYING,
                5_000_000_000L);
        f.host.position = new tv.mooncast.receiver.playback.AudioPosition.Snapshot(
                3000, 1000, 5_000_000_000L, stream);
        f.music.tick(5_000_000_000L, true);
        f.refresh();
        assertEquals(0, rail(f), 0);
        float previous = 0;
        long previousTime = 5000;
        for (long now = 5020; now < 6100; now += 20) {
            f.time(now);
            f.frame();
            float value = rail(f);
            assertTrue(value - previous <= curve(now - 5000)
                    - curve(previousTime - 5000) + .00001f);
            previous = value;
            previousTime = now;
        }
        f.time(6100);
        f.frame();
        assertEquals(1, rail(f), 0);
    }

    @Test public void aLateReportsOwnArrivalStopsBrighteningAsSoonAsItsTrackDeparts()
            throws Exception {
        MusicSceneRig f = nextTrack();
        f.time(2622);
        report(f, 4_000, 249_000);
        assertEquals(0, rail(f), 0);
        f.time(2800);
        f.frame();
        float before = rail(f);
        assertTrue(before > 0 && before < f.transition.alpha());
        f.track("Third", null);
        assertEquals("departure retains its own times fade", before, rail(f), .00001f);
        float previous = before;
        for (long now = 2820; now < 3900; now += 20) {
            f.time(now);
            f.frame();
            float value = rail(f);
            assertTrue("departing times never brighten at " + now, value <= previous);
            assertTrue(value <= f.transition.alpha());
            previous = value;
        }
    }

    @Test public void hidingTheWindowPausesTheShownTracksOwnTimesFade() throws Exception {
        MusicSceneRig f = nextTrack();
        f.time(2600);
        report(f, 4_000, 249_000);
        f.time(2800);
        f.frame();
        float before = rail(f);
        f.visible(false);
        f.time(6000);
        f.visible(true);
        assertEquals(before, rail(f), .00001f);
        f.time(6900);
        f.frame();
        assertEquals(1, rail(f), 0);
    }

    @Test public void anOutgoingTimesFadeAlsoPausesWhenAnotherTrackIsWaiting() throws Exception {
        MusicSceneRig f = nextTrack();
        f.time(2600);
        report(f, 4_000, 249_000);
        f.time(2800);
        f.frame();
        f.track("Third", null);
        float before = rail(f);
        f.visible(false);
        f.time(6000);
        f.visible(true);
        assertEquals(before, rail(f), .00001f);
    }

    @Test public void returningTheSameTitleDuringDepartureDoesNotRestartItsTimesArrival()
            throws Exception {
        MusicSceneRig f = nextTrack();
        f.time(2600);
        report(f, 4_000, 249_000);
        f.time(2800);
        f.frame();
        f.music.onTrackInfo(new tv.mooncast.receiver.airplay.TrackInfo("", "", ""),
                2_800_000_000L);
        f.refresh();
        f.time(2850);
        f.frame();
        float before = rail(f);
        f.track("Second", null);
        assertEquals("a returning title cannot replace the departing snapshot's fade",
                before, rail(f), .00001f);
    }

    @Test public void disablingAnimationsMakesLateTimesImmediate() throws Exception {
        MusicSceneRig f = nextTrack();
        f.time(2600);
        f.animations(false);
        report(f, 4_000, 249_000);
        assertEquals(1, rail(f), 0);
    }

    @Test public void disablingAnimationsDuringTheTimesArrivalSchedulesNoMoreFrames()
            throws Exception {
        MusicSceneRig f = nextTrack();
        f.time(2600);
        report(f, 4_000, 249_000);
        f.time(2800);
        f.frame();
        assertTrue(rail(f) > 0 && rail(f) < 1);
        f.animations(false);
        int before = posts(f);
        f.frame();
        assertEquals(1, rail(f), 0);
        assertEquals(before, posts(f));
    }

    private static float curve(long elapsed) {
        return CardCurve.FAST_OUT_SLOW_IN.at(elapsed / 1100f);
    }

    private static MusicSceneRig nextTrack() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.animations(false);
        f.track("First", null);
        report(f, 45_000, 120_000);
        f.animations(true);
        f.time(100);
        f.track("Second", null);
        return f;
    }
    private static void report(MusicSceneRig f, long position, long duration) throws Exception {
        long now = f.nowMs * 1_000_000L;
        f.music.onProgress(new TrackProgress(position, duration, now), now);
        f.refresh();
    }
    private static int posts(MusicSceneRig f) throws Exception {
        return f.runtime.loadClass("android.view.View").getField("animationPosts").getInt(f.screen);
    }
    @SuppressWarnings("unchecked")
    static float rail(MusicSceneRig f) throws Exception {
        List<Float> alphas = (List<Float>) f.runtime.loadClass(
                "tv.mooncast.receiver.card.AndroidMusicPen").getField("railAlphas").get(null);
        alphas.clear();
        Method draw = f.type.getDeclaredMethod("onDraw", android.graphics.Canvas.class);
        draw.setAccessible(true);
        draw.invoke(f.screen, allocate(MusicSceneRig.Canvas.class));
        return alphas.isEmpty() ? 0 : alphas.get(0);
    }
}
