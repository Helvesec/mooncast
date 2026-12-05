package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackProgress;

/** A delayed pause answer belongs to its accepted order, not to the subsequent PLAY. */
public class LatePauseGateTest {
    private long now = 10_000_000_000L;
    private final ResumeGate gate = new ResumeGate(() -> now);

    private void pass(int ms) { now += ms * 1_000_000L; }

    private void crossed() { crossed(null); }

    private void crossed(MusicCommand moved) {
        gate.streamOpened(false, false);
        gate.title("A");
        gate.progress(new TrackProgress(60_000, 240_000, now, 100_000, 44_100));
        pass(2000);
        gate.ordered(MusicCommand.PAUSE);
        pass(197);
        gate.ordered(MusicCommand.PLAY);
        if (moved != null) gate.ordered(moved);
        pass(138);
        gate.state(true);
        gate.holds(100_000);
    }

    @Test public void delayedAndDuplicatedPauseAnswersKeepTheAcceptedPlay() {
        crossed();
        assertTrue(gate.resumed());
        assertTrue(gate.opening());
        pass(10);
        gate.state(true);
        assertTrue(gate.resumed());
        assertTrue(gate.opening());
    }

    @Test public void anAcceptedPauseAfterwardsCancelsTheOpening() {
        crossed();
        gate.ordered(MusicCommand.PAUSE);
        assertFalse(gate.resumed());
        assertFalse(gate.opening());
    }

    @Test public void aLaterPhonePauseDoesNotReuseTheOldPlay() {
        crossed();
        gate.state(false);
        pass(50);
        gate.state(true);
        assertFalse(gate.resumed());
        assertFalse(gate.opening());
    }

    @Test public void theOpeningStillExpiresFromTheAcceptedPlay() {
        crossed();
        pass(1400);
        assertFalse(gate.resumed());
        assertFalse(gate.opening());
    }

    @Test public void aMoveBeforeThePauseAnswerCannotResurrectThePlay() {
        for (MusicCommand move : new MusicCommand[] {
                MusicCommand.NEXT, MusicCommand.PREVIOUS, MusicCommand.position(120_000)}) {
            LatePauseGateTest one = new LatePauseGateTest();
            one.crossed(move);
            assertFalse(one.gate.resumed());
            assertFalse(one.gate.opening());
        }
    }

    @Test public void aMoveCancelsTheOpening() {
        crossed();
        gate.ordered(MusicCommand.NEXT);
        assertFalse(gate.opening());
    }
}
