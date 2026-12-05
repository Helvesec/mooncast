package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import java.util.PriorityQueue;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.playback.AudioPosition;

/** The model owns recovery and played-anchor deadlines even when neither view ticks. */
public class TrackDeadlineTest {
    @Test public void aFreshPreSheetSpanNotifiesBothViewsWithoutAnyViewTick() {
        Rig r = new Rig(); r.sheet(-1_000, "A"); r.report(-13, 0, 249_000);
        r.sheet(0, "B"); int before = r.changes;
        r.advance(299); assertFalse(r.music.timesShown());
        r.advance(300);
        assertTrue(r.music.timesShown()); assertEquals(249_000, r.music.durationMs());
        assertEquals(before + 1, r.changes);
    }

    @Test public void aHeldReportRecoversAtItsDeadlineAndNotAtTheNextViewTick() {
        Rig r = new Rig(); r.first(); r.report(0, 0, 249_000);
        int before = r.changes;
        r.advance(1_499); assertEquals(307_000, r.music.durationMs());
        r.advance(1_500);
        assertTrue(r.music.timesShown()); assertEquals(249_000, r.music.durationMs());
        assertEquals("both views hear the replacement without a tick", before + 1, r.changes);
    }

    @Test public void anAnchorTwoHundredMillisecondsAheadNotifiesBothViewsWhenItPlays() {
        Rig r = new Rig(); r.first(); r.sheet(0, "B"); r.report(4, 0, 249_000);
        assertFalse(r.music.timesShown()); int before = r.changes;
        r.advance(203); assertFalse(r.music.timesShown());
        r.advance(204);
        assertTrue(r.music.timesShown()); assertEquals(249_000, r.music.durationMs());
        assertEquals(0, r.music.positionMs(), 1);
        assertEquals(before + 1, r.changes);
    }

    @Test public void anAudioTimestampRefreshedEveryTenMillisecondsNeedsNoViewTick() {
        for (int phase = 0; phase < 10; phase++) {
            Rig r = new Rig(); r.quantumMs = 10; r.first();
            r.sheet(phase, "B"); r.report(phase + 4, 0, 249_000);
            int before = r.changes;
            r.advance(phase + 203); assertFalse(r.music.timesShown());
            r.advance(phase + 224);
            assertTrue("timestamp phase " + phase, r.music.timesShown());
            assertEquals(249_000, r.music.durationMs());
            assertTrue(r.music.positionMs() >= 0 && r.music.positionMs() <= 20);
            assertEquals(before + 1, r.changes);
        }
    }

    @Test public void aSheetBetweenDeadlineAndViewTickTakesTheRecoveredReport() throws Exception {
        for (long gap : new long[] {1_550, 1_600, 1_700, 1_800, 1_950, 2_400}) {
            TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.first();
            r.simple(0, 30_000_000, 0, 249_000);
            r.sheet(gap, "B"); r.shown(249_000);
        }
    }

    @Test public void aLateTickDoesNotExtendTheReclaimWindow() throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.first();
        r.simple(0, 30_000_000, 0, 249_000);
        r.tick(2_000); r.shown(249_000);
        r.sheet(3_100, "B"); assertFalse(r.music.timesShown());
    }

    @Test public void aStalledOutputIsCheckedForAtMostThreeHundredMilliseconds() {
        Rig r = new Rig(); r.first(); r.sheet(0, "B"); r.report(4, 0, 249_000);
        r.stalled = r.audioPosition();
        r.advance(204); assertFalse(r.music.timesShown());
        int before = r.calls;
        r.advance(504); int done = r.calls;
        assertTrue("identical snapshots are retried", done > before);
        assertTrue("checks are spaced by fifteen milliseconds", done - before <= 20);
        r.advance(60_000);
        assertEquals(done, r.calls); assertFalse(r.music.timesShown());
    }

    @Test public void pausingClosingAndEndingInvalidateAnAnchorCheck() {
        for (int action = 0; action < 3; action++) {
            Rig r = new Rig(); r.first(); r.sheet(0, "B"); r.report(4, 0, 249_000);
            if (action == 0) r.music.onPlaybackState(TrackPlaybackState.PAUSED, r.nanoTime());
            else if (action == 1) r.music.onSoundClosed();
            else r.music.onSessionClosed();
            int changes = r.changes;
            r.advance(204);
            assertFalse(r.music.timesShown()); assertEquals(changes, r.changes);
        }
    }

    @Test public void aReplacementSessionCannotRunTheOldRecovery() {
        Rig r = new Rig(); r.first(); r.report(0, 0, 249_000);
        r.music.onSessionClosed(); r.music.onSessionOpened("Sender");
        r.sheet(100, "B"); int before = r.changes;
        r.advance(2_000);
        assertFalse(r.music.timesShown()); assertEquals(before, r.changes);
    }

    private static final class Rig implements MusicHost, NowPlaying.Screen {
        private static final long ORIGIN = 40_000_000_000L;
        private record Task(long at, int order, Runnable run) implements Comparable<Task> {
            @Override public int compareTo(Task other) {
                int time = Long.compare(at, other.at);
                return time != 0 ? time : Integer.compare(order, other.order);
            }
        }
        final PriorityQueue<Task> tasks = new PriorityQueue<>();
        final Object generation = new Object();
        final NowPlaying<String> music = new NowPlaying<>(this, () -> false);
        AudioPosition.Snapshot stalled;
        long ms = -5_000;
        int changes, order, calls, quantumMs = 1;
        boolean lastShown;
        TrackProgress lastReport;
        Rig() {
            music.onSessionOpened("Sender"); music.onSoundOpened(); advance(-4_000);
        }
        void first() { sheet(-3_000, "A"); report(-2_900, 20_000, 307_000); advance(-2_700); }
        void sheet(long at, String title) {
            ms = at; music.onTrackInfo(new TrackInfo(title, "", ""), nanoTime());
        }
        void report(long at, long position, long span) {
            ms = at;
            long sample = sample(at + 200);
            music.onProgress(new TrackProgress(position, span, nanoTime(), sample, 44_100),
                    nanoTime());
        }
        void advance(long target) {
            while (!tasks.isEmpty() && tasks.peek().at <= target) {
                Task task = tasks.remove(); ms = Math.max(ms, task.at); calls++; task.run.run();
                assertTrue("no busy polling", calls < 100);
            }
            ms = target;
        }
        long sample(long at) { return 50_000_000 + at * 44_100 / 1000; }
        @Override public long nanoTime() { return ORIGIN + ms * 1_000_000; }
        @Override public AudioPosition.Snapshot audioPosition() {
            long observed = Math.floorDiv(ms, quantumMs) * quantumMs;
            return stalled != null ? stalled
                    : new AudioPosition.Snapshot(sample(observed), 44_100,
                            ORIGIN + observed * 1_000_000, generation);
        }
        @Override public void later(Runnable task, long delayMs) {
            tasks.add(new Task(ms + delayMs, order++, task));
        }
        @Override public void openMusicScreen() { music.attach(this); }
        @Override public void onViewerSilenced(boolean silenced) {}
        @Override public void onTrackChanged() {
            boolean shown = music.timesShown();
            TrackProgress report = music.progressReport();
            if (shown != lastShown || report != lastReport) changes++;
            lastShown = shown; lastReport = report;
        }
        @Override public void onMusicEnded() {}
    }
}
