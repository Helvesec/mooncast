package tv.mooncast.receiver;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.DacpDiscovery;

public class AndroidDacpDeadlineTest {
    @Test public void noServiceSeenInTenSecondsKeepsItsOwnDiagnosis() {
        AndroidDacpQueueTest.Fixture f = new AndroidDacpQueueTest.Fixture();
        AndroidDacpQueueTest.Search search = f.search("A1");
        f.loop.to(10_000);
        assertEquals(List.of(DacpDiscovery.Failure.NOT_SEEN), search.failures);
    }

    @Test public void aServiceSeenButStillResolvingIsNotReportedAsUnseen() {
        AndroidDacpQueueTest.Fixture f = new AndroidDacpQueueTest.Fixture();
        AndroidDacpQueueTest.Search search = f.search("A1");
        f.loop.to(400);
        f.found(search);
        f.loop.to(9_999);
        assertTrue(search.failures.isEmpty());
        f.loop.to(10_000);
        assertEquals(List.of(DacpDiscovery.Failure.RESOLUTION_FAILED), search.failures);
        assertTrue(f.loop.timers.isEmpty());
    }

    @Test public void aServiceWaitingForAndroidsResolverHasBeenSeenToo() {
        AndroidDacpQueueTest.Fixture f = new AndroidDacpQueueTest.Fixture();
        AndroidDacpQueueTest.Search first = f.search("A1");
        AndroidDacpQueueTest.Search second = f.search("B2");
        f.found(first);
        f.found(second);
        assertEquals(1, f.backend.resolutions.size());
        f.loop.to(10_000);
        assertEquals(List.of(DacpDiscovery.Failure.RESOLUTION_FAILED), first.failures);
        assertEquals(List.of(DacpDiscovery.Failure.RESOLUTION_FAILED), second.failures);
        assertTrue(f.loop.timers.isEmpty());
    }
}
