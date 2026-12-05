package tv.mooncast.receiver.card;

import android.graphics.Bitmap;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.music.MusicHost;
import tv.mooncast.receiver.music.NowPlaying;
import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

/** Sender orders measured on the card: a new title cannot retain its predecessor's cover. */
public final class MusicCardCoverOrderTest {
    @Test public void theNextSheetClearsThePreviousCoverBeforeTheImageNoneGraceEnds()
            throws Exception {
        Fixture f = new Fixture();
        f.sheet("C");
        f.cover(f.first);
        f.cover(null);
        assertSame("image/none still keeps the same track whole", f.first, f.card.artwork.bitmap);
        f.sheet("D");
        assertNull("the first frame of D cannot contain C", f.card.artwork.bitmap);
        f.later();
        assertNull(f.card.artwork.bitmap);
        f.cover(f.second);
        assertSame(f.second, f.card.artwork.bitmap);
    }

    @Test public void aNewSheetWithoutImageNoneAlsoLosesThePreviousCoverInItsFirstFrame()
            throws Exception {
        Fixture f = new Fixture();
        f.sheet("A");
        f.cover(f.first);
        f.sheet("B");
        assertNull(f.card.artwork.bitmap);
        f.cover(f.second);
        assertSame(f.second, f.card.artwork.bitmap);
    }

    @Test public void artworkBeforeItsSheetDoesNotRepaintThePreviousTitle() throws Exception {
        Fixture f = new Fixture();
        f.sheet("D");
        f.cover(f.first);
        f.cover(f.second);
        assertSame(f.first, f.card.artwork.bitmap);
        f.sheet("E");
        assertSame("the adjacent new sheet claims its pending cover", f.second,
                f.card.artwork.bitmap);
        f.later();
        assertSame(f.second, f.card.artwork.bitmap);
    }

    @Test public void aCoverOnlyCorrectionSettlesAfterTheAdjacentSheetWindow() throws Exception {
        Fixture f = new Fixture();
        f.sheet("A");
        f.cover(f.first);
        f.cover(f.second);
        assertSame(f.first, f.card.artwork.bitmap);
        f.later();
        assertSame(f.second, f.card.artwork.bitmap);
    }

    @Test public void returningTheSameTrackFromUnknownRetainsItsCover() throws Exception {
        Fixture f = new Fixture();
        f.sheet("A");
        f.cover(f.first);
        f.sheet("");
        assertNull(f.card.artwork.bitmap);
        f.sheet("A");
        assertSame(f.first, f.card.artwork.bitmap);
        f.sheet("");
        f.sheet("B");
        assertNull(f.card.artwork.bitmap);
    }

    private static final class Fixture implements MusicHost {
        final List<Runnable> pending = new ArrayList<>();
        final NowPlaying<Bitmap> music = new NowPlaying<>(this, () -> false);
        final MusicCardRefreshTest.Rig card = new MusicCardRefreshTest.Rig(music);
        final Bitmap first = allocate(Bitmap.class), second = allocate(Bitmap.class);
        Fixture() throws Exception { music.onSessionOpened("Sender"); card.follow(); }
        void sheet(String title) throws Exception {
            music.onTrackInfo(new TrackInfo(title, "", ""), 0);
            card.refresh();
        }
        void cover(Bitmap cover) throws Exception { music.onArtwork(cover); card.refresh(); }
        void later() throws Exception {
            List<Runnable> tasks = new ArrayList<>(pending);
            pending.clear();
            tasks.forEach(Runnable::run);
            card.refresh();
        }
        @Override public void later(Runnable task, long delay) {
            if (delay == 300) pending.add(task);
        }
        @Override public void openMusicScreen() { }
        @Override public void onViewerSilenced(boolean silenced) { }
    }
}
