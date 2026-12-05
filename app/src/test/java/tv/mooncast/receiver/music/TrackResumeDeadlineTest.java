package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import java.util.PriorityQueue;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.playback.AudioPosition;

/** A check after play must not charge the pause's running RTP clock to the new title. */
public class TrackResumeDeadlineTest {
    @Test public void nextWhilePausedWaitsForTheResumeReportInsteadOfChargingThePause() {
        for (boolean frozenAnchor : new boolean[] {false, true}) {
            for (int quantum : new int[] {1, 10, 20}) {
                for (int starts : new int[] {-20, 0, 10, 14}) {
                    for (int reportDelay : new int[] {20, 29}) {
                        Rig r = new Rig(quantum); r.nextWhilePaused(frozenAnchor, starts);
                        r.sheet(5_000, "B", TrackPlaybackState.PLAYING);
                        r.advance(5_000 + reportDelay - 1);
                        assertFalse("the paused report cannot start a scheduled check",
                                r.music.timesShown());
                        r.report(5_000 + reportDelay, 4_770 + reportDelay, 0, 249_333);
                        assertTrue(r.music.timesShown());
                        assertEquals(249_333, r.music.durationMs());
                        assertTrue("only samples played after the fresh anchor count",
                                r.music.positionMs() >= 200 && r.music.positionMs() <= 230);
                    }
                }
            }
        }
    }

    static final class Rig implements MusicHost, NowPlaying.Screen {
        private static final long ORIGIN = 200_000_000_000L;
        private record Task(long at, int order, Runnable run) implements Comparable<Task> {
            @Override public int compareTo(Task other) {
                int time = Long.compare(at, other.at);
                return time != 0 ? time : Integer.compare(order, other.order);
            }
        }
        final PriorityQueue<Task> tasks = new PriorityQueue<>();
        final Object generation = new Object();
        final NowPlaying<String> music = new NowPlaying<>(this, () -> false);
        final int quantum;
        long ms = -100_000;
        long heldFrom = Long.MAX_VALUE, heldUntil = Long.MIN_VALUE;
        int order, calls, changes;

        Rig(int quantum) {
            this.quantum = quantum;
            music.onSessionOpened("Sender"); music.onSoundOpened(); advance(-99_000);
            sheet(-60_000, "A", TrackPlaybackState.PLAYING);
            report(-59_990, -60_220, 240_000, 307_021);
            assertTrue(music.timesShown());
        }

        void nextWhilePaused(boolean frozenAnchor, int restartOffset) {
            advance(-1_000); heldFrom = -1_000; heldUntil = 5_000 + restartOffset;
            sheet(-1_000, "A", TrackPlaybackState.PAUSED);
            report(-10, frozenAnchor ? -997 : -240, 0, 249_333);
            sheet(0, "B", TrackPlaybackState.PAUSED);
            assertFalse(music.timesShown());
        }

        void sheet(long at, String title, TrackPlaybackState state) {
            advance(at);
            // SenderParameters tells the sheet before the caps state it carries.
            music.onTrackInfo(new TrackInfo(title, "Artist", ""), nanoTime());
            music.onPlaybackState(state, nanoTime());
        }

        void report(long at, long anchor, long position, long duration) {
            advance(at);
            music.onProgress(new TrackProgress(position, duration, nanoTime(),
                    sample(anchor), 44_100), nanoTime());
        }

        void advance(long target) {
            while (!tasks.isEmpty() && tasks.peek().at <= target) {
                Task task = tasks.remove(); ms = task.at; calls++; task.run.run();
                assertTrue("bounded checks", calls < 1_000);
            }
            ms = target;
        }

        long sample(long at) { return 100_000_000 + at * 44_100 / 1000; }
        @Override public long nanoTime() { return ORIGIN + ms * 1_000_000; }
        @Override public AudioPosition.Snapshot audioPosition() {
            long at = Math.floorDiv(ms, quantum) * quantum;
            if (at >= heldFrom && at < heldUntil) at = heldFrom;
            return new AudioPosition.Snapshot(sample(at), 44_100,
                    ORIGIN + at * 1_000_000, generation);
        }
        @Override public void later(Runnable task, long delayMs) {
            tasks.add(new Task(ms + delayMs, order++, task));
        }
        @Override public void openMusicScreen() { music.attach(this); }
        @Override public void onViewerSilenced(boolean silenced) {}
        @Override public void onTrackChanged() { changes++; }
        @Override public void onMusicEnded() {}
    }
}
