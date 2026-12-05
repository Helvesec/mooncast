package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.ClosedStart.Outcome;
import tv.mooncast.receiver.airplay.ReceiverLog;

/** What a broadcast of the system starts while the app is closed. */
public class ClosedStartTest {
    private static final String BOOT = "android.intent.action.BOOT_COMPLETED";
    private static final String UPDATE = "android.intent.action.MY_PACKAGE_REPLACED";

    /** A device, what its system answers and what was asked of it. */
    private static final class Asked implements ClosedStart.Device {
        final DeviceKind kind;
        /** What the system answers a start with, when it refuses. */
        RuntimeException refusal;
        int kindRead;
        int starts;
        int refusalsKept;

        Asked(DeviceKind kind) {
            this.kind = kind;
        }

        @Override public DeviceKind kind() {
            kindRead++;
            return kind;
        }

        @Override public void startService() {
            starts++;
            if (refusal != null) throw refusal;
        }

        @Override public void keepRefusal() {
            refusalsKept++;
        }
    }

    private final Asked television = new Asked(DeviceKind.TELEVISION);
    private final Asked handheld = new Asked(DeviceKind.HANDHELD);
    private final List<String> said = new ArrayList<>();
    private final List<Throwable> causes = new ArrayList<>();
    private final ReceiverLog log = new ReceiverLog() {
        @Override public void info(String message) {
            said.add(message);
        }

        @Override public void warn(String message, Throwable cause) {
            said.add(message);
            causes.add(cause);
        }
    };

    @Test public void aTelevisionThatHasStartedStartsItsReceiver() {
        assertSame(Outcome.STARTED, ClosedStart.on(BOOT, television, log));

        assertEquals(1, television.starts);
        assertEquals(List.of("Starting the receiver: the system says that the device has"
                + " started"), said);
    }

    /**
     * The receiver used to start on the boot alone: after an update the service stayed
     * gone until somebody opened the app, and no test said so.
     */
    @Test public void aTelevisionWhoseAppWasUpdatedStartsItsReceiver() {
        assertSame(Outcome.STARTED, ClosedStart.on(UPDATE, television, log));

        assertEquals(1, television.starts);
        assertEquals(0, television.refusalsKept);
        assertEquals(List.of("Starting the receiver: the app was updated"), said);
    }

    @Test public void everySignalStartsTheReceiverOfATelevisionOnce() {
        for (StartSignal signal : StartSignal.values()) {
            Asked device = new Asked(DeviceKind.TELEVISION);
            assertSame(signal.toString(), Outcome.STARTED,
                    ClosedStart.on(signal.action, device, log));
            assertEquals(signal.toString(), 1, device.starts);
        }
    }

    @Test public void whatIsNoSignalStartsNothingAndSaysNothing() {
        String[] others = {"android.intent.action.PACKAGE_REPLACED",
                "android.intent.action.LOCKED_BOOT_COMPLETED", "android.intent.action.MAIN",
                "", null};
        for (String other : others) {
            assertSame(String.valueOf(other), Outcome.NOTHING,
                    ClosedStart.on(other, television, log));
        }
        assertEquals(0, television.starts);
        assertEquals("the device is not even looked at", 0, television.kindRead);
        assertTrue(said.toString(), said.isEmpty());
    }

    @Test public void aDeviceHeldInHandStartsNothingAndTheLogSaysWhy() {
        for (StartSignal signal : StartSignal.values()) {
            assertSame(signal.toString(), Outcome.NOT_ON_THIS_DEVICE,
                    ClosedStart.on(signal.action, handheld, log));
        }
        assertEquals(0, handheld.starts);
        assertEquals(0, handheld.refusalsKept);
        assertEquals(List.of(
                "The receiver is not started (the system says that the device has started):"
                        + " on a device held in hand it starts when the app is opened",
                "The receiver is not started (the app was updated): on a device held in hand"
                        + " it starts when the app is opened"), said);
    }

    /** Nothing runs then, and nothing else would tell: the home screen says it later. */
    @Test public void aStartTheSystemRefusesIsKeptForTheHomeScreen() {
        television.refusal = new SecurityException("foreground not allowed");

        assertSame(Outcome.REFUSED, ClosedStart.on(UPDATE, television, log));

        assertEquals(1, television.starts);
        assertEquals(1, television.refusalsKept);
        assertEquals(List.of("Starting the receiver: the app was updated",
                "The receiver could not be started (the app was updated): the home screen"
                        + " says so when it is next opened"), said);
        assertEquals(List.of(television.refusal), causes);
    }

    @Test public void aStartTheSystemTakesKeepsNoRefusal() {
        ClosedStart.on(BOOT, television, log);

        assertEquals(0, television.refusalsKept);
        assertTrue(causes.isEmpty());
    }
}
