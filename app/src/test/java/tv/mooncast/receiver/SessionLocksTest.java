package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;

public class SessionLocksTest {
    /** A lock as the system keeps one that has no count: held or not. */
    private static final class FakeLock implements SessionLocks.Lock {
        final String name;
        boolean held;
        boolean refuses;
        int takes;
        int returns;

        FakeLock(String name) {
            this.name = name;
        }

        @Override public String name() { return name; }

        @Override public void take() {
            if (refuses) throw new SecurityException("not allowed");
            takes++;
            held = true;
        }

        @Override public void giveBack() {
            returns++;
            held = false;
        }
    }

    private static final class NotingLog implements ReceiverLog {
        final List<String> lines = new ArrayList<>();

        @Override public void info(String message) { lines.add(message); }

        @Override public void warn(String message, Throwable cause) { lines.add(message); }
    }

    private final FakeLock wifi = new FakeLock("Wi-Fi low latency");
    private final FakeLock awake = new FakeLock("processor awake");
    private final NotingLog log = new NotingLog();
    private final SessionLocks locks = new SessionLocks(Arrays.asList(wifi, awake), log);

    private void assertHeld(int takes) {
        assertTrue(locks.held());
        assertTrue(wifi.held && awake.held);
        assertEquals("the Wi-Fi lock was taken", takes, wifi.takes);
        assertEquals("the lock of the processor was taken", takes, awake.takes);
    }

    private void assertAtRest(int returns) {
        assertFalse(locks.held());
        assertFalse(wifi.held || awake.held);
        assertEquals("the Wi-Fi lock was given back", returns, wifi.returns);
        assertEquals("the lock of the processor was given back", returns, awake.returns);
    }

    @Test public void aReceiverThatWaitsForASenderHoldsNothing() {
        assertAtRest(0);
        assertEquals(0, wifi.takes + awake.takes);
    }

    @Test public void aSessionHoldsBothLocksFromItsOpeningToItsEnd() {
        locks.onSession(true);
        assertHeld(1);
        locks.onSession(false);
        assertAtRest(1);
    }

    /** A sender that vanished, or one that left: the service hears the same end. */
    @Test public void anEndToldTwiceGivesBackOnce() {
        locks.onSession(true);
        locks.onSession(false);
        locks.onSession(false);
        assertAtRest(1);
    }

    @Test public void twoSessionsThatFollowEachOtherTakeTheLocksOnceEach() {
        locks.onSession(true);
        locks.onSession(false);
        locks.onSession(true);
        assertHeld(2);
        locks.onSession(false);
        assertAtRest(2);
    }

    /**
     * The end of the first is not told when another sender takes its place: the locks it
     * had serve the second, and the one end that follows gives them back.
     */
    @Test public void aSenderThatTakesOverKeepsTheLocksOfTheOneBefore() {
        locks.onSession(true);
        locks.onSession(true);
        assertHeld(1);
        locks.onSession(false);
        assertAtRest(1);
    }

    @Test public void aVideoOrAPhotoHandedOverHoldsTheLocksWhileItIsShown() {
        locks.onMedia(true);
        assertHeld(1);
        // A photo replaced by a video, a video by the next: still shown.
        locks.onMedia(true);
        assertHeld(1);
        locks.onMedia(false);
        assertAtRest(1);
    }

    /** Music under a photo, or the session Safari keeps beside the video it handed over. */
    @Test public void whatOverlapsHoldsTheLocksOnceAndUntilTheLastOfItEnds() {
        locks.onSession(true);
        locks.onMedia(true);
        assertHeld(1);
        locks.onSession(false);
        assertHeld(1);
        locks.onMedia(false);
        assertAtRest(1);

        locks.onMedia(true);
        locks.onSession(true);
        locks.onMedia(false);
        assertHeld(2);
        locks.onSession(false);
        assertAtRest(2);
    }

    @Test public void aServiceThatStopsGivesBackWhatASessionHeld() {
        locks.onSession(true);
        locks.onMedia(true);
        locks.close();
        assertAtRest(1);
    }

    /** What the receiver core reports while it closes reaches a service that is gone. */
    @Test public void nothingIsTakenOnceTheServiceStopped() {
        locks.close();
        locks.onSession(true);
        locks.onMedia(true);
        assertAtRest(0);
        assertEquals(0, wifi.takes + awake.takes);
        locks.onSession(false);
        locks.onMedia(false);
        locks.close();
        assertAtRest(0);
    }

    /** A device whose system refuses one lock is served with the other. */
    @Test public void aLockTheSystemRefusesIsNotGivenBackAndDoesNotCostTheOther() {
        wifi.refuses = true;
        locks.onSession(true);
        assertTrue(awake.held);
        assertFalse(wifi.held);
        locks.onSession(false);
        assertEquals(0, wifi.returns);
        assertEquals(1, awake.returns);
        // And it is asked for again by the next session: what refused may pass.
        wifi.refuses = false;
        locks.onSession(true);
        assertTrue(wifi.held && awake.held);
        locks.onSession(false);
        assertFalse(wifi.held || awake.held);
        assertEquals(1, wifi.returns);
        assertEquals(2, awake.returns);
    }

    @Test public void theLogSaysWhenTheLocksAreTakenAndGivenBack() {
        locks.onSession(true);
        locks.onMedia(true);
        locks.onSession(false);
        locks.onMedia(false);
        assertEquals(Arrays.asList(
                "Session locks taken: Wi-Fi low latency, processor awake",
                "Session locks given back: Wi-Fi low latency, processor awake"), log.lines);
    }

    @Test public void aDeviceWithoutAnyLockSaysNothing() {
        SessionLocks none = new SessionLocks(new ArrayList<>(), log);
        none.onSession(true);
        assertTrue(none.held());
        none.onSession(false);
        assertEquals(0, log.lines.size());
    }
}
