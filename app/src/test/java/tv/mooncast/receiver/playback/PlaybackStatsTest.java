package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PlaybackStatsTest {
    private static final long MS = 1_000_000L;
    private static final String NO_INCIDENT = " | audio_incidents undecodable=0 unanswered=0"
            + " left_out=0 dropped=0 jumps=0 realigned=0 cut_ms=0 added_ms=0 speed_changes=0"
            + " reopened=0 untimed=0 unfinished=0 late_at_output=0";
    private static final String EMPTY = "video received=0 decoded=0 shown=0 skipped=0 overdue=0"
            + " queue=0 handover_ms n=0 late_ms(callback) n=0"
            + " | audio played=0 lost=0 underruns=0 error_ms=unknown | delay_ms=120" + NO_INCIDENT;

    @Test public void anEmptySessionReportsZeros() {
        assertEquals(EMPTY, new PlaybackStats(false).report(120 * MS));
    }

    @Test public void countersAndTimingsAppearInTheLine() {
        PlaybackStats stats = new PlaybackStats(false);
        for (int i = 0; i < 5; i++) stats.videoReceived();
        for (int i = 0; i < 4; i++) stats.videoDecoded();
        for (int i = 0; i < 3; i++) stats.videoShown();
        stats.videoHandOver(-33 * MS);
        stats.videoHandOver(-30 * MS - 500_000);
        stats.videoHandOver(2 * MS);
        stats.videoLateness(3 * MS);
        stats.videoLateness(-1 * MS);
        stats.videoLateness(12 * MS + 400_000);
        stats.videoSkipped();
        stats.videoQueueDepth(2);
        stats.audioPlayed();
        stats.audioPlayed();
        stats.audioLost();
        stats.audioUnderruns(1);
        stats.audioError(-2 * MS - 500_000);
        assertEquals("video received=5 decoded=4 shown=3 skipped=1 overdue=1 queue=2"
                + " handover_ms min=-33.0 median=-30.5 max=2.0 n=3"
                + " late_ms(callback) min=-1.0 median=3.0 max=12.4 n=3"
                + " | audio played=2 lost=1 underruns=1 error_ms=-2.5 | delay_ms=150" + NO_INCIDENT
                + " | audio_output error_min_ms=-2.5 error_max_ms=-2.5 latency_ms=unknown"
                + " buffered_min_ms=unknown write_wait_max_ms=unknown behind_ms=unknown"
                + " behind_interval_ms=unknown",
                stats.report(150 * MS));
    }

    @Test public void aPictureHandedOverOnItsDeadlineIsNotOverdue() {
        PlaybackStats stats = new PlaybackStats(false);
        stats.videoHandOver(0);
        stats.videoHandOver(1);
        assertEquals("video received=0 decoded=0 shown=0 skipped=0 overdue=1 queue=0"
                + " handover_ms min=0.0 median=0.0 max=0.0 n=2 late_ms(callback) n=0"
                + " | audio played=0 lost=0 underruns=0 error_ms=unknown | delay_ms=120"
                + NO_INCIDENT,
                stats.report(120 * MS));
    }

    @Test public void theLineSaysWhetherRenderTimesAreDisplayTimes() {
        PlaybackStats stats = new PlaybackStats(true);
        stats.videoLateness(4 * MS);
        assertEquals("video received=0 decoded=0 shown=0 skipped=0 overdue=0 queue=0"
                + " handover_ms n=0 late_ms(display) min=4.0 median=4.0 max=4.0 n=1"
                + " | audio played=0 lost=0 underruns=0 error_ms=unknown | delay_ms=120"
                + NO_INCIDENT,
                stats.report(120 * MS));
    }

    @Test public void timingsCoverOneIntervalWhileCountersKeepRunning() {
        PlaybackStats stats = new PlaybackStats(false);
        stats.videoShown();
        stats.videoHandOver(3 * MS);
        stats.videoLateness(5 * MS);
        stats.report(120 * MS);
        stats.videoShown();
        stats.videoHandOver(-20 * MS);
        stats.videoLateness(7 * MS);
        assertEquals("video received=0 decoded=0 shown=2 skipped=0 overdue=1 queue=0"
                + " handover_ms min=-20.0 median=-20.0 max=-20.0 n=1"
                + " late_ms(callback) min=7.0 median=7.0 max=7.0 n=1"
                + " | audio played=0 lost=0 underruns=0 error_ms=unknown | delay_ms=120"
                + NO_INCIDENT,
                stats.report(120 * MS));
    }

    @Test public void resetStartsANewSession() {
        PlaybackStats stats = new PlaybackStats(false);
        stats.videoReceived();
        stats.videoShown();
        stats.videoHandOver(MS);
        stats.videoLateness(MS);
        stats.audioError(MS);
        stats.audioOutputLatency(MS);
        stats.audioBehind(MS, MS);
        stats.reset();
        assertEquals(EMPTY, stats.report(120 * MS));
    }

    @Test public void underrunsAddUpOverTheOutputsOfTheSession() {
        PlaybackStats stats = new PlaybackStats(false);
        stats.audioUnderruns(3);
        stats.audioUnderruns(2);
        assertEquals("video received=0 decoded=0 shown=0 skipped=0 overdue=0 queue=0"
                + " handover_ms n=0 late_ms(callback) n=0"
                + " | audio played=0 lost=0 underruns=5 error_ms=unknown | delay_ms=120"
                + NO_INCIDENT,
                stats.report(120 * MS));
        stats.reset();
        assertEquals(EMPTY, stats.report(120 * MS));
    }

    @Test public void whatCutOrBentTheSoundComesAfterTheDelay() {
        PlaybackStats stats = new PlaybackStats(false);
        stats.audioPlayed();
        stats.audioUndecodable();
        stats.audioUndecodable();
        stats.audioUnanswered();
        for (int i = 0; i < 3; i++) stats.audioLeftOut();
        stats.audioDropped();
        for (int i = 0; i < 8; i++) stats.audioJumped();
        stats.audioRealigned();
        stats.audioRealigned();
        stats.audioCut(149_600_000L);
        stats.audioCut(400_000L);
        stats.audioSilenceAdded(30 * MS);
        for (int i = 0; i < 12; i++) stats.audioSpeedChanged();
        stats.audioOutputReopened();
        for (int i = 0; i < 4; i++) stats.audioUntimed();
        stats.audioUnfinished();
        stats.audioLateAtOutput();
        stats.audioLateAtOutput();
        assertEquals("video received=0 decoded=0 shown=0 skipped=0 overdue=0 queue=0"
                + " handover_ms n=0 late_ms(callback) n=0"
                + " | audio played=1 lost=0 underruns=0 error_ms=unknown | delay_ms=120"
                + " | audio_incidents undecodable=2 unanswered=1 left_out=3 dropped=1 jumps=8"
                + " realigned=2 cut_ms=150 added_ms=30 speed_changes=12 reopened=1 untimed=4"
                + " unfinished=1 late_at_output=2",
                stats.report(120 * MS));
        stats.reset();
        assertEquals(EMPTY, stats.report(120 * MS));
    }

    @Test public void whatTheOutputDidComesLastOnceItWasLookedAt() {
        PlaybackStats stats = new PlaybackStats(false);
        stats.audioError(MS);
        stats.audioError(77 * MS + 400_000);
        stats.audioError(-3 * MS);
        stats.audioOutputLatency(45 * MS + 260_000);
        stats.audioBuffered(70 * MS);
        stats.audioBuffered(12 * MS + 500_000);
        stats.audioWriteWait(20 * MS);
        stats.audioWriteWait(4 * MS);
        stats.audioBehind(80 * MS, 80 * MS);
        stats.audioBehind(83 * MS, 3 * MS);
        // The parts before are those of a line that does not have this one, to the byte.
        assertEquals("video received=0 decoded=0 shown=0 skipped=0 overdue=0 queue=0"
                + " handover_ms n=0 late_ms(callback) n=0"
                + " | audio played=0 lost=0 underruns=0 error_ms=-3.0 | delay_ms=120"
                + NO_INCIDENT
                + " | audio_output error_min_ms=-3.0 error_max_ms=77.4 latency_ms=45.3"
                + " buffered_min_ms=12.5 write_wait_max_ms=20.0 behind_ms=83.0"
                + " behind_interval_ms=83.0",
                stats.report(120 * MS));
        // The extremes are those of one interval, and so is what the output lost in it; what
        // the output is now carries over.
        stats.audioError(2 * MS);
        stats.audioBehind(83 * MS + 400_000, 400_000);
        assertEquals(" | audio_output error_min_ms=2.0 error_max_ms=2.0 latency_ms=45.3"
                + " buffered_min_ms=unknown write_wait_max_ms=unknown behind_ms=83.4"
                + " behind_interval_ms=0.4",
                tail(stats.report(120 * MS)));
        assertEquals(" | audio_output error_min_ms=unknown error_max_ms=unknown latency_ms=45.3"
                + " buffered_min_ms=unknown write_wait_max_ms=unknown behind_ms=83.4"
                + " behind_interval_ms=unknown",
                tail(stats.report(120 * MS)));
        stats.reset();
        assertEquals(EMPTY, stats.report(120 * MS));
    }

    @Test public void anOutputNotMeasuredYetSaysSo() {
        PlaybackStats stats = new PlaybackStats(false);
        stats.audioBuffered(30 * MS);
        assertEquals(" | audio_output error_min_ms=unknown error_max_ms=unknown"
                + " latency_ms=unknown buffered_min_ms=30.0 write_wait_max_ms=unknown"
                + " behind_ms=unknown behind_interval_ms=unknown",
                tail(stats.report(120 * MS)));
    }

    /**
     * What an output did between the last line of a session and its end belongs to that
     * session: no line was written since, so its interval is still open when the next session
     * starts. The first line of the next one tells what its own output did, and nothing more.
     */
    @Test public void theFirstLineOfASessionTellsNothingOfTheOutputOfTheOneBefore() {
        PlaybackStats stats = new PlaybackStats(false);
        stats.audioError(-40 * MS);
        stats.audioError(77 * MS);
        stats.audioBuffered(3 * MS);
        stats.audioWriteWait(900 * MS);
        stats.audioBehind(80 * MS, 80 * MS);
        stats.reset();
        stats.audioError(MS);
        stats.audioBuffered(70 * MS);
        stats.audioWriteWait(4 * MS);
        stats.audioBehind(2 * MS, 2 * MS);
        assertEquals(" | audio_output error_min_ms=1.0 error_max_ms=1.0 latency_ms=unknown"
                + " buffered_min_ms=70.0 write_wait_max_ms=4.0 behind_ms=2.0"
                + " behind_interval_ms=2.0",
                tail(stats.report(120 * MS)));
    }

    private static String tail(String line) {
        return line.substring(line.indexOf(" | audio_output"));
    }

    @Test public void picturesDecodedUnderACoverAreCountedApartAndOnlyThen() {
        PlaybackStats stats = new PlaybackStats(false);
        for (int i = 0; i < 3; i++) {
            stats.videoReceived();
            stats.videoDecoded();
            stats.videoUnseen();
        }
        assertEquals("video received=3 decoded=3 shown=0 skipped=0 overdue=0 queue=0 unseen=3"
                + " handover_ms n=0 late_ms(callback) n=0"
                + " | audio played=0 lost=0 underruns=0 error_ms=unknown | delay_ms=120"
                + NO_INCIDENT,
                stats.report(120 * MS));
        stats.reset();
        assertEquals(EMPTY, stats.report(120 * MS));
    }
}
