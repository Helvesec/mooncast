package tv.mooncast.receiver.card;

import android.graphics.Bitmap;
import java.lang.reflect.Method;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.playback.AudioPosition;
import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

/** Artwork waiting must not prolong a pre-sheet position under the departing title. */
public final class MusicArtworkTimesTest {
    @Test public void theBubbleDoesNotKeepAnOldTitleAtTheNextTracksStart() throws Exception {
        MusicCardTimesTest.Rig r = new MusicCardTimesTest.Rig();
        r.sheet(-3000, "A");
        r.report(-2900, 1_000_000, 11_672_200, 14_538_700);
        r.music.onArtwork(allocate(Bitmap.class));
        r.card.follow();
        assertEquals("4:02", r.text(r.card.position));
        r.report(0, 20_000_000, 20_000_000, 33_538_700);
        r.card.refresh();
        assertEquals("0:00", r.text(r.card.position));
        r.sheet(2, "B");
        r.card.refresh();
        assertEquals("the new sheet must clear the retouched old title immediately", "B",
                r.text(MusicSceneRig.value(r.card.card, "titleView")));
        assertEquals(android.view.View.INVISIBLE, r.card.progressBlock.visibility);
    }

    @Test public void theScreenWithoutAnimationsDoesNotHoldRetouchedOldTimesForArtwork()
            throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.host.now = () -> f.nowMs * 1_000_000L;
        f.animations(false);
        f.track("A", allocate(Bitmap.class));
        f.complete();
        report(f, 1_000_000, 11_672_200, 14_538_700);
        f.refresh();
        assertEquals("4:02", controls(f).played());
        f.time(3000);
        report(f, 20_000_000, 20_000_000, 33_538_700);
        f.refresh();
        assertEquals("0:00", controls(f).played());
        f.time(3001);
        f.music.tick(3_001_000_000L, true);
        f.refresh();
        f.time(3002);
        f.music.onTrackInfo(new TrackInfo("B", "Artist", "Album"), 3_002_000_000L);
        f.refresh();
        for (long time : new long[] {3002, 3008, 3144, 3288}) {
            f.time(time);
            f.frame();
            Object shown = f.transition.shown();
            MusicScreenDrawing.Content content = (MusicScreenDrawing.Content)
                    MusicSceneRig.value(shown, "content");
            assertEquals("artwork cannot hold A at B's start at " + time, "B", content.title());
            assertFalse(controls(f).progress());
        }
    }

    private static MusicScreenDrawing.Controls controls(MusicSceneRig f) throws Exception {
        return (MusicScreenDrawing.Controls) MusicSceneRig.value(f.screen, "controls");
    }

    private static void report(MusicSceneRig f, long start, long current, long end)
            throws Exception {
        long now = f.nowMs * 1_000_000L;
        f.host.position = new AudioPosition.Snapshot(current + 8820, 44100, now, f);
        Method parse = TrackProgress.class.getDeclaredMethod("fromStreamPositions",
                long.class, long.class, long.class, int.class, long.class, long.class);
        parse.setAccessible(true);
        f.music.onProgress((TrackProgress) parse.invoke(null, start, current, end,
                44100, now, current), now);
    }
}
