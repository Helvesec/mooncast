package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

/** A pause diagnostic names the accepted order of that pause, or no known order. */
public class ResumePauseOrderTest {
    private static final long MS = 1_000_000L;
    private long now = 1_000 * MS;
    private final ResumeGate gate = new ResumeGate(() -> now);

    private void pass(long ms) { now += ms * MS; }

    private long pauseOrder() {
        gate.streamOpened(false, false);
        pass(100);
        gate.ordered(MusicCommand.PAUSE);
        return now;
    }

    @Test public void aFreshOrderBelongsToTheCurrentDelayedPause() {
        for (long delay : new long[] {335, 999}) {
            ResumePauseOrderTest one = new ResumePauseOrderTest();
            long order = one.pauseOrder();
            one.pass(delay);
            one.gate.state(true);
            assertEquals("delay=" + delay, order, one.gate.pauseOrderNs());
        }
    }

    @Test public void theOrderWindowEndsAtOneSecond() {
        for (long delay : new long[] {1000, 1001}) {
            ResumePauseOrderTest one = new ResumePauseOrderTest();
            one.pauseOrder();
            one.pass(delay);
            one.gate.state(true);
            assertEquals("no accepted pause known for delay=" + delay, Long.MIN_VALUE,
                    one.gate.pauseOrderNs());
        }
    }

    @Test public void aPhonePauseCannotReuseAnOrderAlreadyUsedByThePreviousPause() {
        pauseOrder();
        pass(335);
        gate.state(true);
        pass(65);
        gate.ordered(MusicCommand.PLAY);
        pass(50);
        gate.state(false);
        pass(150);
        gate.state(true);
        assertEquals("the phone paused again inside the old order's one-second window",
                Long.MIN_VALUE, gate.pauseOrderNs());
    }

    @Test public void aRepeatedPausedStateDoesNotEraseTheCurrentOrder() {
        long order = pauseOrder();
        pass(335);
        gate.state(true);
        pass(2000);
        gate.state(true);
        assertEquals(order, gate.pauseOrderNs());
    }

    @Test public void aLongPauseKeepsItsOrderWhenPlaybackFinallyResumes() {
        long order = pauseOrder();
        pass(335);
        gate.state(true);
        pass(5000);
        gate.ordered(MusicCommand.PLAY);
        gate.state(false);
        assertEquals(order, gate.pauseOrderNs());
    }

    @Test public void aReopenedStreamStillNamesThePauseItRetained() {
        long order = pauseOrder();
        pass(335);
        gate.state(true);
        pass(5000);
        gate.streamOpened(true, true);
        gate.state(true);
        gate.ordered(MusicCommand.PLAY);
        gate.state(false);
        assertEquals(order, gate.pauseOrderNs());
    }

    @Test public void aStreamWithNoRetainedPauseCannotReuseThePreviousOrder() {
        pauseOrder();
        pass(335);
        gate.state(true);
        pass(100);
        gate.streamOpened(false, false);
        pass(100);
        gate.state(true);
        assertEquals(Long.MIN_VALUE, gate.pauseOrderNs());
    }

    @Test public void aNewAcceptedPauseCanReplaceTheOneAlreadyUsed() {
        pauseOrder();
        pass(335);
        gate.state(true);
        pass(24);
        gate.state(false);
        pass(50);
        gate.ordered(MusicCommand.PAUSE);
        long order = now;
        pass(335);
        gate.state(true);
        assertEquals(order, gate.pauseOrderNs());
    }
}
