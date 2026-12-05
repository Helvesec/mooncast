package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.Lifetime.Step;

public class LifetimeTest {
    private static final DeviceKind TV = DeviceKind.TELEVISION;
    private static final DeviceKind HAND = DeviceKind.HANDHELD;
    private static final long MINUTE = Lifetime.LAST_MINUTE_MS;

    private final Lifetime lifetime = new Lifetime();
    /** The clock the looks are told the time on; it starts anywhere. */
    private long now = 7_654_321;

    private Step look(DeviceKind kind, boolean inFront, boolean serves) {
        return lifetime.look(kind, inFront, serves, now);
    }

    // ---- What starts the receiver while the app is closed ----

    @Test public void aTelevisionStartsItsReceiverWithTheDeviceAndAfterAnUpdate() {
        for (StartSignal signal : StartSignal.values()) {
            assertTrue(signal.toString(), Lifetime.startsOn(TV, signal));
        }
    }

    @Test public void aDeviceHeldInHandStartsItNeitherWithTheDeviceNorAfterAnUpdate() {
        for (StartSignal signal : StartSignal.values()) {
            assertFalse(signal.toString(), Lifetime.startsOn(HAND, signal));
        }
    }

    @Test public void theSystemStartsAgainTheServiceOfATelevisionAndOfNoOtherDevice() {
        assertTrue(Lifetime.keptBySystem(TV));
        assertFalse(Lifetime.keptBySystem(HAND));
    }

    @Test public void theReceiverEndsWithTheAppOnADeviceHeldInHandOnly() {
        assertTrue(Lifetime.endsWithApp(HAND));
        assertFalse(Lifetime.endsWithApp(TV));
    }

    // ---- Every combination, at the first look ----

    @Test public void aTelevisionRunsWhateverIsInFrontAndWhoeverIsServed() {
        for (boolean inFront : new boolean[] {true, false}) {
            for (boolean serves : new boolean[] {true, false}) {
                Lifetime fresh = new Lifetime();
                assertSame(Step.RUNS, fresh.look(TV, inFront, serves, now));
                assertEquals(0, fresh.lookAgainMs());
                assertFalse(fresh.inLastMinute());
            }
        }
    }

    @Test public void aDeviceHeldInHandRunsWhileTheAppIsInFront() {
        assertSame(Step.RUNS, look(HAND, true, false));
        assertEquals(0, lifetime.lookAgainMs());
        assertSame(Step.RUNS, new Lifetime().look(HAND, true, true, now));
    }

    @Test public void behindASenderServedItRunsAndLooksAgain() {
        assertSame(Step.SERVES, look(HAND, false, true));
        assertEquals(Lifetime.LOOK_AGAIN_MS, lifetime.lookAgainMs());
        assertFalse(lifetime.inLastMinute());
    }

    @Test public void withNeitherTheLastMinuteBegins() {
        assertSame(Step.LAST_MINUTE, look(HAND, false, false));
        assertEquals(MINUTE, lifetime.lookAgainMs());
        assertTrue(lifetime.inLastMinute());
    }

    // ---- The last minute ----

    @Test public void aTelevisionNeverEndsHoweverLongItsAppIsClosed() {
        look(TV, false, false);
        now += 1000 * MINUTE;
        assertSame(Step.RUNS, look(TV, false, false));
    }

    @Test public void theReceiverEndsAMinuteAfterTheAppWasLeft() {
        look(HAND, true, false);
        now += 10 * MINUTE;
        assertSame(Step.LAST_MINUTE, look(HAND, false, false));
        now += MINUTE;
        assertSame(Step.ENDS, look(HAND, false, false));
        assertEquals(0, lifetime.lookAgainMs());
        assertFalse(lifetime.inLastMinute());
    }

    @Test public void itDoesNotEndAMillisecondEarlier() {
        look(HAND, false, false);
        now += MINUTE - 1;
        assertSame(Step.STILL_LAST_MINUTE, look(HAND, false, false));
        assertEquals(1, lifetime.lookAgainMs());
        now += 1;
        assertSame(Step.ENDS, look(HAND, false, false));
    }

    /** Something else made the service look: the minute is the one that began. */
    @Test public void aLookDuringTheLastMinuteDoesNotStartItAgain() {
        look(HAND, false, false);
        now += 40_000;
        assertSame(Step.STILL_LAST_MINUTE, look(HAND, false, false));
        assertEquals(20_000, lifetime.lookAgainMs());
        now += 20_000;
        assertSame(Step.ENDS, look(HAND, false, false));
    }

    /** The device slept through its timer: the first look after the minute ends it. */
    @Test public void aLookThatComesLateEndsItAtOnce() {
        look(HAND, false, false);
        now += 5 * MINUTE;
        assertSame(Step.ENDS, look(HAND, false, false));
    }

    // ---- Transitions ----

    @Test public void comingBackBeforeTheMinuteIsOverKeepsTheReceiver() {
        look(HAND, false, false);
        now += MINUTE - 1_000;
        assertSame(Step.RUNS, look(HAND, true, false));
        assertFalse(lifetime.inLastMinute());
        now += 10 * MINUTE;
        assertSame(Step.RUNS, look(HAND, true, false));
    }

    @Test public void leavingAgainGivesAWholeMinute() {
        look(HAND, false, false);
        now += MINUTE - 1_000;
        look(HAND, true, false);
        now += 500;
        assertSame(Step.LAST_MINUTE, look(HAND, false, false));
        assertEquals(MINUTE, lifetime.lookAgainMs());
        now += MINUTE - 1;
        assertSame(Step.STILL_LAST_MINUTE, look(HAND, false, false));
        now += 1;
        assertSame(Step.ENDS, look(HAND, false, false));
    }

    /** Music goes on with the display off, for as long as its sender plays. */
    @Test public void aSessionKeepsTheReceiverForAsLongAsItLasts() {
        look(HAND, true, true);
        for (int i = 0; i < 1000; i++) {
            now += Lifetime.LOOK_AGAIN_MS;
            assertSame(Step.SERVES, look(HAND, false, true));
        }
    }

    @Test public void theMinuteRunsFromTheEndOfASessionThatEndsBehind() {
        look(HAND, true, true);
        now += 1_000;
        assertSame(Step.SERVES, look(HAND, false, true));
        now += 30 * MINUTE;
        assertSame(Step.LAST_MINUTE, look(HAND, false, false));
        assertEquals(MINUTE, lifetime.lookAgainMs());
        now += MINUTE - 1;
        assertSame(Step.STILL_LAST_MINUTE, look(HAND, false, false));
        now += 1;
        assertSame(Step.ENDS, look(HAND, false, false));
    }

    @Test public void aSenderThatArrivesDuringTheLastMinuteKeepsTheReceiver() {
        look(HAND, false, false);
        now += MINUTE - 1;
        assertSame(Step.SERVES, look(HAND, false, true));
        assertFalse(lifetime.inLastMinute());
        now += 10 * MINUTE;
        assertSame(Step.SERVES, look(HAND, false, true));
        // And the minute after it is a whole one.
        assertSame(Step.LAST_MINUTE, look(HAND, false, false));
        assertEquals(MINUTE, lifetime.lookAgainMs());
    }

    /** One that connected and left again, without a session, before anything looked. */
    @Test public void aSenderThatCameAndLeftDuringTheLastMinuteStartsItAfresh() {
        look(HAND, false, false);
        now += MINUTE / 3;
        lifetime.onSenderCame();
        assertSame(Step.LAST_MINUTE, look(HAND, false, false));
        assertEquals(MINUTE, lifetime.lookAgainMs());
        now += MINUTE - 1;
        assertSame(Step.STILL_LAST_MINUTE, look(HAND, false, false));
        now += 1;
        assertSame(Step.ENDS, look(HAND, false, false));
    }

    @Test public void aSenderThatCameWhileTheReceiverRunsChangesNothing() {
        look(HAND, true, false);
        lifetime.onSenderCame();
        assertSame(Step.RUNS, look(HAND, true, false));
        assertSame(Step.LAST_MINUTE, look(HAND, false, false));
        now += MINUTE;
        assertSame(Step.ENDS, look(HAND, false, false));
    }

    @Test public void aSessionThatEndsWhileTheAppIsInFrontEndsNothing() {
        look(HAND, true, true);
        now += 10 * MINUTE;
        assertSame(Step.RUNS, look(HAND, true, false));
        now += 10 * MINUTE;
        assertSame(Step.RUNS, look(HAND, true, false));
    }

    /** A bench that imposes the kind of a running receiver, one way and the other. */
    @Test public void aDeviceThatBecomesATelevisionDuringTheLastMinuteRunsOn() {
        look(HAND, false, false);
        now += MINUTE - 1;
        assertSame(Step.RUNS, look(TV, false, false));
        now += 10 * MINUTE;
        assertSame(Step.RUNS, look(TV, false, false));
        // Held in hand again, it is given its whole minute.
        assertSame(Step.LAST_MINUTE, look(HAND, false, false));
        assertEquals(MINUTE, lifetime.lookAgainMs());
    }
}
