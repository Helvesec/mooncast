package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import tv.mooncast.receiver.MirrorScreenAccess.Offer;

public class MirrorScreenAccessTest {
    @Test public void aGrantedPermissionNeedsNothingMore() {
        assertEquals(MirrorScreenAccess.GRANTED, MirrorScreenAccess.of(true, false, true));
        assertEquals(MirrorScreenAccess.GRANTED, MirrorScreenAccess.of(true, true, false));
    }

    @Test public void theUserIsAskedForThePermissionWhereItCanBeGiven() {
        assertEquals(MirrorScreenAccess.CAN_BE_GRANTED,
                MirrorScreenAccess.of(false, false, true));
        assertEquals(MirrorScreenAccess.CAN_BE_GRANTED,
                MirrorScreenAccess.of(false, false, false));
    }

    @Test public void aLowMemoryTelevisionCanStillBeGivenThePermission() {
        assertEquals(MirrorScreenAccess.CAN_BE_GRANTED,
                MirrorScreenAccess.of(false, true, true));
    }

    @Test public void aLowMemoryDeviceThatIsNotATelevisionCannotBeGivenIt() {
        assertEquals(MirrorScreenAccess.UNAVAILABLE, MirrorScreenAccess.of(false, true, false));
    }

    @Test public void aGrantedPermissionIsOfferedNothing() {
        assertEquals(Offer.NOTHING, MirrorScreenAccess.GRANTED.offer(true));
        assertEquals(Offer.NOTHING, MirrorScreenAccess.GRANTED.offer(false));
    }

    @Test public void aDeviceWithTheSettingIsOfferedTheButton() {
        assertEquals(Offer.SETTING, MirrorScreenAccess.CAN_BE_GRANTED.offer(true));
    }

    @Test public void aDeviceWithoutTheSettingIsOfferedTheCommand() {
        assertEquals(Offer.COMMAND, MirrorScreenAccess.CAN_BE_GRANTED.offer(false));
    }

    @Test public void aDeviceThatCannotGrantItIsOfferedNeither() {
        assertEquals(Offer.OPEN_FIRST, MirrorScreenAccess.UNAVAILABLE.offer(true));
        assertEquals(Offer.OPEN_FIRST, MirrorScreenAccess.UNAVAILABLE.offer(false));
    }

    @Test public void theCommandIsTheOneTheBenchGrantsItWith() {
        assertEquals("adb shell appops set tv.mooncast.receiver SYSTEM_ALERT_WINDOW allow",
                MirrorScreenAccess.adbCommand("tv.mooncast.receiver"));
    }
}
