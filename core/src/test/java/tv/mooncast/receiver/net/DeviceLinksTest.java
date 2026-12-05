package tv.mooncast.receiver.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.Test;

/** The links of the device follow its interfaces, and are not read for every connection. */
public final class DeviceLinksTest {
    private static final long SECOND_NS = 1_000_000_000L;

    private static AddressPrefix link(String address, int bits) throws Exception {
        return AddressPrefix.of(InetAddress.getByName(address), bits);
    }

    /**
     * Read once when the receiver started, the links were those of that moment: a
     * television that joined its wireless network afterwards refused the telephones of
     * that network, where they have public addresses, until it was restarted.
     */
    @Test public void aLinkTheDeviceJoinsLaterIsServedAndOneItLeftIsNot() throws Exception {
        List<AddressPrefix> now = new ArrayList<>();
        AtomicLong clock = new AtomicLong(5 * SECOND_NS);
        PeerRule rule = PeerRule.localNetwork(
                new DeviceLinks(() -> List.copyOf(now), clock::get));
        InetAddress telephone = InetAddress.getByName("2001:db8:1:2::77");
        InetAddress stranger = InetAddress.getByName("2001:db8:9:9::77");

        assertFalse(rule.serves(telephone));
        // The wireless network is joined.
        now.add(link("2001:db8:1:2::10", 64));
        clock.addAndGet(DeviceLinks.MAX_AGE_NS);
        assertTrue(rule.serves(telephone));
        assertFalse(rule.serves(stranger));
        // And left for another.
        now.clear();
        now.add(link("2001:db8:9:9::10", 64));
        clock.addAndGet(DeviceLinks.MAX_AGE_NS);
        assertFalse(rule.serves(telephone));
        assertTrue(rule.serves(stranger));
    }

    @Test public void theInterfacesAreReadOnceForAllTheConnectionsOfASecond() throws Exception {
        AtomicInteger readings = new AtomicInteger();
        AtomicLong clock = new AtomicLong(-3 * SECOND_NS);
        DeviceLinks links = new DeviceLinks(() -> {
            readings.incrementAndGet();
            return List.of();
        }, clock::get);
        PeerRule rule = PeerRule.localNetwork(links);
        InetAddress stranger = InetAddress.getByName("203.0.113.7");

        for (int i = 0; i < 10_000; i++) {
            assertFalse(rule.serves(stranger));
            clock.addAndGet(DeviceLinks.MAX_AGE_NS / 10_000);
        }
        // One second in all: the reading of its start, and the one of its end at the most.
        assertTrue(readings + " readings", readings.get() >= 1 && readings.get() <= 2);
        clock.addAndGet(DeviceLinks.MAX_AGE_NS);
        int before = readings.get();
        assertFalse(rule.serves(stranger));
        assertEquals(before + 1, readings.get());
    }

    /**
     * Interfaces that cannot be read gave no memory of the reading: each connection of a
     * stranger had them read again, and failed again. The failure serves for a second as
     * a reading does, and the reading after it is taken as any other.
     */
    @Test public void interfacesThatCannotBeReadAreNotReadAgainForEachConnection()
            throws Exception {
        AtomicInteger readings = new AtomicInteger();
        List<AddressPrefix> now = new ArrayList<>();
        AtomicLong clock = new AtomicLong(7 * SECOND_NS);
        PeerRule rule = PeerRule.localNetwork(new DeviceLinks(() -> {
            readings.incrementAndGet();
            if (now.isEmpty()) throw new IllegalStateException("no list of interfaces");
            return List.copyOf(now);
        }, clock::get));
        InetAddress telephone = InetAddress.getByName("2001:db8:1:2::77");

        for (int i = 0; i < 10_000; i++) {
            assertFalse(rule.serves(telephone));
            clock.addAndGet(DeviceLinks.MAX_AGE_NS / 10_000);
        }
        assertTrue(readings + " readings", readings.get() >= 1 && readings.get() <= 2);
        // The interfaces can be read again.
        now.add(link("2001:db8:1:2::10", 64));
        clock.addAndGet(DeviceLinks.MAX_AGE_NS);
        assertTrue(rule.serves(telephone));
    }

    @Test public void aLoopbackOrLinkLocalAddressIsServedWithoutReadingTheInterfaces()
            throws Exception {
        PeerRule rule = PeerRule.localNetwork(() -> {
            throw new AssertionError("the interfaces were read");
        });
        for (String local : new String[] {"127.0.0.1", "::1", "169.254.7.7", "fe80::7"}) {
            assertTrue(local, rule.serves(InetAddress.getByName(local)));
        }
    }

    /**
     * The links a receiver asks for when nothing else is given are those of the interfaces
     * of its device: given a reading that finds none, it would serve no telephone that
     * comes by a public address, and every other test here gives its own reading. The
     * interfaces are read before and after, should one change in between. A machine with
     * no link proves nothing here, and says so.
     */
    @Test public void theLinksOfADeviceAreReadFromItsInterfaces() {
        List<AddressPrefix> before = DeviceLinks.read();
        List<AddressPrefix> links = new DeviceLinks().get();
        List<AddressPrefix> after = DeviceLinks.read();
        assumeFalse("no interface of this machine is on a link",
                before.isEmpty() && after.isEmpty());
        assertTrue(links + " for " + before + " then " + after,
                links.equals(before) || links.equals(after));
    }

    /** The interfaces of the machine the test runs on, whatever they are. */
    @Test public void theLinksReadAreThoseOfTheInterfacesThatAreUpAndNoTunnel()
            throws Exception {
        List<String> expected = new ArrayList<>();
        for (NetworkInterface one : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!one.isUp() || one.isLoopback() || one.isPointToPoint()) continue;
            for (InterfaceAddress address : one.getInterfaceAddresses()) {
                int bits = address.getNetworkPrefixLength();
                if (bits < 1 || bits > address.getAddress().getAddress().length * 8) continue;
                expected.add(AddressPrefix.of(address.getAddress(), bits).toString());
            }
        }
        List<AddressPrefix> links = DeviceLinks.read();
        List<String> read = new ArrayList<>();
        for (AddressPrefix link : links) read.add(link.toString());
        Collections.sort(expected);
        Collections.sort(read);
        assertEquals(expected, read);
        // The loopback is not among them: no interface that is kept is on its link.
        assertFalse(read.toString(), LocalNetwork.isOnLink(new byte[] {127, 0, 0, 1}, links));
        byte[] loopback6 = new byte[16];
        loopback6[15] = 1;
        assertFalse(read.toString(), LocalNetwork.isOnLink(loopback6, links));
    }
}
