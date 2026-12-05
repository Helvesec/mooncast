package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import java.util.PriorityQueue;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.playback.AudioPosition;

/** AudioTrack refreshes and timestamp jitter must not defer an anchor to a view tick. */
public class TrackAnchorRetryTest {
    @Test public void repeatedSnapshotsAndJitterStillShowEveryPlayedAnchorWithoutViewTicks() {
        for (int quantum : new int[] {8, 10, 15, 20, 32, 46}) {
            for (long jitterUs : new long[] {0, 100, 500, 1_000}) {
                for (int phase = 0; phase < 200; phase++) {
                    Rig r = new Rig(quantum, jitterUs, phase);
                    r.first(); r.sheet(0, "B");
                    long reportNs = (513_000L + phase * 137L) * 1_000;
                    r.report(reportNs, reportNs / Rig.MS, 323_820);
                    r.advance(reportNs + (200 + quantum + 17) * Rig.MS);
                    assertTrue("refresh=" + quantum + ", jitter=" + jitterUs
                            + ", phase=" + phase, r.said.timesShown());
                    assertEquals(323_820, r.said.clock().durationMs());
                    assertTrue(r.said.clock().positionMs() <= reportNs / Rig.MS + quantum + 17);
                }
            }
        }
    }

    @Test public void repeatedSheetsCannotCancelTheCheckForAnUnchangedOutputSnapshot() {
        Rig r = new Rig(46, 1_000, 7); r.first(); r.sheet(0, "B");
        r.report(4 * Rig.MS, 4, 323_820);
        r.advance(204 * Rig.MS); assertFalse(r.said.timesShown());
        r.sheet(205 * Rig.MS, "B"); r.sheet(215 * Rig.MS, "B");
        r.advance(265 * Rig.MS); assertTrue(r.said.timesShown());
    }

    @Test public void aResumeReportRearmsTheChecksWhileTheAudioOutputStillHasItsPausedSnapshot() {
        for (int quantum : new int[] {1, 10, 20, 46}) {
            TrackResumeDeadlineTest.Rig r = new TrackResumeDeadlineTest.Rig(quantum);
            r.nextWhilePaused(false, 100);
            r.sheet(5_000, "B", TrackPlaybackState.PLAYING);
            r.report(5_020, 4_790, 0, 249_333);
            assertFalse(r.music.timesShown()); int before = r.changes;
            r.advance(5_099); assertFalse(r.music.timesShown());
            r.advance(5_100 + quantum + 16);
            assertTrue("resume refresh=" + quantum, r.music.timesShown());
            assertTrue(r.changes > before);
            assertTrue("the pause did not advance the new title",
                    r.music.positionMs() >= 300 && r.music.positionMs() < 400);
        }
    }

    @Test public void aPausedReportBoundAfterPlayDoesNotCountAsANewResumeReport() {
        TrackResumeDeadlineTest.Rig r = new TrackResumeDeadlineTest.Rig(10);
        r.advance(-1_000); r.heldFrom = -1_000; r.heldUntil = 5_100;
        r.sheet(-1_000, "A", TrackPlaybackState.PAUSED);
        r.sheet(1_900, "B", TrackPlaybackState.PAUSED);
        // Equal-duration successors wait three seconds: this binds at 5,020 ms.
        r.report(2_020, 2_020, 0, 307_021);
        r.sheet(5_000, "B", TrackPlaybackState.PLAYING);
        r.advance(5_150);
        assertFalse("binding an earlier report must not charge its paused RTP gap",
                r.music.timesShown());
        r.report(5_200, 4_970, 0, 307_021);
        assertTrue(r.music.timesShown());
        assertEquals(230, r.music.positionMs(), 1);
    }

    @Test public void aNewAnchorGetsItsOwnRetriesAfterThePreviousWindowExpired() {
        long ms = 1_000_000L;
        Object generation = new Object();
        AudioPosition.Snapshot[] heard = {
            new AudioPosition.Snapshot(1_000, 1_000, 0, generation)
        };
        TrackClock clock = new TrackClock(() -> heard[0]);
        clock.told(new TrackProgress(0, 60_000, 200 * ms, 1_100, 1_000), 200 * ms);
        assertEquals(215 * ms, clock.deadlineNs(200 * ms));
        assertEquals(Long.MAX_VALUE, clock.deadlineNs(500 * ms));
        // A different, already-due seek needs a new bounded window even with this same output.
        TrackProgress next = new TrackProgress(20_000, 60_000, 600 * ms, 1_200, 1_000);
        clock.told(next, 600 * ms);
        assertEquals(615 * ms, clock.deadlineNs(600 * ms));
        heard[0] = new AudioPosition.Snapshot(1_200, 1_000, 610 * ms, generation);
        clock.tick(615 * ms, true);
        assertSame(next, clock.report());
        assertEquals(20_000, clock.positionMs());
        assertEquals(Long.MAX_VALUE, clock.deadlineNs(615 * ms));
    }

    private static final class Rig {
        static final long MS = 1_000_000L;
        private record Task(long at, long order, Runnable run) implements Comparable<Task> {
            @Override public int compareTo(Task other) {
                int time = Long.compare(at, other.at);
                return time != 0 ? time : Long.compare(order, other.order);
            }
        }
        final PriorityQueue<Task> tasks = new PriorityQueue<>();
        final Object generation = new Object();
        final int quantum;
        final long jitterNs, seed;
        final SaidTrack<Object> said;
        long now = -200_000 * MS;
        long order;
        int calls;

        Rig(int quantum, long jitterUs, long seed) {
            this.quantum = quantum; jitterNs = jitterUs * 1_000; this.seed = seed;
            said = new SaidTrack<>((run, ms) ->
                    tasks.add(new Task(now + ms * MS, order++, run)), () -> {},
                    this::heard, () -> now);
        }
        void first() {
            said.soundOpened(); sheet(-100_000 * MS, "A");
            report(-99_487 * MS, 513, 307_021); advance(-MS);
        }
        void sheet(long at, String title) {
            advance(at); said.track(new TrackInfo(title, "Artist", ""), now);
        }
        void report(long at, long position, long duration) {
            advance(at);
            said.progress(new TrackProgress(position, duration, now, sample(at), 44_100), now);
        }
        void advance(long until) {
            while (!tasks.isEmpty() && tasks.peek().at <= until) {
                Task task = tasks.remove(); now = task.at; calls++; task.run.run();
                assertTrue("no busy polling", calls < 200);
            }
            now = until;
        }
        AudioPosition.Snapshot heard() {
            long refresh = Math.floorDiv(now, quantum * MS) * quantum * MS;
            long index = Math.floorDiv(refresh, quantum * MS);
            long mix = (index * 6_364_136_223_846_793_005L + seed) >>> 33;
            long error = jitterNs == 0 ? 0 : mix % (2 * jitterNs + 1) - jitterNs;
            return new AudioPosition.Snapshot(sample(refresh - 200 * MS), 44_100,
                    Math.min(now, refresh + error), generation);
        }
        long sample(long at) { return 100_000_000L + Math.floorDiv(at * 44_100, 1_000_000_000L); }
    }
}
