package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The device a sender says it is, in the two forms an iPhone writes it. */
public final class SenderDeviceTest {
    @Test public void theSetupAndTheHeaderOfOneSenderNameTheSameDevice() {
        // The form of the deviceID of a SETUP, and that of X-Apple-Device-ID.
        String session = SenderDevice.of("02:00:5E:10:AB:C1");
        String request = SenderDevice.of("0x02005e10abc1");

        assertEquals("02005e10abc1", session);
        assertTrue(SenderDevice.same(session, request));
        assertFalse(SenderDevice.same(session, SenderDevice.of("0x02005e10abc2")));
    }

    @Test public void aNumberMayComeWithoutTheZerosItStartsWith() {
        assertEquals("0000005e10ab", SenderDevice.of("0x5e10ab"));
        assertEquals("02005e10abc1", SenderDevice.of(" 0X02005E10ABC1 "));
    }

    @Test public void whatNamesNoDeviceIsNoDevice() {
        assertNull(SenderDevice.of(null));
        assertNull(SenderDevice.of(12L));
        assertNull(SenderDevice.of(""));
        assertNull(SenderDevice.of("0x"));
        assertNull(SenderDevice.of("an iPhone"));
        assertNull("five bytes", SenderDevice.of("02:00:5E:10:AB"));
        assertNull("seven bytes", SenderDevice.of("02:00:5E:10:AB:C1:07"));
        assertNull("a number of seven bytes", SenderDevice.of("0x02005e10abc107"));
        assertNull("colons in a number", SenderDevice.of("0x02:00:5e:10:ab:c1"));
        assertNull("no name to give", SenderDevice.of("00:00:00:00:00:00"));
        assertNull(SenderDevice.of("0x0"));
    }

    @Test public void twoSendersThatNameNoDeviceAreNotTheSame() {
        assertFalse(SenderDevice.same(null, null));
        assertFalse(SenderDevice.same(null, "02005e10abc1"));
        assertFalse(SenderDevice.same("02005e10abc1", null));
    }
}
