package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Where a jump of the viewer goes, at each edge of what there is to move in. */
public class JumpsTest {
    private static final long FILM = 5_400_000;

    @Test public void aJumpGoesTenSecondsBackOrOn() {
        assertEquals(50_000, Jumps.target(false, 60_000, 0, FILM, true));
        assertEquals(70_000, Jumps.target(true, 60_000, 0, FILM, true));
    }

    @Test public void aJumpBackStopsAtTheBeginning() {
        assertEquals(0, Jumps.target(false, 10_000, 0, FILM, true));
        assertEquals(0, Jumps.target(false, 9_999, 0, FILM, true));
        assertEquals(0, Jumps.target(false, 400, 0, FILM, true));
        assertEquals(0, Jumps.target(false, 0, 0, FILM, true));
    }

    /** The video ends by being played to its end, never by a jump. */
    @Test public void aJumpOnStopsOneSecondShortOfTheEnd() {
        assertEquals(FILM - 1_000, Jumps.target(true, FILM - 11_000, 0, FILM, true));
        assertEquals(FILM - 1_000, Jumps.target(true, FILM - 10_999, 0, FILM, true));
        assertEquals(FILM - 1_000, Jumps.target(true, FILM - 5_000, 0, FILM, true));
        assertEquals(FILM - 11_001 + 10_000, Jumps.target(true, FILM - 11_001, 0, FILM, true));
    }

    /** Less than a second to gain is not worth a move. */
    @Test public void aJumpOnFromTheLastTwoSecondsGoesNowhere() {
        assertEquals(FILM - 1_000, Jumps.target(true, FILM - 2_000, 0, FILM, true));
        assertEquals(FILM - 1_999, Jumps.target(true, FILM - 1_999, 0, FILM, true));
        assertEquals(FILM - 1_000, Jumps.target(true, FILM - 1_000, 0, FILM, true));
        assertEquals(FILM - 300, Jumps.target(true, FILM - 300, 0, FILM, true));
        assertEquals(FILM, Jumps.target(true, FILM, 0, FILM, true));
    }

    @Test public void aVideoShorterThanAJumpIsNotLeftByOne() {
        assertEquals(3_000, Jumps.target(true, 500, 0, 4_000, true));
        assertEquals(0, Jumps.target(false, 3_000, 0, 4_000, true));
        // Shorter than what a jump leaves to play: nowhere to go on to.
        assertEquals(200, Jumps.target(true, 200, 0, 800, true));
    }

    /** A stream that keeps 60 s, played 12 s behind what is made: from 600 s to 648 s. */
    @Test public void aJumpBackInAStreamStopsAtTheFirstThingItStillKeeps() {
        assertEquals(630_000, Jumps.target(false, 640_000, 600_000, 648_000, false));
        assertEquals(600_000, Jumps.target(false, 605_000, 600_000, 648_000, false));
        assertEquals(600_000, Jumps.target(false, 600_000, 600_000, 648_000, false));
    }

    @Test public void aJumpOnInAStreamStopsWhereItIsPlayedLive() {
        assertEquals(640_000, Jumps.target(true, 630_000, 600_000, 648_000, false));
        assertEquals(648_000, Jumps.target(true, 641_000, 600_000, 648_000, false));
        assertEquals(648_000, Jumps.target(true, 648_000, 600_000, 648_000, false));
        // A stream played live is some tenths of a second off that place at any time.
        assertEquals(647_400, Jumps.target(true, 647_400, 600_000, 648_000, false));
        // A player that got ahead of that place is not taken back by a jump on.
        assertEquals(649_500, Jumps.target(true, 649_500, 600_000, 648_000, false));
    }

    /**
     * Seen on the bench with a stream that keeps twelve seconds: its player stood half a
     * second before the first thing the stream still kept, playing what it had loaded,
     * and left moved it on by that half second.
     */
    @Test public void aJumpBackNeverMovesAStreamOn() {
        assertEquals(11_500, Jumps.target(false, 11_500, 12_000, 20_000, false));
        assertEquals(520_000, Jumps.target(false, 520_000, 600_000, 648_000, false));
    }

    /** Paused for longer than the stream keeps: what it stood at is gone. */
    @Test public void aStreamPausedForLongJumpsOnToTheFirstThingStillKept() {
        assertEquals(600_000, Jumps.target(true, 520_000, 600_000, 648_000, false));
        assertEquals(605_000, Jumps.target(true, 595_000, 600_000, 648_000, false));
    }

    @Test public void aJumpGoesNowhereWhenThePlayerCannotSayWhereAMoveMayGo() {
        assertEquals(42_000, Jumps.target(true, 42_000, 0, -1, false));
        assertEquals(42_000, Jumps.target(false, 42_000, 0, -1, false));
    }

    /** A touch of the bar goes to that point of the length of the video. */
    @Test public void aTouchOfTheBarGoesToThatPointOfTheLength() {
        assertEquals(2_700_000, Jumps.at(500, 60_000, FILM, 0, FILM));
        assertEquals(0, Jumps.at(0, 60_000, FILM, 0, FILM));
        assertEquals(5_394_600, Jumps.at(999, 60_000, FILM, 0, FILM));
    }

    /** As a jump on, a touch of the end of the bar stops one second short of the end. */
    @Test public void aTouchOfTheEndOfTheBarStopsOneSecondShortOfIt() {
        assertEquals(FILM - 1_000, Jumps.at(1000, 60_000, FILM, 0, FILM));
        // A video shorter than that second: it goes to its beginning.
        assertEquals(0, Jumps.at(1000, 300, 800, 0, 800));
    }

    /** Within what the player says a move may go to, which may end before the length. */
    @Test public void aTouchOfTheBarStaysWithinWhatThePlayerSays() {
        assertEquals(2_999_000, Jumps.at(900, 60_000, FILM, 0, 3_000_000));
        assertEquals(12_000, Jumps.at(0, 60_000, FILM, 12_000, FILM));
    }

    /** Without a length, or a place a move may go to, a touch of the bar goes nowhere. */
    @Test public void aTouchOfTheBarGoesNowhereWithoutALengthOrAPlaceToGo() {
        assertEquals(60_000, Jumps.at(500, 60_000, 0, 600_000, 648_000));
        assertEquals(60_000, Jumps.at(500, 60_000, FILM, 0, -1));
    }
}
