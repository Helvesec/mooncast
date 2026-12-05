package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public final class TrackProgressRangeTest {
    @Test public void moreThanFiveSecondsPastTheEndRetainsTheMismatchWithoutALength() {
        TrackProgress progress = TrackProgress.fromStreamPositions(1000, 66001, 61000,
                1000, 77, 66001);

        assertEquals(TrackProgress.Range.MISMATCH, progress.range);
        assertEquals(65001, progress.positionMs);
        assertEquals(0, progress.durationMs);
        assertEquals(66001, progress.streamTimestamp);
        assertEquals(1000, progress.sampleRate);
        assertEquals(77, progress.atNanoTime);
    }

    @Test public void theToleranceDoesNotMakeAnOutsidePositionBelongToTheTrack() {
        for (long current : new long[] {61001, 66000}) {
            TrackProgress progress = TrackProgress.fromStreamPositions(1000, current, 61000,
                    1000, 0);
            assertEquals(TrackProgress.Range.UNKNOWN, progress.range);
            assertEquals(60000, progress.durationMs);
            assertEquals(60000, progress.positionMs);
        }
        TrackProgress before = TrackProgress.fromStreamPositions(1000, 999, 61000, 1000, 0);
        assertEquals(TrackProgress.Range.UNKNOWN, before.range);
        assertEquals(0, before.positionMs);
    }

    @Test public void bothTrackBoundsAndPositionsAcrossTheWrapAreInside() {
        long start = 0x1_0000_0000L - 1000;
        for (long current : new long[] {start, 0, 9000}) {
            TrackProgress progress = TrackProgress.fromStreamPositions(start, current, 9000,
                    1000, 0);
            assertEquals(TrackProgress.Range.IN_TRACK, progress.range);
            assertEquals(10000, progress.durationMs);
        }
        assertEquals(TrackProgress.Range.MISMATCH,
                TrackProgress.fromStreamPositions(start, 14001, 9000, 1000, 0).range);
    }

    @Test public void anAbsentOrImplausibleLengthIsUnknownRatherThanAMismatch() {
        assertEquals(TrackProgress.Range.UNKNOWN,
                TrackProgress.fromStreamPositions(1000, 9000, 1000, 1000, 0).range);
        assertEquals(TrackProgress.Range.UNKNOWN,
                TrackProgress.fromStreamPositions(1, 44101, 0, 44100, 0).range);
    }

    @Test public void localPlayerPositionsIdentifyTheTrackOnlyWithinAKnownLength() {
        assertEquals(TrackProgress.Range.IN_TRACK, new TrackProgress(0, 10000, 0).range);
        assertEquals(TrackProgress.Range.IN_TRACK, new TrackProgress(10000, 10000, 0).range);
        assertEquals(TrackProgress.Range.UNKNOWN, new TrackProgress(2000, 0, 0).range);
        assertEquals(TrackProgress.Range.UNKNOWN, new TrackProgress(-1, 10000, 0).range);
        assertEquals(TrackProgress.Range.UNKNOWN, new TrackProgress(10001, 10000, 0).range);
        assertEquals(TrackProgress.Range.UNKNOWN,
                new TrackProgress(1000, TrackProgress.MAX_DURATION_MS + 1, 0).range);
    }
}
