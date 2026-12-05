package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Which failure of a video is waited out, and for how long: the rule, by its clock. */
public class NetworkWaitTest {
    private final NetworkWait wait = new NetworkWait();

    @Test public void aLossOfTheNetworkOfALoadedVideoIsWaitedOut() {
        assertFalse(wait.underway());
        assertTrue(wait.holds(FailureCause.UNREACHABLE, true, 100_000, 100_000));
        assertTrue(wait.underway());
        assertEquals(NetworkWait.LASTS_MS, wait.leftMs(100_000));
    }

    @Test public void nothingButTheNetworkIsWaitedFor() {
        for (FailureCause cause : FailureCause.values()) {
            if (cause == FailureCause.UNREACHABLE) continue;
            assertFalse(cause.name(), wait.holds(cause, true, 0, 0));
            assertFalse(cause.name(), wait.underway());
        }
    }

    /** Before it is loaded a video has its time to load, and that only. */
    @Test public void aVideoThatWasNeverLoadedIsNotWaitedFor() {
        assertFalse(wait.holds(FailureCause.UNREACHABLE, false, 0, 0));
        assertFalse(wait.underway());
    }

    @Test public void theWaitLastsAMinute() {
        assertEquals(60_000, NetworkWait.LASTS_MS);
        assertTrue(wait.holds(FailureCause.UNREACHABLE, true, 5_000, 5_000));
        // Each failure of a load asked again is waited out as the first, within the minute.
        assertTrue(wait.holds(FailureCause.UNREACHABLE, true, 10_000, 10_000));
        assertEquals(55_000, wait.leftMs(10_000));
        assertEquals(5_000, wait.lastedMs(10_000));
        assertTrue(wait.holds(FailureCause.UNREACHABLE, true, 64_999, 64_999));
        assertEquals(1, wait.leftMs(64_999));
        assertFalse(wait.holds(FailureCause.UNREACHABLE, true, 65_000, 65_000));
        assertEquals(0, wait.leftMs(65_000));
        assertEquals(0, wait.leftMs(70_000));
    }

    /**
     * A player asks again by itself before it reports a failure, the picture still and
     * its sender on "loading" all that time: the minute is one of still picture.
     */
    @Test public void theMinuteIsCountedFromTheMomentTheVideoRanOutOfData() {
        assertTrue(wait.holds(FailureCause.UNREACHABLE, true, 118_000, 100_000));
        assertEquals(18_000, wait.lastedMs(118_000));
        assertEquals(42_000, wait.leftMs(118_000));
        // The failures that follow say nothing of where the wait began.
        assertTrue(wait.holds(FailureCause.UNREACHABLE, true, 159_999, 159_999));
        assertFalse(wait.holds(FailureCause.UNREACHABLE, true, 160_000, 160_000));
    }

    /** A minute without data already when the player gives up: nothing is left to wait. */
    @Test public void aVideoWithoutDataForAMinuteAlreadyIsGivenUpAtItsFirstFailure() {
        assertFalse(wait.holds(FailureCause.UNREACHABLE, true, 160_000, 100_000));
        assertEquals(0, wait.leftMs(160_000));
        // And one that says it stopped later than now is counted from now.
        NetworkWait other = new NetworkWait();
        assertTrue(other.holds(FailureCause.UNREACHABLE, true, 5_000, 9_000));
        assertEquals(60_000, other.leftMs(5_000));
    }

    /** The server came back, and says what a minute does not change: no more waiting. */
    @Test public void aFailureOfAnotherKindDuringTheWaitIsNotWaitedOut() {
        assertTrue(wait.holds(FailureCause.UNREACHABLE, true, 0, 0));
        assertFalse(wait.holds(FailureCause.NOT_FOUND, true, 4_000, 4_000));
    }

    @Test public void theNextLossHasAMinuteOfItsOwn() {
        assertTrue(wait.holds(FailureCause.UNREACHABLE, true, 0, 0));
        assertTrue(wait.holds(FailureCause.UNREACHABLE, true, 50_000, 50_000));
        wait.over();
        assertFalse(wait.underway());
        assertEquals(0, wait.leftMs(55_000));
        assertEquals(0, wait.lastedMs(55_000));
        assertTrue(wait.holds(FailureCause.UNREACHABLE, true, 100_000, 100_000));
        assertTrue(wait.holds(FailureCause.UNREACHABLE, true, 159_999, 159_999));
        assertFalse(wait.holds(FailureCause.UNREACHABLE, true, 160_000, 160_000));
    }
}
