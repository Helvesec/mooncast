package tv.mooncast.receiver.card;

import android.graphics.Bitmap;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

/** The screen keeps its departing cover and background through pre-sheet artwork and decode. */
public final class MusicArtworkOrderTest {
    @Test public void nextWhilePausedKeepsTheOldPictureUntilItsDepartureEnds() throws Exception {
        MusicSceneRig f = settled();
        Object old = f.transition.shown();
        Bitmap next = allocate(Bitmap.class);
        f.animations(true);
        f.music.onPlaybackState(TrackPlaybackState.PAUSED, 0);
        f.time(100);
        f.music.onArtwork(next);
        f.refresh();
        assertEquals(content(old), content(f.transition.shown()));
        f.time(132);
        f.music.onTrackInfo(new TrackInfo("E", "Artist", "Album"), 132_000_000L);
        f.refresh();
        assertEquals("asynchronous blur preparation keeps D's complete picture", content(old),
                content(f.transition.shown()));
        f.time(180);
        f.complete();
        Object departing = f.transition.shown();
        assertEquals(content(old), content(departing));
        for (long time : new long[] {200, 630, 1279}) {
            f.time(time);
            f.frame();
            assertEquals(content(old), content(f.transition.shown()));
            assertSame(MusicSceneRig.value(old, "blur"),
                    MusicSceneRig.value(f.transition.shown(), "blur"));
        }
        f.time(1280);
        f.frame();
        assertSame(next, cover(f.transition.shown()));
    }

    @Test public void aCoverOnlyMixtureStopsChangingThroughoutTheDeparture() throws Exception {
        MusicSceneRig f = settled();
        f.animations(true);
        f.time(100);
        f.track("D", allocate(Bitmap.class));
        f.complete();
        f.time(550);
        f.frame();
        float before = (float) MusicSceneRig.value(f.screen, "artworkFraction");
        assertTrue(before > 0 && before < 1);
        f.music.onTrackInfo(new TrackInfo("E", "Artist", "Album"), 550_000_000L);
        f.refresh();
        for (long time : new long[] {566, 1000, 1200, 1649}) {
            f.time(time);
            f.frame();
            assertEquals("the departure freezes both cover and background mixture", before,
                    (float) MusicSceneRig.value(f.screen, "artworkFraction"), .00001f);
        }
        f.time(1650);
        f.frame();
        assertNull(MusicSceneRig.value(f.screen, "beforeArtwork"));
    }

    @Test public void aFrozenMixtureDoesNotAnimateWhileTheDepartedTrackWaitsAtZero()
            throws Exception {
        MusicSceneRig f = settled();
        f.animations(true);
        f.time(100);
        f.track("D", allocate(Bitmap.class));
        f.complete();
        f.time(550);
        f.music.onTrackInfo(new TrackInfo("E", "Artist", "Album"), 550_000_000L);
        f.refresh();
        f.time(600);
        f.music.onArtwork(allocate(Bitmap.class));
        f.refresh();
        f.time(1650);
        f.frame();
        assertEquals(0, f.transition.alpha(), 0);
        assertFalse(f.transition.moving());
        Class<?> view = f.runtime.loadClass("android.view.View");
        int posted = view.getField("animationPosts").getInt(f.screen);
        f.time(1700);
        f.frame();
        assertEquals(posted, view.getField("animationPosts").getInt(f.screen));
    }

    private static MusicSceneRig settled() throws Exception {
        MusicSceneRig f = new MusicSceneRig();
        f.animations(false);
        f.track("D", allocate(Bitmap.class));
        f.complete();
        return f;
    }
    private static Object content(Object picture) throws Exception {
        return MusicSceneRig.value(picture, "content");
    }
    private static Object cover(Object picture) throws Exception {
        return ((MusicScreenDrawing.Content) content(picture)).cover();
    }
}
