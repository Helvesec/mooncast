package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackProgress;

/** A reopened player's first clock cannot retract music already released on an accepted PLAY. */
public class ResumeReleasedPlaceTest {
    private static final long MS = 1_000_000L;
    private static final int RATE = 44_100;
    private long now = 1_000 * MS;
    private long stream = 1_000_000;
    private long end;
    private long from;
    private final ResumeGate gate = new ResumeGate(() -> now);

    private static long samples(long millis) { return millis * RATE / 1000; }

    private void pass(long millis) {
        now += millis * MS;
        stream += samples(millis);
        gate.received(stream + samples(1_750));
    }

    private void tell(long position, long length, long sample) {
        gate.progress(new TrackProgress(position, length, now, sample, RATE));
    }

    private void held(boolean reopen) {
        gate.streamOpened(false, false);
        gate.title("A");
        tell(60_000, 240_000, stream);
        // A first ordinary pause calibrates the old stream.
        gate.state(true);
        pass(1_000);
        gate.state(false);
        tell(60_000, 240_000, stream);
        pass(5_000);
        gate.state(true);
        gate.holds(stream);
        end = stream + samples(1_750);
        pass(2_050);
        gate.ordered(MusicCommand.PLAY);
        if (reopen) {
            pass(33);
            gate.streamOpened(false, true);
            from = 5_000_000;
        } else {
            gate.state(false);
            from = end + samples(2_050);
        }
    }

    private void release() {
        assertEquals(ResumeGate.Answer.PLAY, gate.ask(end, from));
        gate.released();
    }

    @Test public void noisyFirstPlaceDoesNotInterruptAReopenedResume() {
        for (long error : new long[] {-2_200, -901, 901, 1_876, 2_200}) {
            ResumeReleasedPlaceTest one = new ResumeReleasedPlaceTest();
            one.held(true);
            one.release();
            one.pass(1_055);
            one.tell(66_750 + error, 240_000, one.from);
            one.pass(8);
            one.gate.title("A");
            one.gate.state(false);
            assertFalse("clock error " + error + " ms", one.gate.contrary());
            assertFalse(one.gate.awaitingNewPlace());
        }
    }

    @Test public void aLargerFirstDisplacementStillWithdrawsTheHeldMusic() {
        for (long error : new long[] {-2_500, -2_201, 2_201, 2_500, 120_000}) {
            ResumeReleasedPlaceTest one = new ResumeReleasedPlaceTest();
            one.held(true);
            one.release();
            one.tell(66_750 + error, 240_000, one.from);
            assertTrue("clock error " + error + " ms", one.gate.contrary());
        }
    }

    @Test public void noisyPositionIsNotMadeTheReferenceOfTheNextPause() {
        held(true);
        release();
        tell(68_626, 240_000, from);
        gate.state(false);
        gate.over();
        pass(1_000);
        gate.state(true);
        assertEquals(Long.MIN_VALUE, gate.holdFrom());
    }

    @Test public void anotherFirstTitleStillWithdrawsTheHeldMusic() {
        held(true);
        release();
        pass(1_055);
        tell(68_626, 240_000, from);
        pass(8);
        gate.title("B");
        assertTrue(gate.contrary());
    }

    @Test public void anotherLengthStillWithdrawsTheHeldMusic() {
        held(true);
        release();
        tell(66_750, 242_000, from);
        assertTrue(gate.contrary());
    }

    @Test public void aKnownContraryPlaceBeforeReleaseStillRefuses() {
        held(true);
        tell(69_250, 240_000, from);
        assertEquals(ResumeGate.Answer.REFUSE, gate.ask(end, from));
    }

    @Test public void anOpenStreamKeepsItsPositionChecks() {
        held(false);
        release();
        tell(69_250, 240_000, from);
        assertTrue(gate.contrary());
    }

    @Test public void anAcceptedMoveStillPreventsRelease() {
        held(true);
        gate.ordered(MusicCommand.position(120_000));
        assertEquals(ResumeGate.Answer.REFUSE, gate.ask(end, from));
    }
}
