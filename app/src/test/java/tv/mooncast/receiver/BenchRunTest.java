package tv.mooncast.receiver;

import static org.junit.Assert.assertSame;

import org.junit.After;
import org.junit.Test;

public class BenchRunTest {
    @After public void forget() {
        BenchRun.keep(BenchOptions.NONE);
    }

    @Test public void aProcessNoBenchAskedAnythingOfRunsUnderNoOption() {
        assertSame(BenchOptions.NONE, BenchRun.options());
    }

    /** The service that starts when the app is opened again finds what the last one was asked. */
    @Test public void whatWasAskedIsKeptForWhoeverAsksNext() throws Exception {
        BenchOptions asked = BenchOptions.NONE.withDeviceKind("handheld");
        BenchRun.keep(asked);
        assertSame(asked, BenchRun.options());
        assertSame(DeviceKind.HANDHELD, BenchRun.options().deviceKind);
    }
}
