package tv.mooncast.receiver.music;

import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import static org.junit.Assert.*;

/** An image already owned by A cannot delay B's actual image after its sheet. */
public final class SaidArtworkOwnershipTest {
    @Test public void aRecentPreviousCoverCannotDelayTheNewTitlesOwnCover() {
        for (long gapMs : new long[] {5, 30, 168, 200, 299, 400}) {
            Fixture f = new Fixture();
            f.sheet("A");
            f.music.onArtwork("Cover A");
            f.now = gapMs * 1_000_000L;
            f.sheet("B");
            assertNull("A's image is not a fresh fact about B at " + gapMs, f.music.artwork());
            f.now += 1_000_000L;
            f.music.onArtwork("Cover B");
            assertEquals("B's actual cover applies at once", "Cover B", f.music.artwork());
        }
    }

    @Test public void anIdenticalAlbumImageAfterTheNewSheetAlsoAppliesAtOnce() {
        Fixture f = new Fixture();
        f.sheet("A");
        f.music.onArtwork("Album");
        f.now = 200_000_000L;
        f.sheet("B");
        assertNull(f.music.artwork());
        f.now = 201_000_000L;
        f.music.onArtwork("Album");
        assertEquals("Album", f.music.artwork());
    }

    private static final class Fixture implements MusicHost {
        long now;
        final NowPlaying<String> music = new NowPlaying<>(this, () -> false);
        Fixture() { music.onSessionOpened("Sender"); music.onSoundOpened(); }
        void sheet(String title) { music.onTrackInfo(new TrackInfo(title, "Artist", ""), now); }
        @Override public long nanoTime() { return now; }
        @Override public void later(Runnable task, long delay) { }
        @Override public void openMusicScreen() { }
        @Override public void onViewerSilenced(boolean silenced) { }
    }
}
