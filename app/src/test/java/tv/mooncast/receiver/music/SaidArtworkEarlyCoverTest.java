package tv.mooncast.receiver.music;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import static org.junit.Assert.*;

/** The next title's JPEG may come before its sheet; that sheet then keeps it. */
public final class SaidArtworkEarlyCoverTest {
    private static final long PLAYED_MS = 200_000;

    @Test public void afterATitleWithoutCoverTheNextSheetKeepsItsEarlyCover() {
        for (long gapMs : new long[] {27, 107, 607, 1_000}) {
            Fixture f = new Fixture();
            f.sheet("A", 0);
            f.cover(null, 0);
            f.settle();
            f.cover("Cover B", PLAYED_MS);
            f.sheet("B", PLAYED_MS + gapMs);
            assertEquals("gap " + gapMs, "Cover B", f.music.artwork());
            assertFalse(f.music.artworkWaiting());
        }
    }

    @Test public void afterImageNoneTheNextSheetKeepsItsEarlyCover() {
        for (long gapMs : new long[] {27, 607}) {
            Fixture f = new Fixture();
            f.sheet("A", 0);
            f.cover("Cover A", 0);
            f.cover(null, PLAYED_MS);
            f.cover("Cover B", PLAYED_MS + 20);
            f.sheet("B", PLAYED_MS + 20 + gapMs);
            f.settle();
            assertEquals("gap " + gapMs, "Cover B", f.music.artwork());
        }
    }

    @Test public void aCoverSettledOnThePreviousTitleIsClaimedByASheetSoonAfter() {
        for (long gapMs : new long[] {301, 607, 1_000}) {
            Fixture f = new Fixture();
            f.sheet("A", 0);
            f.cover("Cover A", 0);
            f.cover("Cover B", PLAYED_MS);
            f.settle();
            assertEquals("Cover B", f.music.artwork());
            f.sheet("B", PLAYED_MS + gapMs);
            assertEquals("gap " + gapMs, "Cover B", f.music.artwork());
        }
    }

    @Test public void aLateCoverLongBeforeTheNextSheetStaysWithItsTitle() {
        Fixture f = new Fixture();
        f.sheet("A", 0);
        f.cover("Cover A", PLAYED_MS);
        f.sheet("B", PLAYED_MS + 1_500);
        assertNull(f.music.artwork());
    }

    @Test public void aCoverInsideItsTitlesWaitOrSentAgainIsNeverTheNextTitles() {
        Fixture f = new Fixture();
        f.sheet("A", 0);
        f.cover("Cover A", 2_900);
        f.sheet("B", 3_000);
        assertNull("A's own cover", f.music.artwork());
        f.cover("Cover B", 3_001);
        f.cover("Cover B", PLAYED_MS);
        f.sheet("C", PLAYED_MS + 50);
        assertNull("B's cover sent again", f.music.artwork());
    }

    @Test public void aClaimedCoverNeverDelaysTheNewTitlesOwnCover() {
        Fixture f = new Fixture();
        f.sheet("A", 0);
        f.cover("Late A", PLAYED_MS);
        f.sheet("B", PLAYED_MS + 500);
        assertEquals("Late A", f.music.artwork());
        f.cover("Cover B", PLAYED_MS + 501);
        assertEquals("Cover B", f.music.artwork());
    }

    @Test public void aNoCoverAfterTheEarlyCoverLeavesTheNextSheetWithout() {
        Fixture f = new Fixture();
        f.sheet("A", 0);
        f.cover("Cover B", PLAYED_MS);
        f.cover(null, PLAYED_MS + 10);
        f.sheet("B", PLAYED_MS + 50);
        f.settle();
        assertNull(f.music.artwork());
    }

    private static final class Fixture implements MusicHost {
        long now;
        final List<Runnable> later = new ArrayList<>();
        final NowPlaying<String> music = new NowPlaying<>(this, () -> false);
        Fixture() { music.onSessionOpened("Sender"); music.onSoundOpened(); }
        void sheet(String title, long atMs) {
            now = atMs * 1_000_000L;
            music.onTrackInfo(new TrackInfo(title, "Artist", ""), now);
        }
        void cover(String cover, long atMs) {
            now = atMs * 1_000_000L;
            music.onArtwork(cover);
        }
        void settle() {
            List<Runnable> due = new ArrayList<>(later);
            later.clear();
            due.forEach(Runnable::run);
        }
        @Override public long nanoTime() { return now; }
        @Override public void later(Runnable task, long delay) {
            if (delay == SaidArtwork.SETTLE_MS) later.add(task);
        }
        @Override public void openMusicScreen() { }
        @Override public void onViewerSilenced(boolean silenced) { }
    }
}
