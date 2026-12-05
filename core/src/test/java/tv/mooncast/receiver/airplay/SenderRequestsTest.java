package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

/** The bound every wait for a resource has, whatever its caller asks for. */
public final class SenderRequestsTest {
    @Rule public final Timeout limit = Timeout.seconds(20);

    @Test public void noWaitLastsLongerThanTheLongestWhateverIsAskedFor() throws Exception {
        SenderRequests requests = new SenderRequests(ReceiverLog.NONE, 300);
        // An hour, and a number of milliseconds that no clock counts.
        for (long waitMs : new long[] {3_600_000L, Long.MAX_VALUE}) {
            SenderRequests.Asked asked = requests.open(this, "s",
                    "mlhls://localhost/a1/x.m3u8");
            long before = System.nanoTime();
            try {
                requests.await(asked, waitMs);
                fail("a resource was given");
            } catch (SenderRefusalException silent) {
                assertEquals(SenderRefusalException.Reason.TIMED_OUT, silent.reason());
                assertTrue(silent.getMessage(), silent.getMessage().endsWith("within 300 ms"));
            }
            long waitedMs = (System.nanoTime() - before) / 1_000_000;
            assertTrue("asked for " + waitMs + " ms, waited " + waitedMs + " ms",
                    waitedMs >= 300 && waitedMs < 5_000);
            assertEquals(0, requests.waiting());
        }
    }

    @Test public void aSenderGoneEndsTheWaitsAskedBeforeItWasLookedForAndNoneAskedSince()
            throws Exception {
        SenderRequests requests = new SenderRequests(ReceiverLog.NONE, 300);
        assertEquals(0, requests.lastAsked());
        SenderRequests.Asked before = requests.open(this, "s", "mlhls://localhost/a1/x.m3u8");
        SenderRequests.Asked ofAnother = requests.open(this, "t",
                "mlhls://localhost/a1/x.m3u8");
        // The sender of s is looked for here, and has no channel.
        long lastAsked = requests.lastAsked();
        assertEquals(2, lastAsked);
        // Before its requests are refused it has one again, and is asked on it.
        SenderRequests.Asked since = requests.open(this, "s", "mlhls://localhost/a1/y.m3u8");
        requests.senderGone("s", lastAsked);
        assertEquals(SenderRefusalException.Reason.CHANNEL_CLOSED, refusal(requests, before));
        // What was asked since, and what another sender was asked, wait their time out.
        assertEquals(2, requests.waiting());
        assertEquals(SenderRefusalException.Reason.TIMED_OUT, refusal(requests, since));
        assertEquals(SenderRefusalException.Reason.TIMED_OUT, refusal(requests, ofAnother));
    }

    private static SenderRefusalException.Reason refusal(SenderRequests requests,
            SenderRequests.Asked asked) throws Exception {
        try {
            requests.await(asked, 10_000);
        } catch (SenderRefusalException refused) {
            return refused.reason();
        }
        throw new AssertionError("a resource was given");
    }

    @Test public void theLongestWaitOfAReceiverIsThirtySeconds() {
        assertEquals(30_000, SenderResources.LONGEST_WAIT_MS);
        assertEquals(SenderResources.LONGEST_WAIT_MS,
                new SenderRequests(ReceiverLog.NONE).longestWaitMs());
    }
}
