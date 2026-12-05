package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AudioSteeringTest {
    private static final long MS = 1_000_000L;
    private static final long T0 = 70_000 * MS;

    @Test public void theFirstSampleIsAlwaysMeasured() {
        AudioSteering steering = new AudioSteering(48000);
        assertFalse(steering.aligned());
        assertTrue(steering.measureDue(T0, false, false));
    }

    @Test public void aFirstSampleThatIsEarlyIsPrecededBySilence() {
        AudioSteering steering = new AudioSteering(48000);
        // It would be heard 25 ms before it is due: 1200 frames of silence put it on time.
        assertEquals(1200, steering.onMeasure(-25 * MS, T0, true));
        assertTrue(steering.aligned());
        assertEquals(0, steering.skip(0, 480));
        assertEquals(1.0, steering.speed(), 0);
    }

    @Test public void aFirstSampleThatIsLateLosesItsBeginningAcrossFrames() {
        AudioSteering steering = new AudioSteering(48000);
        // 25 ms late: 1200 frames are left out, two whole frames of 480 and half of a third.
        assertEquals(0, steering.onMeasure(25 * MS, T0, true));
        assertEquals(480, steering.skip(0, 480));
        assertEquals(480, steering.skip(0, 480));
        assertEquals(240, steering.skip(0, 480));
        assertEquals(0, steering.skip(0, 480));
    }

    @Test public void aSmallFirstErrorIsStillRemovedExactly() {
        AudioSteering steering = new AudioSteering(48000);
        assertEquals(96, steering.onMeasure(-2 * MS, T0, true));
    }

    @Test public void soundAlone77MsLateIsMadeUpBySpeedAndNothingIsLeftOut() {
        AudioSteering steering = new AudioSteering(48000);
        steering.onMeasure(0, T0, true, 400 * MS);
        assertEquals(0, steering.onMeasure(77 * MS, T0 + 1000 * MS, true, 400 * MS));
        assertFalse(steering.placedAgain());
        assertTrue(steering.aligned());
        assertEquals(0, steering.skip(0, 480));
        assertEquals(1.005, steering.speed(), 0);
        // Early by as much: played slower, and no silence written.
        assertEquals(0, steering.onMeasure(-77 * MS, T0 + 2000 * MS, true, 400 * MS));
        assertEquals(0.995, steering.speed(), 0);
    }

    @Test public void soundAlone450MsLateIsLeftOutInStretches() {
        AudioSteering steering = new AudioSteering(48000);
        steering.onMeasure(0, T0, true, 400 * MS);
        assertEquals(0, steering.onMeasure(450 * MS, T0 + 1000 * MS, true, 400 * MS));
        assertTrue(steering.placedAgain());
        // 200 ms at most, then a new measurement.
        assertFalse(steering.aligned());
        assertEquals(9600, steering.skip(0, 20_000));
    }

    @Test public void theSame77MsWithPicturesIsLeftOutAtOnce() {
        AudioSteering steering = new AudioSteering(48000);
        steering.onMeasure(0, T0, true);
        assertEquals(0, steering.onMeasure(77 * MS, T0 + 1000 * MS, true));
        assertTrue(steering.placedAgain());
        assertEquals(3696, steering.skip(0, 20_000));
    }

    @Test public void onceAlignedTheErrorIsMeasuredEverySecond() {
        AudioSteering steering = new AudioSteering(48000);
        steering.onMeasure(0, T0, true);
        assertFalse(steering.measureDue(T0 + 999 * MS, false, true));
        assertTrue(steering.measureDue(T0 + 1000 * MS, false, true));
    }

    @Test public void untilTheOutputReportedItIsMeasuredFourTimesASecond() {
        AudioSteering steering = new AudioSteering(48000);
        steering.onMeasure(0, T0, true);
        assertFalse(steering.measureDue(T0 + 249 * MS, false, false));
        assertTrue(steering.measureDue(T0 + 250 * MS, false, false));
    }

    @Test public void anOutputThatRanDryIsMeasuredSoonButNotOnEveryFrame() {
        AudioSteering steering = new AudioSteering(48000);
        steering.onMeasure(0, T0, true);
        assertFalse(steering.measureDue(T0 + 10 * MS, true, true));
        assertTrue(steering.measureDue(T0 + 100 * MS, true, true));
    }

    @Test public void aSmallDriftIsCorrectedBySpeedAlone() {
        AudioSteering steering = new AudioSteering(48000);
        steering.onMeasure(0, T0, true);
        assertEquals(0, steering.onMeasure(12 * MS, T0 + 1000 * MS, true));
        assertEquals(1.005, steering.speed(), 0);
        assertEquals(0, steering.skip(0, 480));
        assertEquals(0, steering.onMeasure(-12 * MS, T0 + 2000 * MS, true));
        assertEquals(0.995, steering.speed(), 0);
        assertEquals(0, steering.onMeasure(0, T0 + 3000 * MS, true));
        assertEquals(1.0, steering.speed(), 0);
    }

    @Test public void aLargeLatenessIsRemovedAtOnceAtNormalSpeed() {
        AudioSteering steering = new AudioSteering(44100);
        steering.onMeasure(0, T0, true);
        steering.onMeasure(20 * MS, T0 + 1000 * MS, true);
        assertEquals(1.005, steering.speed(), 0);
        // 100 ms late: 4410 frames are left out, and the speed returns to normal.
        assertEquals(0, steering.onMeasure(100 * MS, T0 + 2000 * MS, true));
        assertEquals(1.0, steering.speed(), 0);
        for (int frame = 0; frame < 9; frame++) assertEquals(480, steering.skip(0, 480));
        assertEquals(90, steering.skip(0, 480));
        assertEquals(0, steering.skip(0, 480));
    }

    @Test public void aLargeEarlinessIsFilledWithSilence() {
        AudioSteering steering = new AudioSteering(48000);
        steering.onMeasure(0, T0, true);
        assertEquals(4800, steering.onMeasure(-100 * MS, T0 + 1000 * MS, true));
        assertEquals(0, steering.skip(0, 480));
    }

    @Test public void soundFarAheadIsReachedInStretchesOfSilenceMeasuredAgainAfterEach() {
        AudioSteering steering = new AudioSteering(48000);
        // Ten seconds early: 200 ms of silence, and the sample is not placed yet.
        assertEquals(9600, steering.onMeasure(-10_000 * MS, T0, true));
        assertFalse(steering.aligned());
        assertTrue(steering.measureDue(T0 + MS, false, true));
        assertEquals(9600, steering.onMeasure(-201 * MS, T0 + 200 * MS, true));
        assertFalse(steering.aligned());
        // Within reach: the rest of the silence places it.
        assertEquals(9600, steering.onMeasure(-200 * MS, T0 + 400 * MS, true));
        assertTrue(steering.aligned());
    }

    @Test public void soundFarBehindIsLeftOutInStretchesMeasuredAgainAfterEach() {
        AudioSteering steering = new AudioSteering(48000);
        // Ten seconds late by this measurement: 200 ms are left out, no more, and the sound
        // is not placed yet. The next measurement may say otherwise.
        assertEquals(0, steering.onMeasure(10_000 * MS, T0, true));
        assertFalse(steering.aligned());
        for (int frame = 0; frame < 20; frame++) assertEquals(480, steering.skip(0, 480));
        assertEquals(0, steering.skip(0, 480));
        assertTrue(steering.measureDue(T0 + MS, false, true));
        // The sender has said anew when its samples are due: the sound is 30 ms early.
        assertEquals(1440, steering.onMeasure(-30 * MS, T0 + 200 * MS, true));
        assertTrue(steering.aligned());
        assertEquals(0, steering.skip(0, 480));
    }

    @Test public void aPartOfAFrameAlreadyLeftOutIsNotCountedTwice() {
        AudioSteering steering = new AudioSteering(48000);
        steering.onMeasure(5 * MS, T0, true);
        // 240 frames owed; the chunk already starts at 100.
        assertEquals(340, steering.skip(100, 480));
        assertEquals(0, steering.skip(0, 480));
    }

    @Test public void aSamplePlacedOnAGuessIsPlacedAgainAtTheFirstReportOfTheOutput() {
        AudioSteering steering = new AudioSteering(48000);
        // Placed while the output had reported nothing, on a guess of its latency.
        assertEquals(1200, steering.onMeasure(-25 * MS, T0, false));
        assertEquals(0, steering.onMeasure(-30 * MS, T0 + 250 * MS, false));
        assertEquals(0.995, steering.speed(), 0);
        assertFalse(steering.placedAgain());
        // The output reports: the sound is 30 ms early, which silence removes at once.
        assertEquals(1440, steering.onMeasure(-30 * MS, T0 + 500 * MS, true));
        assertTrue(steering.placedAgain());
        assertTrue(steering.aligned());
        assertEquals(1.0, steering.speed(), 0);
        // Once: the same error later on is a drift, and the speed takes care of it.
        assertEquals(0, steering.onMeasure(-30 * MS, T0 + 1500 * MS, true));
        assertFalse(steering.placedAgain());
        assertEquals(0.995, steering.speed(), 0);
    }

    @Test public void aGuessThatWasCloseIsLeftToTheSpeed() {
        AudioSteering steering = new AudioSteering(48000);
        steering.onMeasure(-25 * MS, T0, false);
        assertEquals(0, steering.onMeasure(8 * MS, T0 + 250 * MS, true));
        assertFalse(steering.placedAgain());
        assertEquals(1.005, steering.speed(), 0);
        assertEquals(0, steering.skip(0, 480));
        // The guess has had its look: a later error of that size is not placed again.
        assertEquals(0, steering.onMeasure(30 * MS, T0 + 1250 * MS, true));
        assertFalse(steering.placedAgain());
    }

    @Test public void aGuessThatMayBeLateIsPlacedAgainOnlyWhenItIsEarly() {
        AudioSteering late = new AudioSteering(48000);
        late.onMeasure(0, T0, false, 400 * MS, true);
        assertEquals(0, late.onMeasure(60 * MS, T0 + 250 * MS, true, 400 * MS, false));
        assertFalse(late.placedAgain());
        assertEquals(1.005, late.speed(), 0);
        AudioSteering early = new AudioSteering(48000);
        early.onMeasure(0, T0, false, 400 * MS, true);
        // 50 ms ahead of its deadline: silence puts it there at once.
        assertEquals(2400, early.onMeasure(-50 * MS, T0 + 250 * MS, true, 400 * MS, false));
        assertTrue(early.placedAgain());
        assertEquals(1.0, early.speed(), 0);
    }

    @Test public void aSmallEarlyHeldGuessIsMadeUpWithoutSilence() {
        AudioSteering steering = new AudioSteering(44100);
        steering.onMeasure(0, T0, false, 400 * MS, true);
        // The output's first report after a resume comes about a second later.
        assertEquals(0, steering.onMeasure(-14 * MS, T0 + 1000 * MS, true,
                400 * MS, false));
        assertFalse(steering.placedAgain());
        assertEquals(0.995, steering.speed(), 0);
        assertEquals(0, steering.skip(0, 352));
    }

    @Test public void aLateHeldGuessStaysWithinSixtyMsWhenSpeedWasRefusedBeforeTheReport() {
        AudioSteering steering = new AudioSteering(44100);
        steering.onMeasure(0, T0, false, 400 * MS, true);
        assertEquals(0, steering.onMeasure(14 * MS, T0 + 250 * MS, false, 400 * MS, true));
        assertEquals(1.005, steering.speed(), 0);
        assertFalse(steering.speedUnavailable());
        assertEquals(0, steering.onMeasure(14 * MS, T0 + 1000 * MS, true, 60 * MS, false));
        assertFalse(steering.placedAgain());
        assertEquals(0, steering.skip(0, 352));
        // The fixed output still realigns once the ordinary tolerance is exceeded.
        steering.onMeasure(61 * MS, T0 + 2000 * MS, true, 60 * MS, false);
        assertTrue(steering.placedAgain());
        assertEquals(352, steering.skip(0, 352));
    }

    @Test public void theToleranceForAnEarlyHeldGuessIsBounded() {
        AudioSteering within = new AudioSteering(44100);
        within.onMeasure(0, T0, false, 400 * MS, true);
        assertEquals(0, within.onMeasure(-30 * MS, T0 + 1000 * MS, true,
                400 * MS, false));
        assertFalse(within.placedAgain());
        AudioSteering beyond = new AudioSteering(44100);
        beyond.onMeasure(0, T0, false, 400 * MS, true);
        assertTrue(beyond.onMeasure(-31 * MS, T0 + 1000 * MS, true,
                400 * MS, false) > 0);
        assertTrue(beyond.placedAgain());
        // A first start, including sound with pictures, keeps the tighter rule.
        AudioSteering first = new AudioSteering(44100);
        first.onMeasure(0, T0, false, 400 * MS, false);
        assertTrue(first.onMeasure(-14 * MS, T0 + 1000 * MS, true,
                400 * MS, false) > 0);
        assertTrue(first.placedAgain());
    }

    @Test public void picturesStartingBeforeTheFirstReportKeepTheTighterPlacement() {
        AudioSteering steering = new AudioSteering(44100);
        steering.onMeasure(0, T0, false, 400 * MS, true);
        // The reserve started alone, but pictures arrived before the first output report.
        assertEquals(617, steering.onMeasure(-14 * MS, T0 + 1000 * MS, true,
                AudioSyncPolicy.RESYNC_ABOVE_NS, false));
        assertTrue(steering.placedAgain());
        assertEquals(1.0, steering.speed(), 0);
    }

    @Test public void aSamplePlacedAgainWithoutAReportIsAGuessOnceMore() {
        AudioSteering steering = new AudioSteering(48000);
        steering.onMeasure(-25 * MS, T0, true);
        // The output ran dry: the sound is far off and realigned on the latency remembered.
        assertEquals(0, steering.onMeasure(150 * MS, T0 + 1000 * MS, false));
        assertTrue(steering.placedAgain());
        // Its next report shows where that put it.
        assertEquals(1440, steering.onMeasure(-30 * MS, T0 + 2000 * MS, true));
        assertTrue(steering.placedAgain());
        assertEquals(1.0, steering.speed(), 0);
    }

    @Test public void aSamplePlacedOnAMeasuredOutputIsNotPlacedAgainForASmallError() {
        AudioSteering steering = new AudioSteering(48000);
        steering.onMeasure(-25 * MS, T0, true);
        assertEquals(0, steering.onMeasure(30 * MS, T0 + 1000 * MS, true));
        assertFalse(steering.placedAgain());
        assertEquals(1.005, steering.speed(), 0);
        assertEquals(0, steering.skip(0, 480));
    }

    @Test public void restartingPlacesTheNextSampleFromScratch() {
        AudioSteering steering = new AudioSteering(48000);
        steering.onMeasure(50 * MS, T0, true);
        steering.onMeasure(20 * MS, T0 + 1000 * MS, true);
        steering.restart();
        assertFalse(steering.aligned());
        assertEquals(1.0, steering.speed(), 0);
        assertEquals(0, steering.skip(0, 480));
        assertTrue(steering.measureDue(T0 + 1001 * MS, false, true));
    }

    @Test public void aPlacedSoundTellsWhileItOwesAWholeFrameToARealignment() {
        AudioSteering steering = new AudioSteering(48000);
        assertFalse(steering.owes(480));
        // 25 ms late: two whole frames of 480 are owed, then half of one.
        steering.onMeasure(25 * MS, T0, true);
        assertTrue(steering.owes(480));
        steering.skip(0, 480);
        assertTrue(steering.owes(480));
        steering.skip(0, 480);
        assertFalse(steering.owes(480));
        assertEquals(240, steering.skip(0, 480));
    }

    @Test public void aSoundStillFarBehindOwesNothingUntilItIsPlaced() {
        AudioSteering steering = new AudioSteering(48000);
        // A second late: a stretch is left out, and the error is measured again on every
        // frame until the sound is placed.
        steering.onMeasure(1000 * MS, T0, true);
        assertFalse(steering.aligned());
        assertFalse(steering.owes(480));
    }
}
