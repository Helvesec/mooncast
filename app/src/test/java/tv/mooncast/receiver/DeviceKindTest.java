package tv.mooncast.receiver;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;

public class DeviceKindTest {
    @Test public void aDeviceWhoseInterfaceIsTheTelevisionIsOne() {
        assertSame(DeviceKind.TELEVISION, DeviceKind.of(true, true));
        assertSame(DeviceKind.TELEVISION, DeviceKind.of(true, false));
    }

    /** A box whose interface says another mode, and that has the launcher of a television. */
    @Test public void aDeviceThatDeclaresTheLauncherOfATelevisionIsOne() {
        assertSame(DeviceKind.TELEVISION, DeviceKind.of(false, true));
    }

    @Test public void aDeviceThatSaysNeitherIsHeldInHand() {
        assertSame(DeviceKind.HANDHELD, DeviceKind.of(false, false));
    }

    @Test public void aBenchNamesEachKindByItsWord() {
        assertSame(DeviceKind.TELEVISION, DeviceKind.named("television"));
        assertSame(DeviceKind.HANDHELD, DeviceKind.named("handheld"));
    }

    @Test public void anyOtherWordNamesNone() {
        assertNull(DeviceKind.named("HANDHELD"));
        assertNull(DeviceKind.named("phone"));
        assertNull(DeviceKind.named(""));
        assertNull(DeviceKind.named(null));
    }
}
