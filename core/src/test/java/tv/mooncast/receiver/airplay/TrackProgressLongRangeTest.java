package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public final class TrackProgressLongRangeTest {
    private static final long HOUR_MS = 3_600_000;
    private static final int[] RATES = {44_100, 48_000};
    private static final long[] STARTS = {0, 0x80000000L, 0xfffff000L};

    @Test public void positionsAcrossTheSignedBoundaryBelongToALongTrack() {
        for (int rate : RATES) {
            for (long start : STARTS) {
                long total = samples(15 * HOUR_MS, rate);
                for (long gone : new long[] {0x7fffffffL, 0x80000000L,
                        0x80000001L, samples(14 * HOUR_MS, rate)}) {
                    TrackProgress progress = parse(start, gone, total, rate);

                    assertEquals(TrackProgress.Range.IN_TRACK, progress.range);
                    assertEquals(gone * 1000 / rate, progress.positionMs);
                    assertEquals(15 * HOUR_MS, progress.durationMs);
                    assertEquals(0, past(start, gone, total, rate));
                }
            }
        }
    }

    @Test public void bothBoundsOfAFullDayTrackAreInsideAcrossTheRtpWrap() {
        for (int rate : RATES) {
            for (long start : STARTS) {
                long total = samples(24 * HOUR_MS, rate);
                for (long gone : new long[] {0, total - 1, total}) {
                    TrackProgress progress = parse(start, gone, total, rate);

                    assertEquals(TrackProgress.Range.IN_TRACK, progress.range);
                    assertEquals(gone * 1000 / rate, progress.positionMs);
                    assertEquals(TrackProgress.MAX_DURATION_MS, progress.durationMs);
                    assertEquals(0, past(start, gone, total, rate));
                }
            }
        }
    }

    @Test public void positionsBeforeAFullDayTrackRemainBeforeItsBeginning() {
        for (int rate : RATES) {
            for (long start : STARTS) {
                long total = samples(24 * HOUR_MS, rate);
                for (long gone : new long[] {-1, -rate}) {
                    TrackProgress progress = parse(start, gone, total, rate);

                    assertEquals(TrackProgress.Range.UNKNOWN, progress.range);
                    assertEquals(0, progress.positionMs);
                    assertEquals(TrackProgress.MAX_DURATION_MS, progress.durationMs);
                    assertEquals(0, past(start, gone, total, rate));
                }
            }
        }
    }

    @Test public void positionsJustAfterALongTrackKeepTheSameFiveSecondTolerance() {
        for (int rate : RATES) {
            for (long start : STARTS) {
                long total = samples(15 * HOUR_MS, rate);
                for (long after : new long[] {1, 5_000}) {
                    long gone = total + samples(after, rate);
                    TrackProgress progress = parse(start, gone, total, rate);

                    assertEquals(TrackProgress.Range.UNKNOWN, progress.range);
                    assertEquals(15 * HOUR_MS, progress.positionMs);
                    assertEquals(15 * HOUR_MS, progress.durationMs);
                    assertEquals(0, past(start, gone, total, rate));
                }
            }
        }
    }

    @Test public void aPositionMoreThanFiveSecondsPastALongTrackRetainsTheMismatch() {
        for (int rate : RATES) {
            for (long start : STARTS) {
                long total = samples(15 * HOUR_MS, rate);
                // Round up so integer milliseconds still exceed the tolerance at 44.1 kHz.
                long gone = total + (5_001L * rate + 999) / 1000;
                TrackProgress progress = parse(start, gone, total, rate);

                assertEquals(TrackProgress.Range.MISMATCH, progress.range);
                assertEquals(15 * HOUR_MS + 5_001, progress.positionMs);
                assertEquals(0, progress.durationMs);
                assertEquals(5_001, past(start, gone, total, rate));
            }
        }
    }

    @Test public void withoutUsableBoundsTheSignedDistanceStillDisambiguatesThePosition() {
        for (int rate : RATES) {
            for (long total : new long[] {0, samples(24 * HOUR_MS + 1_000, rate)}) {
                TrackProgress progress = parse(0, 0x80000000L, total, rate);

                assertEquals(TrackProgress.Range.UNKNOWN, progress.range);
                assertEquals(0, progress.positionMs);
                assertEquals(0, progress.durationMs);
                assertEquals(0, past(0, 0x80000000L, total, rate));
            }
        }
    }

    private static long samples(long millis, int rate) { return millis * rate / 1000; }

    private static TrackProgress parse(long start, long gone, long total, int rate) {
        return TrackProgress.fromStreamPositions(start, (start + gone) & 0xffffffffL,
                (start + total) & 0xffffffffL, rate, 77);
    }

    private static long past(long start, long gone, long total, int rate) {
        return TrackProgress.pastTheEndMs(start, (start + gone) & 0xffffffffL,
                (start + total) & 0xffffffffL, rate);
    }
}
