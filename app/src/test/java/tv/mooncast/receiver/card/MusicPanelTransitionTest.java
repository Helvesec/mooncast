package tv.mooncast.receiver.card;

import android.graphics.Bitmap;
import java.lang.reflect.Method;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackProgress;
import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

/** Real screen frames; the pen records the opacity and words actually sent to Android. */
public final class MusicPanelTransitionTest {
    @Test public void progressLeavesWithItsTrackAndTheQuestionHasNoOldTimes() throws Exception {
        MusicSceneRig f = first();
        f.animations(true);
        f.time(100);
        f.music.onTrackInfo(new TrackInfo("", "", ""), f.nowMs * 1_000_000L);
        f.refresh();
        f.time(650);
        f.frame();
        draw(f);
        assertEquals(1 - CardCurve.FAST_OUT_SLOW_IN.at(.5f), alpha(f, "0:45"), .00001f);
        assertEquals(alpha(f, "0:45"), rails(f).get(0), 0);
        f.time(2300);
        f.frame();
        draw(f);
        assertFalse(texts(f).contains("0:45"));
        assertTrue(rails(f).isEmpty());

        f.time(2400);
        f.track("Second", null);
        f.time(3500);
        f.frame();
        f.time(3566);
        f.frame();
        draw(f);
        assertFalse("the first 66 ms of the new arrival cannot show the previous position",
                texts(f).contains("0:45"));
        assertTrue(rails(f).isEmpty());
        long reportTime = f.nowMs * 1_000_000L;
        f.music.onProgress(new TrackProgress(4_000, 300_000, reportTime), reportTime);
        f.refresh();
        draw(f);
        assertEquals("late times begin their own arrival", 0, alpha(f, "0:04"), 0);
        assertEquals(0, alpha(f, "5:00"), 0);
        assertEquals(0, rails(f).get(0), 0);
        assertEquals("the button and origin stay fully visible", 1, alpha(f, "word"), 0);
    }

    @Test public void aReportDuringTheQuestionIsKeptForItsFollowingIdentity() throws Exception {
        MusicSceneRig f = first();
        f.music.onTrackInfo(new TrackInfo("", "", ""), f.nowMs * 1_000_000L);
        f.refresh();
        f.host.position = new tv.mooncast.receiver.playback.AudioPosition.Snapshot(
                1000, 1000, 0, new Object());
        f.music.onProgress(new TrackProgress(9_000, 180_000, 0, 1000, 1000), 0);
        f.refresh();
        f.track("Second", null);
        draw(f);
        assertEquals(1, alpha(f, "0:09"), 0);
        assertEquals(1, alpha(f, "3:00"), 0);
        assertFalse(texts(f).contains("0:45"));
    }

    @Test public void ordinaryTicksAndLateMetadataKeepTheSameTracksProgress() throws Exception {
        MusicSceneRig f = first();
        f.music.onTrackInfo(new TrackInfo("First", "Artist", "Late album"), 0);
        f.refresh();
        draw(f);
        assertEquals(1, alpha(f, "0:45"), 0);
        f.music.onProgress(new TrackProgress(46_000, 120_000, 0), 0);
        f.refresh();
        draw(f);
        assertEquals(1, alpha(f, "0:46"), 0);
    }

    @Test public void theSameTracksTimesKeepTickingWhileItsNewBlurIsPending() throws Exception {
        MusicSceneRig f = first();
        f.track("First", allocate(Bitmap.class));
        f.music.onProgress(new TrackProgress(48_000, 120_000, 0), 0);
        f.refresh();
        draw(f);
        assertEquals(1, alpha(f, "0:48"), 0);
        assertFalse(texts(f).contains("0:45"));
    }

    @Test public void aKnownTrackChangeNeedsANewReportButDoesNotChangeTheClock() throws Exception {
        MusicSceneRig f = first();
        TrackProgress old = f.music.progressReport();
        f.track("Second", null);
        draw(f);
        assertFalse(texts(f).contains("0:45"));
        assertEquals(45_000, f.music.positionMs());
        assertEquals(120_000, f.music.durationMs());
        assertSame(old, f.music.progressReport());
        f.music.onProgress(new TrackProgress(2_000, 240_000, 0), 0);
        f.refresh();
        draw(f);
        assertEquals(1, alpha(f, "0:02"), 0);
    }

    @Test public void aFutureAnchorDoesNotLabelOldSamplesWithTheNewTracksTimes()
            throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.animations(false);
        Object stream = new Object();
        f.host.position = new tv.mooncast.receiver.playback.AudioPosition.Snapshot(
                1000, 1000, 0, stream);
        f.music.onProgress(new TrackProgress(5000, 60_000, 0, 1000, 1000), 0);
        f.track("First", null);
        TrackProgress applied = f.music.progressReport();
        f.host.position = new tv.mooncast.receiver.playback.AudioPosition.Snapshot(
                1500, 1000, 500_000_000L, stream);
        f.music.tick(500_000_000L, true);
        f.time(500);
        f.track("Second", null);
        f.music.onProgress(new TrackProgress(30_000, 120_000, 500_000_000L, 3000, 1000),
                500_000_000L);
        f.refresh();
        assertEquals("the playback clock still follows the old samples", 5500,
                f.music.positionMs());
        assertSame(applied, f.music.progressReport());
        draw(f);
        assertTrue("a received future report is not an applied position", rails(f).isEmpty());
        f.host.position = new tv.mooncast.receiver.playback.AudioPosition.Snapshot(
                3000, 1000, 2_000_000_000L, stream);
        f.music.tick(2_000_000_000L, true);
        f.refresh();
        assertNotSame(applied, f.music.progressReport());
        draw(f);
        assertEquals(1, alpha(f, "0:30"), 0);
        assertEquals(1, alpha(f, "2:00"), 0);
    }

    @Test public void anAppliedMismatchCannotSupplyTimesWhileTheRestoredTrackWaitsForItsAnchor()
            throws Exception {
        restoredTrackWaitsForItsAnchor(false);
    }

    @Test public void anUnknownAfterMismatchCannotSupplyTheRestoredTracksTimes() throws Exception {
        restoredTrackWaitsForItsAnchor(true);
    }

    @Test public void anEstablishedTrackKeepsItsPositionAtTheSendersTolerance() throws Exception {
        MusicSceneRig f = first();
        f.music.onProgress(new TrackProgress(120_000, 120_000, 0, -1, 0,
                TrackProgress.Range.UNKNOWN), 0);
        f.refresh();
        draw(f);
        assertEquals(1, alpha(f, "2:00"), 0);
    }

    private static void restoredTrackWaitsForItsAnchor(boolean unknownAfterMismatch)
            throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.animations(false);
        Object stream = new Object();
        f.host.position = new tv.mooncast.receiver.playback.AudioPosition.Snapshot(
                1000, 1000, 0, stream);
        f.music.onProgress(new TrackProgress(5000, 60_000, 0, 1000, 1000), 0);
        f.track("First", null);
        f.host.position = new tv.mooncast.receiver.playback.AudioPosition.Snapshot(
                1500, 1000, 500_000_000L, stream);
        TrackProgress mismatch = new TrackProgress(70_000, 0, 500_000_000L, 1500, 1000,
                TrackProgress.Range.MISMATCH);
        f.music.onProgress(mismatch, 500_000_000L);
        f.refresh();
        assertEquals("", f.music.track().title);
        draw(f);
        assertTrue(rails(f).isEmpty());
        if (unknownAfterMismatch) {
            mismatch = new TrackProgress(71_000, 0, 500_000_000L, 1500, 1000);
            f.music.onProgress(mismatch, 500_000_000L);
            f.refresh();
            assertEquals("", f.music.track().title);
        }
        f.music.onProgress(new TrackProgress(7_000, 60_000, 500_000_000L, 3000, 1000),
                500_000_000L);
        f.refresh();
        assertEquals("First", f.music.track().title);
        assertSame(mismatch, f.music.progressReport());
        assertEquals(unknownAfterMismatch ? 71_000 : 70_000, f.music.positionMs());
        draw(f);
        assertTrue("the restored title cannot borrow the mismatched samples' time",
                rails(f).isEmpty());
        f.host.position = new tv.mooncast.receiver.playback.AudioPosition.Snapshot(
                3000, 1000, 2_000_000_000L, stream);
        f.music.tick(2_000_000_000L, true);
        f.refresh();
        draw(f);
        assertEquals(1, alpha(f, "0:07"), 0);
    }

    private static MusicSceneRig first() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.animations(false);
        f.music.onProgress(new TrackProgress(45_000, 120_000, 0), 0);
        f.track("First", allocate(Bitmap.class));
        f.complete();
        return f;
    }

    private static void draw(MusicSceneRig f) throws Exception {
        texts(f).clear();
        alphas(f).clear();
        rails(f).clear();
        Method draw = f.type.getDeclaredMethod("onDraw", android.graphics.Canvas.class);
        draw.setAccessible(true);
        draw.invoke(f.screen, allocate(MusicSceneRig.Canvas.class));
    }

    private static float alpha(MusicSceneRig f, String text) throws Exception {
        int index = texts(f).indexOf(text);
        assertTrue("missing text: " + text, index >= 0);
        return alphas(f).get(index);
    }
    private static List<String> texts(MusicSceneRig f) throws Exception { return list(f, "texts"); }
    private static List<Float> alphas(MusicSceneRig f) throws Exception {
        return list(f, "textAlphas");
    }
    private static List<Float> rails(MusicSceneRig f) throws Exception { return list(f, "railAlphas"); }
    @SuppressWarnings("unchecked")
    private static <T> List<T> list(MusicSceneRig f, String name) throws Exception {
        return (List<T>) f.runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen")
                .getField(name).get(null);
    }
}
