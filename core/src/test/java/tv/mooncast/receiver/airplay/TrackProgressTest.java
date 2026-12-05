package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public final class TrackProgressTest {
    private static final int RATE = 44_100;

    /** The three positions of the public description of the protocol. */
    @Test public void positionAndDurationComeFromTheThreeStreamPositions() {
        TrackProgress progress = TrackProgress.fromStreamPositions(1146221540L, 1146549156L,
                1195701740L, RATE, 77);

        assertEquals(327_616L * 1000 / RATE, progress.positionMs);
        assertEquals(7_428, progress.positionMs);
        assertEquals(1_122_000, progress.durationMs);
        assertEquals(77, progress.atNanoTime);
    }

    @Test public void positionsThatWrapAroundTheirThirtyTwoBitsAreReadAcrossTheWrap() {
        long start = 0xffffffffL - RATE + 1;

        TrackProgress progress = TrackProgress.fromStreamPositions(start, 2L * RATE,
                9L * RATE, RATE, 0);

        assertEquals(3_000, progress.positionMs);
        assertEquals(10_000, progress.durationMs);
    }

    @Test public void aPositionBeforeTheBeginningIsTheBeginning() {
        TrackProgress progress = TrackProgress.fromStreamPositions(10L * RATE, 9L * RATE,
                70L * RATE, RATE, 0);

        assertEquals(0, progress.positionMs);
        assertEquals(60_000, progress.durationMs);
    }

    /** A few seconds past the end: the end, as a sender a moment late says it. */
    @Test public void aPositionJustPastTheEndIsTheEnd() {
        TrackProgress progress = TrackProgress.fromStreamPositions(0, 63L * RATE, 60L * RATE,
                RATE, 0);

        assertEquals(60_000, progress.positionMs);
        assertEquals(60_000, progress.durationMs);
        assertEquals(0, TrackProgress.pastTheEndMs(0, 63L * RATE, 60L * RATE, RATE));
    }

    /**
     * The three positions an iPhone said at 23:13:36 on 18 November 2026, for the sound of a
     * video of its gallery with the length of the track before: 350.5 s of 319.0 s. Its
     * length is not that of what plays, and is not shown: the card said 5:19 of 5:19, its
     * bar full, while the video played on.
     */
    @Test public void aPositionWellPastTheEndHasNoLength() {
        TrackProgress progress = TrackProgress.fromStreamPositions(1223021951L, 1238478629L,
                1237089806L, RATE, 0);

        assertEquals(350_491, progress.positionMs);
        assertEquals(0, progress.durationMs);
        assertEquals(31_493, TrackProgress.pastTheEndMs(1223021951L, 1238478629L, 1237089806L,
                RATE));
    }

    @Test public void aTrackWithoutALengthKeepsItsPosition() {
        TrackProgress progress = TrackProgress.fromStreamPositions(1_000, 1_000 + 5L * RATE,
                1_000, RATE, 0);

        assertEquals(5_000, progress.positionMs);
        assertEquals(0, progress.durationMs);
    }

    @Test public void aLengthOfMoreThanADayIsNotBelieved() {
        // 2^32 - 1 samples at 44.1 kHz are a little over 27 hours.
        TrackProgress progress = TrackProgress.fromStreamPositions(1, 1L + RATE, 0, RATE, 0);

        assertEquals(0, progress.durationMs);
        assertEquals(1_000, progress.positionMs);
    }

    @Test public void theRateOfTheStreamGivesTheSeconds() {
        TrackProgress progress = TrackProgress.fromStreamPositions(0, 48_000, 96_000, 48_000, 0);

        assertEquals(1_000, progress.positionMs);
        assertEquals(2_000, progress.durationMs);
    }
}
