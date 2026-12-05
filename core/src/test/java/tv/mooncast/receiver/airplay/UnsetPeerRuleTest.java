package tv.mooncast.receiver.airplay;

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
import org.junit.Test;
import tv.mooncast.receiver.net.AddressPrefix;
import tv.mooncast.receiver.net.LocalNetwork;
import tv.mooncast.receiver.net.PeerRule;

/**
 * The rule of a receiver whose host gave it none. The application builds its receiver that
 * way, so what a television refuses is what this rule refuses: the tests that give a
 * receiver a rule of their own say nothing of it, and those that leave it alone only ever
 * come from the loopback.
 */
public final class UnsetPeerRuleTest {
    /** One address of an interface of this machine, with the link it is on. */
    private static final class Own {
        final InetAddress address;
        final AddressPrefix link;

        Own(InetAddress address, AddressPrefix link) {
            this.address = address;
            this.link = link;
        }
    }

    private static PeerRule unset() {
        return ReceiverConfig.builder("Test", ReceiverIdentity.generate()).build().peerRule;
    }

    /** The addresses of the interfaces of this machine that are up, and no tunnel. */
    private static List<Own> ownAddresses() throws Exception {
        List<Own> own = new ArrayList<>();
        for (NetworkInterface one : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!one.isUp() || one.isLoopback() || one.isPointToPoint()) continue;
            for (InterfaceAddress address : one.getInterfaceAddresses()) {
                int bits = address.getNetworkPrefixLength();
                if (bits < 1 || bits > address.getAddress().getAddress().length * 8) continue;
                own.add(new Own(address.getAddress(),
                        AddressPrefix.of(address.getAddress(), bits)));
            }
        }
        return own;
    }

    private static boolean onALinkOfThisMachine(InetAddress address) throws Exception {
        for (Own own : ownAddresses()) {
            if (own.link.contains(address.getAddress())) return true;
        }
        return false;
    }

    /**
     * Had the builder started from the rule that serves anyone, or the rule of a receiver
     * been that one, the application would have served every address again and not one
     * test would have said so.
     */
    @Test public void aReceiverGivenNoRuleRefusesWhatIsNotOfTheLocalNetwork() throws Exception {
        PeerRule rule = unset();
        // The block of the operators and of the virtual private networks, then addresses
        // kept for documents, which no network is meant to number its devices with. One
        // this machine happens to be on the link of says nothing here.
        int foreign = 0;
        for (String stranger : new String[] {"100.64.0.1", "100.98.0.1", "100.127.255.254",
                "203.0.113.7", "198.51.100.20", "192.0.2.1", "2001:db8::1"}) {
            InetAddress address = InetAddress.getByName(stranger);
            if (onALinkOfThisMachine(address)) continue;
            assertFalse(stranger, rule.serves(address));
            foreign++;
        }
        assertTrue("this machine is on the link of every address tried", foreign > 0);
    }

    @Test public void itServesLoopbackAndLinkLocalAddressesWithoutAnInterface() throws Exception {
        PeerRule rule = unset();
        for (String local : new String[] {"127.0.0.1", "::1", "169.254.7.7", "fe80::7"}) {
            assertTrue(local, rule.serves(InetAddress.getByName(local)));
        }
    }

    /**
     * The rule has to read the interfaces of the device it runs on: with no link, a
     * telephone that comes by the public address its network gave it, as most do in IPv6,
     * is refused. Each address of this machine is on its own link, so the rule serves it
     * as {@link LocalNetwork} does when given that link. A machine all of whose addresses
     * are local by themselves proves nothing here, and says so.
     */
    @Test public void itServesWhatIsOnTheLinkOfAnInterfaceOfTheDevice() throws Exception {
        PeerRule rule = unset();
        int byTheLinkAlone = 0;
        for (Own own : ownAddresses()) {
            byte[] address = own.address.getAddress();
            boolean served = LocalNetwork.serves(address, List.of(own.link));
            assertEquals(own.address + " on " + own.link, served, rule.serves(own.address));
            if (served && !LocalNetwork.isAlwaysLocal(address)) byTheLinkAlone++;
        }
        assumeFalse("no interface of this machine has a public address", byTheLinkAlone == 0);
    }

    /** The default rule reports a link count without writing the device addresses. */
    @Test public void itCountsTheLinksOfTheDeviceAtStartup() throws Exception {
        List<String> told;
        try (TestReceiver receiver = new TestReceiver()) {
            told = receiver.log.stream()
                    .filter(line -> line.startsWith(
                            "Serving the devices on this device's interface links"))
                    .toList();
        }
        assertEquals(String.valueOf(told), 1, told.size());
        List<Own> ownAddresses = ownAddresses();
        assumeFalse("no interface of this machine is on a link", ownAddresses.isEmpty());
        String line = told.get(0);
        assertTrue("The startup journal reports a positive link count",
                line.matches(".*Known links: [1-9][0-9]*"));
        for (Own own : ownAddresses) {
            assertFalse("An interface address reached the startup journal",
                    line.contains(own.address.getHostAddress()));
            assertFalse("An interface prefix reached the startup journal",
                    line.contains(own.link.toString()));
        }
    }
}
