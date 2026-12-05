package tv.mooncast.receiver.music;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import static org.junit.Assert.*;

/** The missing-image interval belongs to the sender's update, never to a refresh. */
public final class ArtworkArrivalTest {
    @Test public void observingALateMissingImageDoesNotStartAnotherThreeSeconds() {
        Fixture f = new Fixture();
        f.sheet("Track");
        f.music.onArtwork("Cover");
        f.at(10_000);
        f.music.onArtwork(null);
        f.at(12_500); // No view asked about the wait before this point.
        assertTrue(f.music.artworkWaiting());
        assertEquals(13_000, f.tasks.get(f.tasks.size() - 1).at);
        f.at(13_000);
        assertFalse(f.music.artworkWaiting());
    }

    @Test public void theMeasuredNoneThenJpegOrdersNeverShowAnAbsentCoverSign() {
        for (long delay : new long[] {20, 560, 1_100, 2_500}) {
            Fixture f = new Fixture();
            f.sheet("Before");
            f.music.onArtwork("First cover");
            f.at(5_000);
            f.music.onArtwork(null);
            f.sheet("After");
            assertEquals("the words are already current", "After", f.music.track().title);
            assertNull(f.music.artwork());
            assertTrue(f.music.artworkWaiting());
            f.at(5_000 + delay - 1);
            assertTrue("empty glass before JPEG at " + delay, f.music.artworkWaiting());
            f.at(5_000 + delay);
            f.music.onArtwork("Second cover");
            assertEquals("Second cover", f.music.artwork());
            assertFalse(f.music.artworkWaiting());
            f.at(8_001);
            assertFalse(f.music.artworkWaiting());
            assertEquals("Second cover", f.music.artwork());
        }
    }

    @Test public void unchangedTrackMissingImageWaitsOnceForItsReplacement() {
        Fixture f = new Fixture();
        f.sheet("Track");
        f.music.onArtwork("Cover");
        f.at(10_000);
        f.music.onArtwork(null);
        f.at(10_100);
        f.sheet("Track"); // A repeated sheet cannot cancel the image/none interval.
        f.at(10_300);
        assertNull(f.music.artwork());
        assertTrue(f.music.artworkWaiting());
        f.at(12_900);
        f.music.onArtwork(null); // Nor may a repeated image/none renew it forever.
        f.at(13_000);
        assertFalse(f.music.artworkWaiting());
        f.at(13_100);
        f.music.onArtwork("New cover");
        assertFalse(f.music.artworkWaiting());
        f.at(14_000);
        f.music.onArtwork(null);
        f.at(14_300);
        assertTrue("the next missing interval is independent", f.music.artworkWaiting());
    }

    @Test public void noJpegSettlesAtThreeSecondsWithoutDelayingWords() {
        Fixture f = new Fixture();
        f.sheet("Track");
        assertTrue(f.music.artworkWaiting());
        assertEquals("Track", f.music.track().title);
        f.at(2_999);
        assertTrue(f.music.artworkWaiting());
        f.at(3_000);
        assertFalse(f.music.artworkWaiting());
        assertEquals("Track", f.music.track().title);
    }

    @Test public void metadataEnrichmentAndImageNoneNeverRestartTheDeadline() {
        Fixture f = new Fixture();
        f.sheet("Track");
        assertTrue(f.music.artworkWaiting());
        f.at(1_500);
        f.music.onTrackInfo(new TrackInfo("Track", "Artist", "Album"), f.now * 1_000_000);
        f.music.onArtwork(null);
        f.at(2_900);
        f.music.onTrackInfo(new TrackInfo("Track", "Artist", "Album"), f.now * 1_000_000);
        assertTrue(f.music.artworkWaiting());
        f.at(3_000);
        assertFalse(f.music.artworkWaiting());
    }

    @Test public void aCoverAlreadyOwnedByTheSheetNeedsNoWaiting() {
        Fixture f = new Fixture();
        f.sheet("Before");
        f.music.onArtwork("Before cover");
        f.at(5_000);
        f.music.onArtwork("After cover");
        f.sheet("After");
        assertEquals("After cover", f.music.artwork());
        assertFalse(f.music.artworkWaiting());
    }

    @Test public void theInitialUnknownIntervalStartsAtTheSessionNotAtItsFirstView() {
        Fixture f = new Fixture();
        assertTrue("no unseen presentation timer", f.tasks.isEmpty());
        f.at(2_000);
        assertTrue(f.music.artworkWaiting());
        assertEquals(3_000, f.tasks.get(0).at);
        f.at(3_000);
        assertFalse(f.music.artworkWaiting());
        f.sheet("First known title");
        assertTrue(f.music.artworkWaiting());
        f.at(5_999);
        assertTrue(f.music.artworkWaiting());
        f.at(6_000);
        assertFalse(f.music.artworkWaiting());
    }

    @Test public void aNewTrackAndAClosedSessionRejectOlderTimeouts() {
        Fixture f = new Fixture();
        int[] changes = {0};
        ArtworkArrival arrival = new ArtworkArrival(f::later, f::nanoTime, () -> changes[0]++);
        arrival.opened();
        assertTrue(arrival.waiting());
        f.at(1_000);
        arrival.track(new TrackInfo("Next", "", ""), f.nanoTime(), false);
        assertTrue(arrival.waiting());
        f.at(3_000);
        assertEquals(0, changes[0]);
        assertTrue(arrival.waiting());
        f.at(4_000);
        assertEquals(1, changes[0]);
        assertFalse(arrival.waiting());
        arrival.track(new TrackInfo("Last", "", ""), f.nanoTime(), false);
        assertTrue(arrival.waiting());
        arrival.forget();
        f.at(7_000);
        assertFalse(arrival.waiting());
        assertEquals(1, changes[0]);
    }

    @Test public void aReceivedImageCancelsThePendingNotification() {
        Fixture f = new Fixture();
        int[] changes = {0};
        ArtworkArrival arrival = new ArtworkArrival(f::later, f::nanoTime, () -> changes[0]++);
        arrival.opened();
        assertTrue(arrival.waiting());
        f.at(2_500);
        arrival.received(true);
        f.at(3_000);
        assertEquals(0, changes[0]);
        assertFalse(arrival.waiting());
    }

    private record Task(long at, Runnable run) { }
    private static final class Fixture implements MusicHost {
        long now;
        final List<Task> tasks = new ArrayList<>();
        final NowPlaying<String> music = new NowPlaying<>(this, () -> false);
        Fixture() { music.onSessionOpened("Sender"); }
        void sheet(String title) {
            music.onTrackInfo(new TrackInfo(title, "", ""), nanoTime());
        }
        void at(long target) {
            while (true) {
                tasks.sort(Comparator.comparingLong(Task::at));
                if (tasks.isEmpty() || tasks.get(0).at > target) break;
                Task task = tasks.remove(0);
                now = task.at;
                task.run.run();
            }
            now = target;
        }
        @Override public long nanoTime() { return now * 1_000_000; }
        @Override public void later(Runnable task, long delay) {
            tasks.add(new Task(now + delay, task));
        }
        @Override public void openMusicScreen() { }
        @Override public void onViewerSilenced(boolean silenced) { }
    }
}
