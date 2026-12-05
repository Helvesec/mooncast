package tv.mooncast.receiver.net;

import static org.junit.Assert.assertEquals;

import java.net.InetAddress;
import org.junit.Test;

/** Which addresses may be those of one device. */
public final class DeviceAddressesTest {
    private static byte[] bytes(String literal) throws Exception {
        // A literal: no name is looked up.
        return InetAddress.getByName(literal).getAddress();
    }

    /** {@code ::ffff:a.b.c.d}, which {@link InetAddress} would turn into a.b.c.d by itself. */
    private static byte[] carried(String ipv4) throws Exception {
        byte[] address = new byte[16];
        address[10] = (byte) 0xff;
        address[11] = (byte) 0xff;
        System.arraycopy(bytes(ipv4), 0, address, 12, 4);
        return address;
    }

    private static void assertSame(boolean expected, String one, String other) throws Exception {
        assertEquals(one + " and " + other, expected,
                DeviceAddresses.mayBeOfOneDevice(bytes(one), bytes(other)));
        assertEquals(other + " and " + one, expected, DeviceAddresses.mayBeOfOneDevice(
                InetAddress.getByName(other), InetAddress.getByName(one)));
    }

    @Test public void anAddressIsOfTheDeviceItIsOf() throws Exception {
        for (String one : new String[] {"192.168.7.37", "127.0.0.1", "2001:db8:1:2::37",
                "fe80::1234", "::1", "fd12:3456:789a:1::5"}) {
            assertSame(true, one, one);
        }
    }

    @Test public void theAddressesOfOneIpv6PrefixMayBeOfOneDevice() throws Exception {
        assertSame(true, "2001:db8:1:2::37", "2001:db8:1:2:a8bb:ccff:fedd:eeff");
        assertSame(true, "fd12:3456:789a:1::5", "fd12:3456:789a:1:8000::5");
    }

    @Test public void thoseOfAnotherPrefixAreNot() throws Exception {
        // The last bit of the first sixty-four, and the first.
        assertSame(false, "2001:db8:1:2::37", "2001:db8:1:3:8000::37");
        assertSame(false, "2001:db8:1:2::37", "a001:db8:1:2::37");
        assertSame(false, "2001:db8:1:2::37", "192.168.7.37");
    }

    @Test public void anIpv4AddressIsOnlyItself() throws Exception {
        assertSame(false, "192.168.7.37", "192.168.7.38");
        assertSame(false, "169.254.1.1", "169.254.1.2");
    }

    @Test public void anIpv4AddressCarriedInAnIpv6OneIsTheIpv4Address() throws Exception {
        assertEquals(true, DeviceAddresses.mayBeOfOneDevice(
                carried("192.168.7.37"), bytes("192.168.7.37")));
        assertEquals(true, DeviceAddresses.mayBeOfOneDevice(
                carried("192.168.7.37"), carried("192.168.7.37")));
        // Both begin with the same ninety-six bits.
        assertEquals(false, DeviceAddresses.mayBeOfOneDevice(
                carried("192.168.7.37"), carried("192.168.7.38")));
    }

    /** Every link-local address begins alike, whichever device it is of. */
    @Test public void aLinkLocalAddressIsOnlyItself() throws Exception {
        assertSame(false, "fe80::1234", "fe80::1235");
        assertSame(false, "fe80::1:2:3:4", "fe80::1:2:3:5");
    }

    @Test public void neitherAreTheAddressesThatAreOfNoLink() throws Exception {
        assertSame(false, "::1", "::2");
        assertSame(false, "::", "::2");
        assertSame(false, "::", "::1");
        assertSame(false, "ff02::1", "ff02::2");
        assertSame(false, "127.0.0.1", "127.0.0.2");
    }
}
