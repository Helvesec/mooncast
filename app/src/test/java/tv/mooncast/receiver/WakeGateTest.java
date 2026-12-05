package tv.mooncast.receiver;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class WakeGateTest {
    private static final long HOUR_MS = 3_600_000;

    private final WakeGate gate = new WakeGate();

    @Test public void aDeviceThatWakesAfterASleepIsAnnouncedAgain() {
        gate.onAnnounced(0);
        gate.onSleep();
        assertTrue(gate.onWake(HOUR_MS, true, false));
    }

    @Test public void oneWakeAnnouncesOnce() {
        gate.onAnnounced(0);
        gate.onSleep();
        assertTrue(gate.onWake(HOUR_MS, true, false));
        assertFalse("the display said on again without a sleep in between",
                gate.onWake(HOUR_MS + 1, true, false));
        assertFalse(gate.onWake(2 * HOUR_MS, true, false));
    }

    @Test public void eachSleepIsFollowedByItsOwnAnnouncement() {
        gate.onAnnounced(0);
        gate.onSleep();
        assertTrue(gate.onWake(HOUR_MS, true, false));
        gate.onAnnounced(HOUR_MS);
        gate.onSleep();
        assertTrue(gate.onWake(2 * HOUR_MS, true, false));
    }

    @Test public void aDisplayThatComesOnWithoutHavingSleptAnnouncesNothing() {
        gate.onAnnounced(0);
        assertFalse(gate.onWake(HOUR_MS, true, false));
    }

    /**
     * Often the sender whose screen woke the device: the records would be withdrawn under
     * a sender that found them.
     */
    @Test public void aWakeThatFindsASenderServedAnnouncesNothing() {
        gate.onAnnounced(0);
        gate.onSleep();
        assertFalse(gate.onWake(HOUR_MS, true, true));
    }

    @Test public void theAnnouncementOfThatWakeIsNotMadeUpForOnceTheSenderHasLeft() {
        gate.onAnnounced(0);
        gate.onSleep();
        gate.onWake(HOUR_MS, true, true);
        assertFalse(gate.onWake(HOUR_MS + 60_000, true, false));
    }

    /** The return of the network announces the receiver, and is not doubled here. */
    @Test public void aDeviceThatWakesWithoutANetworkAnnouncesNothing() {
        gate.onAnnounced(0);
        gate.onSleep();
        assertFalse(gate.onWake(HOUR_MS, false, false));
        assertFalse(gate.onWake(HOUR_MS + 5_000, true, false));
    }

    @Test public void aNetworkThatCameBackWithTheWakeAlreadyAnnouncedTheReceiver() {
        gate.onAnnounced(0);
        gate.onSleep();
        gate.onAnnounced(HOUR_MS);
        assertFalse(gate.onWake(HOUR_MS + WakeGate.FRESH_MS - 1, true, false));
    }

    @Test public void anAnnouncementMadeLongBeforeTheWakeDoesNotStandForIt() {
        gate.onAnnounced(0);
        gate.onSleep();
        gate.onAnnounced(HOUR_MS);
        assertTrue(gate.onWake(HOUR_MS + WakeGate.FRESH_MS, true, false));
    }

    /**
     * The system starts the service again while the device sleeps, after it killed its
     * process or as the device starts: the display went off before anyone here could hear
     * it, and the wake that followed announced nothing.
     */
    @Test public void aReceiverStartedWhileTheDisplayIsOffAnnouncesAtTheWakeThatFollows() {
        gate.onWatched(false);
        gate.onAnnounced(0);
        assertTrue(gate.onWake(HOUR_MS, true, false));
        assertFalse(gate.onWake(HOUR_MS + 1, true, false));
    }

    @Test public void aReceiverStartedWhileTheDisplayIsOnTakesNoDisplayOnForAWake() {
        gate.onWatched(true);
        gate.onAnnounced(0);
        assertFalse(gate.onWake(HOUR_MS, true, false));
    }

    /** It announced itself as it started; the wake that comes right after adds nothing. */
    @Test public void aReceiverStartedJustBeforeTheWakeIsNotAnnouncedTwice() {
        gate.onWatched(false);
        gate.onAnnounced(HOUR_MS);
        assertFalse(gate.onWake(HOUR_MS + WakeGate.FRESH_MS - 1, true, false));
    }

    @Test public void aReceiverNeverAnnouncedIsAnnouncedWhateverTheClockSays() {
        gate.onSleep();
        assertTrue(gate.onWake(1, true, false));
    }
}
