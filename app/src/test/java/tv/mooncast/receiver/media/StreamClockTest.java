package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The position and the length told for a video, from what media3 says of its player. */
public class StreamClockTest {
    @Test public void aFileIsWhereItsPlayerSaysAndAsLongAsItSays() {
        StreamClock clock = new StreamClock();
        assertEquals(0, clock.told(0, 0));
        assertEquals(12_345, clock.told(12_345, 0));
        assertEquals(45_000, StreamClock.length(45_000, false));
        assertEquals(30_000, clock.inWindow(30_000, 0, 45_000));
        // No length known: the position asked for is passed on as it is.
        assertEquals(30_000, clock.inWindow(30_000, 0, 0));
    }

    /** Five pieces of 2 s in the playlist; one leaves it every 2 s. */
    @Test public void aStreamThatPlaysGainsASecondASecondWhileItsWindowMovesOn() {
        StreamClock clock = new StreamClock();
        // What media3 says while the stream plays: the same place in a window that moves.
        assertEquals(4_000, clock.told(4_000, 0));
        assertEquals(5_000, clock.told(5_000, 0));
        assertEquals(6_000, clock.told(4_000, 2_000));
        assertEquals(7_000, clock.told(5_000, 2_000));
        assertEquals(44_500, clock.told(2_500, 42_000));
    }

    @Test public void aStreamThatIsPausedStandsStillWhileMedia3CountsBackwards() {
        StreamClock clock = new StreamClock();
        assertEquals(6_500, clock.told(4_500, 2_000));
        assertEquals(6_500, clock.told(2_500, 4_000));
        assertEquals(6_500, clock.told(-1_500, 8_000));
        assertEquals(6_500, clock.told(-13_500, 20_000));
    }

    @Test public void aStreamStillBeingMadeHasNoLength() {
        assertEquals(0, StreamClock.length(10_000, true));
        assertEquals(0, StreamClock.length(0, true));
        // Once its playlist says it is over it is as long as it is.
        assertEquals(10_000, StreamClock.length(10_000, false));
    }

    @Test public void aPositionAskedForInAStreamIsTakenBackToItsWindowAndKeptWithinIt() {
        StreamClock clock = new StreamClock();
        assertEquals(3_000, clock.inWindow(23_000, 20_000, 10_000));
        // Before what the playlist still holds: its first piece.
        assertEquals(0, clock.inWindow(5_000, 20_000, 10_000));
        // After what is made: the end of the window.
        assertEquals(10_000, clock.inWindow(90_000, 20_000, 10_000));
        // And back: where the player then is, is told as what was asked for.
        assertEquals(23_000, clock.told(3_000, 20_000));
    }

    /**
     * Paused at 17 s for longer than the stream keeps its pieces: media3 starts the
     * stream again, and counts from the start of what it loads then.
     */
    @Test public void aStreamStartedAgainGoesOnFromThePositionItHad() {
        StreamClock clock = new StreamClock();
        assertEquals(17_000, clock.told(3_000, 14_000));
        clock.startsAgain(-27_000, 44_000);
        assertTrue(clock.isLost());
        // Whatever media3 says while it loads the stream again.
        assertEquals(17_000, clock.told(0, 0));
        assertEquals(17_000, clock.told(4_000, 0));

        clock.found(4_000, 0);
        assertFalse(clock.isLost());
        assertEquals(17_000, clock.told(4_000, 0));
        assertEquals(18_000, clock.told(5_000, 0));
        assertEquals(20_000, clock.told(5_000, 2_000));
        // A position asked for afterwards is in the same count.
        assertEquals(3_000, clock.inWindow(18_000, 2_000, 10_000));
    }

    /** What a stream keeps and where it is played live, said as its positions are. */
    @Test public void theEdgesOfWhatAStreamKeepsAreCountedAsItsPositionsAre() {
        StreamClock clock = new StreamClock();
        // A file: from 0 to its end.
        assertEquals(0, clock.counted(0, 0));
        assertEquals(45_000, clock.counted(45_000, 0));
        // A stream whose window of 10 s has moved on by 42 s, played 6 s into it.
        assertEquals(44_500, clock.told(2_500, 42_000));
        assertEquals(42_000, clock.counted(0, 42_000));
        assertEquals(48_000, clock.counted(6_000, 42_000));
        // A move worked out from them is one the window holds.
        assertEquals(0, clock.inWindow(42_000, 42_000, 10_000));
        assertEquals(6_000, clock.inWindow(48_000, 42_000, 10_000));
    }

    @Test public void aStreamStartedAgainHasItsEdgesInTheCountItGoesOnWith() {
        StreamClock clock = new StreamClock();
        assertEquals(17_000, clock.told(3_000, 14_000));
        clock.startsAgain(-27_000, 44_000);
        // No place in the stream: nowhere to move but where it stands.
        assertEquals(17_000, clock.counted(0, 0));
        assertEquals(17_000, clock.counted(9_000, 0));
        clock.found(4_000, 0);
        assertEquals(13_000, clock.counted(0, 0));
        assertEquals(21_000, clock.counted(6_000, 2_000));
        assertEquals(6_000, clock.inWindow(21_000, 2_000, 10_000));
    }

    /**
     * Seen on the bench with a stream of three pieces of 4 s whose server was away for
     * 30 s: media3, told to load again, counted the window it loaded from its own
     * start. The position read by the sender went from 26.906 s to 10.906 s.
     */
    @Test public void aStreamLoadedAgainAfterItsNetworkWasLostNeverGoesBack() {
        StreamClock clock = new StreamClock();
        // 10.9 s into a window that had moved on by 16 s when the player gave up.
        assertEquals(26_906, clock.told(10_906, 16_000));
        assertTrue("it goes to where the stream is now",
                clock.loadsAgain(true, 10_906, 16_000));
        assertTrue(clock.isLost());
        // While it loads, media3 already counts from the start of a window of its own.
        assertEquals(26_906, clock.told(10_906, 0));
        assertEquals(26_906, clock.told(0, 0));
        // Told again two seconds later, the network still away: nothing moves.
        assertTrue(clock.loadsAgain(true, 0, 0));
        assertEquals(26_906, clock.told(0, 0));
        // Ready, at the place the stream is played live in the new window.
        clock.found(1_000, 0);
        assertFalse(clock.isLost());
        assertEquals(26_906, clock.told(1_000, 0));
        assertEquals(27_906, clock.told(2_000, 0));
        assertEquals(31_906, clock.told(2_000, 4_000));
    }

    @Test public void aFileLoadedAgainStaysAtItsPlace() {
        StreamClock clock = new StreamClock();
        assertEquals(19_037, clock.told(19_037, 0));
        assertFalse("it loads from where it stands", clock.loadsAgain(false, 19_037, 0));
        assertFalse(clock.isLost());
        assertEquals(19_037, clock.told(19_037, 0));
        clock.found(19_037, 0);
        assertEquals(19_547, clock.told(19_547, 0));
    }

    @Test public void theLatestPlaceAMoveMayGoToIsTheEndOrWhereAStreamIsPlayedLive() {
        StreamClock clock = new StreamClock();
        assertEquals(45_000, clock.latest(true, 45_000, 0));
        // A stream that keeps from 600 s on, played live 48 s into what it keeps.
        assertEquals(648_000, clock.latest(true, 48_000, 600_000));
        // media3 gives no end and no such place: its "no time" is less than 0.
        assertEquals(-1, clock.latest(true, Long.MIN_VALUE + 1, 0));
        assertEquals(-1, clock.latest(true, -1, 600_000));
    }

    /**
     * Seen on the bench with copies of a clip of 45 s in FLV and in MP4 fragments, which
     * carry no index of the pictures a move may land on: the length was known, right
     * asked for a move from 14.9 s to 24.9 s, and media3 played from 0 s again.
     */
    @Test public void aVideoMedia3DoesNotMoveInHasNoPlaceAMoveMayGoTo() {
        StreamClock clock = new StreamClock();
        assertEquals(-1, clock.latest(false, 45_000, 0));
        assertEquals(-1, clock.latest(false, 48_000, 600_000));
        // Less than the earliest place, which is how a jump knows it goes nowhere.
        assertTrue(clock.latest(false, 45_000, 0) < clock.counted(0, 0));
        assertEquals(14_900, Jumps.target(true, 14_900, clock.counted(0, 0),
                clock.latest(false, 45_000, 0), true));
        assertEquals(14_900, Jumps.target(false, 14_900, clock.counted(0, 0),
                clock.latest(false, 45_000, 0), true));
    }

    @Test public void aPlayerThatIsReadyWithoutHavingStartedAgainChangesNothing() {
        StreamClock clock = new StreamClock();
        clock.found(4_000, 0);
        assertEquals(4_000, clock.told(4_000, 0));
        clock.found(9_000, 6_000);
        assertEquals(15_000, clock.told(9_000, 6_000));
    }
}
