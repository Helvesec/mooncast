package tv.mooncast.receiver.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/** The rule a receiver judges its connections by, with the links it is given. */
public final class PeerRuleTest {
    private static final String LOCAL =
            "Serving the devices on this device's interface links, plus link-local addresses";

    private static AddressPrefix link(String address, int bits) throws Exception {
        return AddressPrefix.of(InetAddress.getByName(address), bits);
    }

    private static boolean serves(PeerRule rule, String address) throws Exception {
        return rule.serves(InetAddress.getByName(address));
    }

    @Test public void anInterfaceReadFailureKeepsItsDetailsOutOfTheJournal() {
        String sourceDetails = "synthetic-interface-details";
        String line = PeerRule.localNetwork(() -> {
            throw new UncheckedIOException(new SocketException(sourceDetails));
        }).told();
        assertTrue(line.contains("interfaces of this device could not be read"));
        assertFalse("Interface error details reached the journal", line.contains(sourceDetails));
    }

    @Test public void linkDiagnosticsDoNotRevealTheFirstAddressOfAnotherDevice()
            throws Exception {
        String peer = "192.0.2.20";
        List<AddressPrefix> links = List.of(link("192.0.2.21", 31));
        PeerRule rule = PeerRule.localNetwork(() -> links);
        assertTrue("The peer on the point-to-point link is permitted", serves(rule, peer));
        assertFalse("The peer address reached the link diagnostic", rule.told().contains(peer));
    }

    /**
     * What {@link LocalNetwork} says of the block the operators share is tried on the
     * table of its own test, and a receiver judges by the rule made of it: this holds that
     * rule to the same answer. A television plugged into a network numbered in that block
     * serves the telephones of that network, and nothing else of the block.
     */
    @Test public void theSharedBlockIsServedOnALinkOfTheDeviceAndRefusedBesideIt()
            throws Exception {
        List<AddressPrefix> now = new ArrayList<>();
        PeerRule rule = PeerRule.localNetwork(() -> now);

        assertFalse(serves(rule, "100.100.5.7"));
        // The device is plugged into a network that numbers its devices in the block.
        now.add(link("100.100.5.1", 24));
        assertTrue(serves(rule, "100.100.5.7"));
        assertTrue(serves(rule, "100.100.5.254"));
        for (String beside : new String[] {"100.64.0.1", "100.100.4.255", "100.100.6.7",
                "100.127.255.254"}) {
            assertFalse(beside, serves(rule, beside));
        }
        // And unplugged from it.
        now.clear();
        assertFalse(serves(rule, "100.100.5.7"));
    }

    /** The line counts distinct links without writing their addresses or prefixes. */
    @Test public void theLineOfAStartCountsEachLinkOnceAndNamesNoAddressOfTheDevice()
            throws Exception {
        List<AddressPrefix> links = List.of(
                link("192.168.7.37", 24),
                link("fe80::a8bb:ccff:fedd:eeff", 64),
                link("2001:db8:1:2:a8bb:ccff:fedd:eeff", 64),
                // A second interface on its own link-local link, and one without a network.
                link("fe80::1c2d:3eff:fe4f:5a6b", 64),
                link("203.0.113.70", 32),
                link("2001:db8:9:9::77", 128));
        String line = PeerRule.localNetwork(() -> links).told();
        assertEquals(LOCAL + ". Known links: 5", line);
        for (String ofTheDevice : new String[] {"192.168.7.37", "a8bb:ccff:fedd:eeff",
                "1c2d:3eff:fe4f:5a6b", "203.0.113.70", "2001:db8:9:9"}) {
            assertFalse(ofTheDevice, line.contains(ofTheDevice));
        }
    }

    /**
     * The line is written again when it changes ({@link PeerGate}), and a system does not
     * always list its interfaces, or the addresses of one, in the same order: the same
     * links give the same line.
     */
    @Test public void theSameLinksGiveTheSameLineInWhateverOrderTheyAreRead() throws Exception {
        List<AddressPrefix> links = new ArrayList<>(List.of(
                link("fe80::a8bb:ccff:fedd:eeff", 64),
                link("2001:db8:1:2:a8bb:ccff:fedd:eeff", 64),
                link("203.0.113.70", 32),
                link("192.168.7.37", 24),
                link("fd00:1:2:3::37", 64)));
        String line = PeerRule.localNetwork(() -> links).told();
        assertEquals(LOCAL + ". Known links: 5", line);
        java.util.Collections.reverse(links);
        assertEquals(line, PeerRule.localNetwork(() -> links).told());
        // Another address of the device on a link already read changes nothing either.
        links.add(link("2001:db8:1:2:1c2d:3eff:fe4f:5a6b", 64));
        assertEquals(line, PeerRule.localNetwork(() -> links).told());
    }

    @Test public void aDeviceOnNoLinkSaysThatOnlyTheLocalAddressesAreServed() throws Exception {
        assertEquals(LOCAL + " only, the interfaces of this device are on no link",
                PeerRule.localNetwork(List::of).told());
        List<AddressPrefix> alone = List.of(link("203.0.113.70", 32));
        assertEquals(LOCAL + ". Known links: 1", PeerRule.localNetwork(() -> alone).told());
    }

    /** An interface can have the first address of its IPv4 or IPv6 prefix. */
    @Test public void aLinkWhosePrefixIsAnAddressOfTheDeviceIsCountedAndNotWritten()
            throws Exception {
        List<AddressPrefix> links = List.of(
                link("192.168.7.37", 24),
                link("203.0.113.70", 31),
                link("2001:db8::2", 127),
                // Two addresses on one link, the second the first of its network.
                link("2001:db8:7:7:a8bb:ccff:fedd:eeff", 64),
                link("2001:db8:7:7::", 64),
                link("198.51.100.9", 31));
        String line = PeerRule.localNetwork(() -> links).told();
        assertEquals(LOCAL + ". Known links: 5", line);
        for (String ofTheDevice : new String[] {"192.168.7.37", "203.0.113.70", "2001:db8:0",
                "2001:db8:7:7", "a8bb:ccff:fedd:eeff", "198.51.100.9"}) {
            assertFalse(ofTheDevice, line.contains(ofTheDevice));
        }
        // What is not written is served as before.
        PeerRule rule = PeerRule.localNetwork(() -> links);
        assertTrue(serves(rule, "203.0.113.71"));
        assertTrue(serves(rule, "2001:db8::3"));
        assertTrue(serves(rule, "2001:db8:7:7::77"));
        assertFalse(serves(rule, "203.0.113.72"));

        List<AddressPrefix> betweenTwo = List.of(link("203.0.113.70", 31));
        assertEquals(LOCAL + ". Known links: 1", PeerRule.localNetwork(() -> betweenTwo).told());
    }

    /** Multiple prefixes can begin at the same address. */
    @Test public void aLinkThatBeginsAtAnAddressOfTheDeviceIsNotWrittenWhateverItsLength()
            throws Exception {
        List<AddressPrefix> links = List.of(
                link("2001:db8:7:7::", 128),
                link("2001:db8:7:7:a8bb:ccff:fedd:eeff", 64),
                link("192.168.7.0", 32),
                link("192.168.7.37", 24),
                link("10.1.2.3", 16));
        String line = PeerRule.localNetwork(() -> links).told();
        assertEquals(LOCAL + ". Known links: 5", line);
        for (String ofTheDevice : new String[] {"192.168.7.0", "2001:db8:7:7", "10.1.2.3"}) {
            assertFalse(ofTheDevice, line.contains(ofTheDevice));
        }
        // What is not written is served as before.
        PeerRule rule = PeerRule.localNetwork(() -> links);
        assertTrue(serves(rule, "2001:db8:7:7::77"));
        assertFalse(serves(rule, "2001:db8:7:8::77"));
    }

    /** The address of one interface can be the first of another interface's prefix. */
    @Test public void aLinkThatBeginsAtAnAddressInsideItsOwnLinkIsNotWritten() throws Exception {
        List<AddressPrefix> links = List.of(
                link("192.168.7.0", 16),
                link("192.168.7.37", 24),
                link("2001:db8:7:7::", 48),
                link("2001:db8:7:7:a8bb:ccff:fedd:eeff", 64));
        String line = PeerRule.localNetwork(() -> links).told();
        assertEquals(LOCAL + ". Known links: 4", line);
    }

    /**
     * A platform may refuse an application the list of its interfaces, or fail to give it.
     * The failure went up from the rule to the thread that accepts the connections and
     * ended it: the first address that was not local by itself left the receiver deaf to
     * every sender. The rule now holds no link for known: it serves the addresses that
     * are local by themselves, refuses the others, and the line of the start says why no
     * link is named, once.
     */
    @Test public void aDeviceWhoseInterfacesCannotBeReadServesTheLocalAddressesAndSaysWhy()
            throws Exception {
        PeerRule rule = PeerRule.localNetwork(() -> {
            throw new UncheckedIOException(new SocketException("getifaddrs failed: EACCES"));
        });
        for (String local : new String[] {"127.0.0.1", "::1", "169.254.7.7", "fe80::7"}) {
            assertTrue(local, serves(rule, local));
        }
        for (String other : new String[] {"10.0.2.2", "172.16.5.5", "192.168.7.20",
                "fd00::20", "2001:db8:1:2::77", "203.0.113.7", "100.100.5.7"}) {
            assertFalse(other, serves(rule, other));
        }
        assertEquals(LOCAL + " only, the interfaces of this device could not be read "
                + "(java.net.SocketException)", rule.told());

        PeerRule other = PeerRule.localNetwork(() -> {
            throw new IllegalStateException("no list of interfaces");
        });
        assertFalse(serves(other, "2001:db8:1:2::77"));
        assertEquals(LOCAL + " only, the interfaces of this device could not be read "
                + "(java.lang.IllegalStateException)", other.told());
    }

    /**
     * The rule a receiver has when none is given reads the interfaces of its device: its
     * line counts the links read from them. The interfaces are read before and after,
     * should one change in between. A machine with no link proves nothing here, and says so.
     */
    @Test public void theRuleOfAReceiverTellsTheLinksOfTheInterfacesOfItsDevice() {
        List<AddressPrefix> before = DeviceLinks.read();
        String line = PeerRule.localNetwork().told();
        List<AddressPrefix> after = DeviceLinks.read();
        assumeFalse("no interface of this machine is on a link",
                before.isEmpty() && after.isEmpty());
        assertTrue(line, line.equals(PeerRule.localNetwork(() -> before).told())
                || line.equals(PeerRule.localNetwork(() -> after).told()));
    }

    /** A receiver left open for a trial, or given the rule of one, does not pass for another. */
    @Test public void aRuleGivenForATrialSaysSoInItsLine() {
        assertEquals("Serving every address: the rule of the local network is lifted for a trial",
                PeerRule.ANYONE.told());
        PeerRule ofATrial = peer -> false;
        assertEquals("Serving the addresses that a rule given for a trial names",
                ofATrial.told());
    }
}
