package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PlaybackDelayTest {
    private static final long MS = 1_000_000L;

    @Test public void addsNothingAtFirst() {
        assertEquals(0, new PlaybackDelay().currentNs());
    }

    @Test public void picturesOpenedCountForTheRestOfTheSessionOnly() {
        PlaybackDelay delay = new PlaybackDelay();
        assertFalse(delay.hasPictures());
        delay.picturesOpened();
        assertTrue(delay.hasPictures());
        // A new session starts without any.
        delay.reset();
        assertFalse(delay.hasPictures());
    }

    @Test public void staysAtZeroWhenTheAudioPathFitsInTheMarginOfTheSender() {
        PlaybackDelay delay = new PlaybackDelay();
        // Sound comes 160 ms before its sender time, as a Mac sends it: an output that takes
        // 100 ms, and 40 ms of headroom, fit in that.
        assertFalse(delay.requireForAudio(-160 * MS, 100 * MS));
        assertFalse(delay.requireForAudio(-160 * MS, 120 * MS));
        assertEquals(0, delay.currentNs());
    }

    @Test public void risesToWhatTheAudioOutputNeedsInWholeSteps() {
        PlaybackDelay delay = new PlaybackDelay();
        // -160 + 143 + 40 = 23 ms, rounded up to the next 10 ms.
        assertTrue(delay.requireForAudio(-160 * MS, 143 * MS));
        assertEquals(30 * MS, delay.currentNs());
    }

    @Test public void aSenderThatLeavesNoMarginGetsTheWholeAudioPath() {
        PlaybackDelay delay = new PlaybackDelay();
        // 20 ms to become available + 60 ms of output latency + 40 ms of headroom.
        assertTrue(delay.requireForAudio(20 * MS, 60 * MS));
        assertEquals(120 * MS, delay.currentNs());
    }

    @Test public void tellsWhetherTheAudioPathWouldRaiseItWithoutRaisingIt() {
        PlaybackDelay delay = new PlaybackDelay();
        assertFalse(delay.shortForAudio(-160 * MS, 120 * MS));
        assertTrue(delay.shortForAudio(-160 * MS, 143 * MS));
        assertEquals(0, delay.currentNs());
        delay.requireForAudio(-160 * MS, 143 * MS);
        assertFalse(delay.shortForAudio(-160 * MS, 143 * MS));
        // At its maximum nothing raises it any more.
        delay.requireForAudio(100 * MS, 900 * MS);
        assertFalse(delay.shortForAudio(100 * MS, 2_000 * MS));
    }

    @Test public void neverExceeds400Milliseconds() {
        PlaybackDelay delay = new PlaybackDelay();
        assertTrue(delay.requireForAudio(100 * MS, 900 * MS));
        assertEquals(400 * MS, delay.currentNs());
        assertFalse(delay.requireForAudio(100 * MS, 2_000 * MS));
        assertFalse(delay.requireForVideo(500 * MS));
        assertEquals(400 * MS, delay.currentNs());
    }

    @Test public void isNotLoweredWhenTheNeedShrinks() {
        PlaybackDelay delay = new PlaybackDelay();
        delay.requireForAudio(20 * MS, 200 * MS);
        long raised = delay.currentNs();
        assertEquals(260 * MS, raised);
        assertFalse(delay.requireForAudio(0, 10 * MS));
        assertEquals(raised, delay.currentNs());
    }

    @Test public void picturesThatLeaveTheDecoderLateRaiseItByThatMuchAndSomeRoom() {
        PlaybackDelay delay = new PlaybackDelay();
        // 12 ms late + 20 ms of room = 32 ms, rounded up to the next 10 ms.
        assertTrue(delay.requireForVideo(12 * MS));
        assertEquals(40 * MS, delay.currentNs());
        // Still 5 ms late with that delay: the raise is counted from where the delay is.
        assertTrue(delay.requireForVideo(5 * MS));
        assertEquals(70 * MS, delay.currentNs());
    }

    @Test public void picturesInTimeRaiseNothing() {
        PlaybackDelay delay = new PlaybackDelay();
        assertFalse(delay.requireForVideo(0));
        assertFalse(delay.requireForVideo(-30 * MS));
        assertEquals(0, delay.currentNs());
    }

    @Test public void staysAtZeroWhenThePicturesAreReadyWithinTheMarginOfTheSender() {
        PlaybackDelay delay = new PlaybackDelay();
        // Ready 90 ms before their sender time, as those of a Mac: 33 ms for the display
        // and 20 ms of room fit in that.
        assertFalse(delay.requireForLatePictures(-90 * MS, 33 * MS));
        assertEquals(0, delay.currentNs());
    }

    @Test public void picturesReadyAfterTheirSenderTimeGetThatTimeTheLeadOfTheDisplayAndRoom() {
        PlaybackDelay delay = new PlaybackDelay();
        // 82 ms to be ready + 33 ms for the display + 20 ms of room, to the next 10 ms.
        assertTrue(delay.requireForLatePictures(82 * MS, 33 * MS));
        assertEquals(140 * MS, delay.currentNs());
        // Counted from the sender time, not from where the delay is: nothing is added twice.
        assertFalse(delay.requireForLatePictures(82 * MS, 33 * MS));
        assertEquals(140 * MS, delay.currentNs());
    }

    @Test public void latePicturesNeverTakeItBeyond400Milliseconds() {
        PlaybackDelay delay = new PlaybackDelay();
        // Ready 390 ms after their sender time: with the display and the room, 443 ms.
        assertTrue(delay.requireForLatePictures(390 * MS, 33 * MS));
        assertEquals(400 * MS, delay.currentNs());
        assertFalse(delay.requireForLatePictures(400 * MS, 33 * MS));
        assertEquals(400 * MS, delay.currentNs());
    }

    @Test public void picturesReadyLaterThanAnyDelayReachesRaiseNothing() {
        PlaybackDelay delay = new PlaybackDelay();
        assertFalse(delay.requireForLatePictures(401 * MS, 33 * MS));
        assertFalse(delay.requireForLatePictures(900 * MS, 33 * MS));
        assertEquals(0, delay.currentNs());
        // Those the maximum still shows on time get it.
        assertTrue(delay.requireForLatePictures(400 * MS, 33 * MS));
        assertEquals(400 * MS, delay.currentNs());
    }

    @Test public void soundHandedOverLaterThanAnyDelayReachesRaisesNothing() {
        PlaybackDelay delay = new PlaybackDelay();
        assertFalse(delay.shortForAudio(401 * MS, 60 * MS));
        assertFalse(delay.requireForAudio(401 * MS, 60 * MS));
        assertFalse(delay.requireForAudio(740 * MS, 60 * MS));
        assertEquals(0, delay.currentNs());
        // Sound that comes within the maximum gets it, though its output then takes it
        // past its deadline: it is that much closer to the pictures.
        assertTrue(delay.shortForAudio(380 * MS, 60 * MS));
        assertTrue(delay.requireForAudio(380 * MS, 60 * MS));
        assertEquals(400 * MS, delay.currentNs());
    }

    @Test public void aDecoderLateByMoreThanAnyDelayReachesRaisesNothing() {
        PlaybackDelay delay = new PlaybackDelay();
        delay.requireForLatePictures(250 * MS, 30 * MS);
        assertEquals(300 * MS, delay.currentNs());
        // Out of the decoder 101 ms after a deadline 300 ms from the sender time.
        assertFalse(delay.requireForVideo(101 * MS));
        assertEquals(300 * MS, delay.currentNs());
        assertTrue(delay.requireForVideo(100 * MS));
        assertEquals(400 * MS, delay.currentNs());
    }

    @Test public void aRaiseForThePicturesCoversWhatTheSoundToldItUsuallyNeeds() {
        PlaybackDelay delay = new PlaybackDelay();
        // 42 ms to be handed over + 83 ms of output + 40 ms of room: told, not asked for.
        delay.soundUsuallyNeeds(42 * MS, 83 * MS);
        assertEquals(0, delay.currentNs());
        // The pictures ask for 88 + 33 + 20 ms: one move serves both.
        assertTrue(delay.requireForLatePictures(88 * MS, 33 * MS));
        assertEquals(170 * MS, delay.currentNs());
        assertFalse(delay.shortForAudio(42 * MS, 83 * MS));
    }

    @Test public void aRaiseForTheSoundCoversWhatThePicturesToldTheyUsuallyNeed() {
        PlaybackDelay delay = new PlaybackDelay();
        delay.picturesUsuallyNeed(88 * MS, 33 * MS);
        assertTrue(delay.requireForAudio(-20 * MS, 60 * MS));
        assertEquals(150 * MS, delay.currentNs());
        assertFalse(delay.requireForLatePictures(88 * MS, 33 * MS));
    }

    @Test public void aRaiseForASlowDecoderCoversWhatThePicturesToldTheyUsuallyNeed() {
        PlaybackDelay delay = new PlaybackDelay();
        // Ready 10 ms after their sender time: 10 ms late for the decoder's rule, which
        // asks for 30 ms, and 63 ms short for a display that wants them 33 ms ahead.
        delay.picturesUsuallyNeed(10 * MS, 33 * MS);
        assertTrue(delay.requireForVideo(10 * MS));
        assertEquals(70 * MS, delay.currentNs());
    }

    @Test public void aNeedToldRaisesNothingByItselfAndLowersNoRaise() {
        PlaybackDelay delay = new PlaybackDelay();
        delay.soundUsuallyNeeds(42 * MS, 83 * MS);
        delay.picturesUsuallyNeed(-90 * MS, 33 * MS);
        assertEquals(0, delay.currentNs());
        // Nothing to raise the delay for: what was told does not make a raise.
        assertFalse(delay.requireForLatePictures(-90 * MS, 33 * MS));
        assertFalse(delay.requireForVideo(0));
        assertEquals(0, delay.currentNs());
        // A raise beyond what was told is not brought down to it.
        assertTrue(delay.requireForLatePictures(200 * MS, 33 * MS));
        assertEquals(260 * MS, delay.currentNs());
    }

    @Test public void aNeedToldBeyondTheMaximumTakesARaiseToItAndNoFurther() {
        PlaybackDelay delay = new PlaybackDelay();
        delay.soundUsuallyNeeds(100 * MS, 900 * MS);
        assertTrue(delay.requireForLatePictures(88 * MS, 33 * MS));
        assertEquals(400 * MS, delay.currentNs());
    }

    @Test public void aNeedToldThatNoDelayReachesIsLeftOutOfARaise() {
        PlaybackDelay delay = new PlaybackDelay();
        delay.soundUsuallyNeeds(740 * MS, 60 * MS);
        assertTrue(delay.requireForLatePictures(88 * MS, 33 * MS));
        assertEquals(150 * MS, delay.currentNs());
        PlaybackDelay other = new PlaybackDelay();
        other.picturesUsuallyNeed(900 * MS, 33 * MS);
        assertTrue(other.requireForAudio(-20 * MS, 60 * MS));
        assertEquals(80 * MS, other.currentNs());
    }

    @Test public void aNeedIsCountedOnlyAsLongAsItHolds() {
        PlaybackDelay delay = new PlaybackDelay();
        // The latest word counts.
        delay.soundUsuallyNeeds(42 * MS, 83 * MS);
        delay.soundUsuallyNeeds(-160 * MS, 83 * MS);
        assertTrue(delay.requireForLatePictures(8 * MS, 33 * MS));
        assertEquals(70 * MS, delay.currentNs());
        // A sound that comes another way now has told nothing yet.
        delay.soundUsuallyNeeds(142 * MS, 83 * MS);
        delay.needUnknown(SOUND);
        assertTrue(delay.requireForLatePictures(28 * MS, 33 * MS));
        assertEquals(90 * MS, delay.currentNs());
        // Nor has one whose stream ended.
        delay.soundUsuallyNeeds(142 * MS, 83 * MS);
        delay.left(SOUND);
        assertTrue(delay.requireForLatePictures(48 * MS, 33 * MS));
        assertEquals(110 * MS, delay.currentNs());
        // Nor the media of the session before.
        delay.soundUsuallyNeeds(142 * MS, 83 * MS);
        delay.picturesUsuallyNeed(200 * MS, 33 * MS);
        delay.reset();
        assertTrue(delay.requireForVideo(10 * MS));
        assertEquals(30 * MS, delay.currentNs());
    }

    @Test public void resetReturnsToNoDelay() {
        PlaybackDelay delay = new PlaybackDelay();
        delay.requireForAudio(50 * MS, 250 * MS);
        delay.reset();
        assertEquals(0, delay.currentNs());
    }

    private static final long T0 = 12_000 * MS;
    private static final PlaybackDelay.Medium PICTURES = PlaybackDelay.Medium.PICTURES;
    private static final PlaybackDelay.Medium SOUND = PlaybackDelay.Medium.SOUND;

    /** A delay raised to 140 ms for pictures that came late. */
    private static PlaybackDelay raisedForPictures() {
        PlaybackDelay delay = new PlaybackDelay();
        delay.requireForLatePictures(90 * MS, 30 * MS);
        assertEquals(140 * MS, delay.currentNs());
        return delay;
    }

    @Test public void aMediumHasRoomToSpareWhenAStepLowerLeavesIt20MillisecondsMore() {
        PlaybackDelay delay = raisedForPictures();
        assertTrue(delay.hasRoomToSpare(-40 * MS));
        assertTrue(delay.hasRoomToSpare(110 * MS));
        assertFalse(delay.hasRoomToSpare(111 * MS));
        // Nothing can be taken back from no delay.
        assertFalse(new PlaybackDelay().hasRoomToSpare(-200 * MS));
    }

    @Test public void theOnlyMediumOfASessionTakesAStepBackWhenItNeedsLess() {
        PlaybackDelay delay = raisedForPictures();
        assertTrue(delay.giveBack(PICTURES, 100 * MS, T0));
        assertEquals(130 * MS, delay.currentNs());
    }

    @Test public void noStepIsTakenBackToLessThanTheMediumNeedsWithRoom() {
        PlaybackDelay delay = raisedForPictures();
        assertFalse(delay.giveBack(PICTURES, 111 * MS, T0));
        assertEquals(140 * MS, delay.currentNs());
    }

    @Test public void stepsTakenBackAreFourSecondsApart() {
        PlaybackDelay delay = raisedForPictures();
        assertTrue(delay.giveBack(PICTURES, 0, T0));
        assertFalse(delay.giveBack(PICTURES, 0, T0 + 3_999 * MS));
        assertEquals(130 * MS, delay.currentNs());
        assertTrue(delay.giveBack(PICTURES, 0, T0 + 4_000 * MS));
        assertEquals(120 * MS, delay.currentNs());
    }

    @Test public void theMediumTheDelayWasRaisedForKeepsItUntilItGivesItBackItself() {
        PlaybackDelay delay = raisedForPictures();
        // The sound has room, but the delay was raised for the pictures.
        assertFalse(delay.giveBack(SOUND, -40 * MS, T0));
        assertEquals(140 * MS, delay.currentNs());
        // Once the pictures need less too, the next to speak takes the step.
        assertTrue(delay.giveBack(PICTURES, 60 * MS, T0 + MS));
        assertEquals(130 * MS, delay.currentNs());
    }

    @Test public void noStepIsTakenBackWhileTheOtherMediumHasNoRoom() {
        PlaybackDelay delay = raisedForPictures();
        delay.keep(SOUND);
        assertFalse(delay.giveBack(PICTURES, 0, T0));
        // The sound could do with 20 ms less: less than a step and the room it must keep.
        assertFalse(delay.giveBack(SOUND, 120 * MS, T0));
        assertFalse(delay.giveBack(PICTURES, 0, T0));
        assertEquals(140 * MS, delay.currentNs());
        // With 30 ms less it can, and the pictures had said so of themselves already.
        assertTrue(delay.giveBack(SOUND, 110 * MS, T0));
        assertEquals(130 * MS, delay.currentNs());
        // What the sound told holds: 110 ms and room no longer fit under a second step.
        assertFalse(delay.giveBack(PICTURES, 0, T0 + 10_000 * MS));
        assertEquals(130 * MS, delay.currentNs());
    }

    @Test public void aMediumWhoseStreamEndedHoldsNothingBack() {
        PlaybackDelay delay = raisedForPictures();
        delay.keep(SOUND);
        assertFalse(delay.giveBack(PICTURES, 0, T0));
        delay.left(SOUND);
        assertTrue(delay.giveBack(PICTURES, 0, T0));
        // Nor do pictures that are no longer there keep what was raised for them.
        PlaybackDelay other = raisedForPictures();
        other.left(PICTURES);
        assertTrue(other.giveBack(SOUND, -40 * MS, T0));
    }

    @Test public void aRaiseForTheSoundMakesTheSoundKeepTheDelay() {
        PlaybackDelay delay = new PlaybackDelay();
        delay.requireForAudio(20 * MS, 60 * MS);
        assertEquals(120 * MS, delay.currentNs());
        assertFalse(delay.giveBack(PICTURES, -40 * MS, T0));
        assertEquals(120 * MS, delay.currentNs());
    }

    @Test public void aRaiseAfterAStepTakenBackDoublesThePatience() {
        PlaybackDelay delay = raisedForPictures();
        assertEquals(1, delay.patience());
        // A raise on a raise: nothing was taken back too soon.
        delay.requireForLatePictures(100 * MS, 30 * MS);
        assertEquals(1, delay.patience());
        assertTrue(delay.giveBack(PICTURES, 0, T0));
        assertTrue(delay.giveBack(PICTURES, 0, T0 + 4_000 * MS));
        // Steps taken back change nothing by themselves, nor does a need already covered.
        assertEquals(1, delay.patience());
        assertFalse(delay.requireForLatePictures(50 * MS, 30 * MS));
        assertEquals(1, delay.patience());
        // The delay is needed again, whichever medium asks: it was taken back too soon.
        assertTrue(delay.requireForAudio(60 * MS, 60 * MS));
        assertEquals(2, delay.patience());
        // Once for the steps taken back, however many they were.
        assertTrue(delay.requireForLatePictures(150 * MS, 30 * MS));
        assertEquals(2, delay.patience());
        assertFalse(delay.giveBack(PICTURES, 0, T0 + 8_000 * MS));
        assertTrue(delay.giveBack(SOUND, 0, T0 + 8_000 * MS));
        assertTrue(delay.requireForLatePictures(170 * MS, 30 * MS));
        assertEquals(4, delay.patience());
    }

    @Test public void thePatienceStopsGrowingAtItsMaximum() {
        PlaybackDelay delay = raisedForPictures();
        for (int i = 0; i < 20; i++) {
            assertTrue(delay.giveBack(PICTURES, 0, T0 + i * 4_000 * MS));
            assertTrue(delay.requireForLatePictures(90 * MS, 30 * MS));
        }
        assertEquals(PlaybackDelay.MAXIMUM_PATIENCE, delay.patience());
    }

    @Test public void aNewSessionStartsWithThePatienceOfTheFirst() {
        PlaybackDelay delay = raisedForPictures();
        assertTrue(delay.giveBack(PICTURES, 0, T0));
        assertTrue(delay.requireForLatePictures(90 * MS, 30 * MS));
        assertEquals(2, delay.patience());
        assertTrue(delay.giveBack(PICTURES, 0, T0 + 4_000 * MS));
        delay.reset();
        assertEquals(1, delay.patience());
        // Nor does the step of the session before count against the first raise of this one.
        delay.requireForLatePictures(90 * MS, 30 * MS);
        assertEquals(1, delay.patience());
    }

    @Test public void aNewSessionForgetsWhatTheMediaToldAndWhenAStepWasTaken() {
        PlaybackDelay delay = raisedForPictures();
        assertTrue(delay.giveBack(PICTURES, 0, T0));
        delay.keep(SOUND);
        delay.reset();
        delay.requireForLatePictures(90 * MS, 30 * MS);
        assertEquals(140 * MS, delay.currentNs());
        // The sound of the session before said to keep, and a step was taken at T0: neither
        // holds for this one, which has pictures only.
        assertTrue(delay.giveBack(PICTURES, 0, T0 + MS));
        assertEquals(130 * MS, delay.currentNs());
    }
}
