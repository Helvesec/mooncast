package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackProgress;

/** An unchanged sender clock is not evidence that already heard music moved backwards. */
public class ResumeRepeatedPlaceTest {
    private static final long MS = 1_000_000L;
    private static final int RATE = 44_100;
    private long now = 1_000 * MS;
    private long stream = 1_000_000;
    private long end;
    private final ResumeGate gate = new ResumeGate(() -> now);

    private static long samples(long millis) { return millis * RATE / 1000; }

    private void pass(long millis) {
        now += millis * MS;
        stream += samples(millis);
        gate.received(stream + samples(1_750));
    }

    private void tell(long position, long length) {
        gate.progress(new TrackProgress(position, length, now, stream, RATE));
    }

    private void held(long heardMillis) {
        gate.streamOpened(false, false);
        gate.title("A");
        tell(60_000, 240_000);
        gate.state(true);
        pass(1_000);
        gate.state(false);
        tell(60_000, 240_000);
        pass(heardMillis);
        gate.state(true);
        gate.holds(stream);
        end = stream + samples(1_750);
        pass(1_000);
        gate.state(false);
    }

    private ResumeGate.Answer ask() { return gate.ask(end, end + samples(1_000)); }

    @Test public void repeatedPlaceNeedsTheAcceptedOrderAndDoesNotRefuseIt() {
        for (long difference : new long[] {-50, 0, 5, 50}) {
            ResumeRepeatedPlaceTest one = new ResumeRepeatedPlaceTest();
            one.held(1_200);
            one.tell(60_000 + difference, 240_000);
            assertEquals("a repeated clock does not authorize sound", ResumeGate.Answer.WAIT,
                    one.ask());
            one.gate.ordered(MusicCommand.PLAY);
            assertEquals("repeated position within " + difference + " ms",
                    ResumeGate.Answer.PLAY, one.ask());
            assertNull(one.gate.refusal());
            one.gate.released();
            assertFalse(one.gate.contrary());
        }
    }

    @Test public void aRepeatedClockCannotReplaceTheReferenceForTheFollowingPause() {
        held(1_200);
        tell(60_005, 240_000);
        gate.ordered(MusicCommand.PLAY);
        assertEquals(ResumeGate.Answer.PLAY, ask());
        gate.released();
        gate.over();
        pass(1_000);
        gate.state(true);
        assertEquals("no artificial seek was recorded", Long.MIN_VALUE, gate.holdFrom());
        gate.holds(stream);
        end = stream + samples(1_750);
        pass(1_000);
        gate.state(false);
        tell(62_200, 240_000);
        assertEquals("a genuine fresh place follows the provisional one",
                ResumeGate.Answer.PLAY, ask());
    }

    @Test public void anotherTitleAtTheRepeatedPositionStillRefuses() {
        held(1_200);
        gate.title("B");
        tell(60_005, 240_000);
        gate.ordered(MusicCommand.PLAY);
        assertEquals(ResumeGate.Answer.REFUSE, ask());
    }

    @Test public void anotherLengthAtTheRepeatedPositionStillRefuses() {
        held(1_200);
        tell(60_005, 242_000);
        gate.ordered(MusicCommand.PLAY);
        assertEquals(ResumeGate.Answer.REFUSE, ask());
    }

    @Test public void aPositionFiftyOneMillisAwayIsNewEvidence() {
        held(1_200);
        tell(60_051, 240_000);
        gate.ordered(MusicCommand.PLAY);
        assertEquals(ResumeGate.Answer.REFUSE, ask());
    }

    @Test public void lessThanThreeHundredMillisPlayedIsNotAStaleClock() {
        held(299);
        tell(60_000, 240_000);
        // This nearby place can authorize a phone resume by itself.
        assertEquals(ResumeGate.Answer.PLAY, ask());
    }

    @Test public void aRepeatedPlaceWithinTheClockUncertaintyStillAuthorizesAPhoneResume() {
        for (long played : new long[] {300, 899, 900}) {
            ResumeRepeatedPlaceTest one = new ResumeRepeatedPlaceTest();
            one.held(played);
            one.tell(60_000, 240_000);
            assertEquals("phone resume after " + played + " ms played",
                    ResumeGate.Answer.PLAY, one.ask());
            assertNull(one.gate.refusal());
        }
    }

    @Test public void aRepeatedPlaceJustBeyondTheUncertaintyStillWaitsForAnOrder() {
        held(900);
        // A one millisecond clock difference makes the offset exactly 901 ms.
        tell(59_999, 240_000);
        assertEquals(ResumeGate.Answer.WAIT, ask());
        gate.ordered(MusicCommand.PLAY);
        assertEquals(ResumeGate.Answer.PLAY, ask());
    }

    @Test public void aPhoneResumeCanPauseAgainBeforeTheHeldMusicWasReleased() {
        held(500);
        tell(60_005, 240_000);
        assertEquals(ResumeGate.Answer.PLAY, ask());
        gate.state(true);
        assertTrue("the compatible repeated place still joins the two retained portions",
                gate.together(end, end + samples(1_000)));
    }

    @Test public void aRepauseDoesNotJoinAnUnconfirmedRepeatedPlaceBeyondTheUncertainty() {
        held(1_200);
        tell(60_005, 240_000);
        gate.state(true);
        assertFalse(gate.together(end, end + samples(1_000)));
    }

    @Test public void aDirectRepauseJoinsWithoutFirstAskingToRelease() {
        held(500);
        tell(60_005, 240_000);
        gate.state(true);
        assertEquals("no accepted TV order", Long.MIN_VALUE, gate.playOrderNs());
        assertTrue("a compatible repeated place joins before any release decision",
                gate.together(end, end + samples(1_000)));
    }

    private void unsettledHeld() {
        gate.streamOpened(false, false);
        gate.title("A");
        tell(60_000, 240_000);
        // No earlier pause has calibrated the initial player clock.
        pass(2_200);
        gate.state(true);
        gate.holds(stream);
        end = stream + samples(1_750);
        pass(1_000);
        gate.state(false);
    }

    @Test public void aPhoneResumeAcceptsTheUnsettledClockAtMinusTwentyTwoHundredMillis() {
        unsettledHeld();
        tell(60_000, 240_000);
        assertEquals("no accepted TV order", Long.MIN_VALUE, gate.playOrderNs());
        assertEquals(ResumeGate.Answer.PLAY, ask());
        assertEquals("places -2200 ms apart", gate.told());
        assertNull(gate.refusal());
    }

    @Test public void aPhoneResumeWaitsOneMillisecondBeyondTheUnsettledClockBoundary() {
        unsettledHeld();
        // Use the reported position, avoiding millisecond truncation in RTP conversion.
        tell(59_999, 240_000);
        assertEquals("no accepted TV order", Long.MIN_VALUE, gate.playOrderNs());
        assertEquals(ResumeGate.Answer.WAIT, ask());
        assertEquals("places -2201 ms apart", gate.told());
        assertNull(gate.refusal());
    }
}
