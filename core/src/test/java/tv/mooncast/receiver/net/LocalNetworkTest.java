package tv.mooncast.receiver.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.List;
import org.junit.Test;

/** Which addresses a receiver serves, as devices of the local network. */
public final class LocalNetworkTest {
    private static final List<AddressPrefix> NO_LINK = List.of();
    /**
     * The links of a device whose networks number their devices with public addresses: one
     * in IPv4, with a prefix that ends inside a byte, and one in IPv6.
     */
    private static final List<AddressPrefix> PUBLIC_LINKS = List.of(
            link("203.0.113.70", 26), link("2001:db8:1:2:a8bb:ccff:fedd:eeff", 64));

    private static byte[] bytes(String literal) {
        try {
            // A literal: no name is looked up.
            return InetAddress.getByName(literal).getAddress();
        } catch (java.net.UnknownHostException malformed) {
            throw new IllegalArgumentException(literal, malformed);
        }
    }

    private static AddressPrefix link(String address, int bits) {
        return AddressPrefix.of(bytes(address), bits);
    }

    /** {@code ::ffff:a.b.c.d}, which {@link InetAddress} would turn into a.b.c.d by itself. */
    private static byte[] carried(String ipv4) {
        byte[] address = new byte[16];
        address[10] = (byte) 0xff;
        address[11] = (byte) 0xff;
        System.arraycopy(bytes(ipv4), 0, address, 12, 4);
        return address;
    }

    private static void assertServed(boolean expected, String[] addresses,
            List<AddressPrefix> links) {
        for (String address : addresses) {
            assertEquals(address + " with links " + links, expected,
                    LocalNetwork.serves(bytes(address), links));
        }
    }

    @Test public void theDeviceItselfAndTheAddressesOfALinkAreServedInIpv4() {
        assertServed(true, new String[] {
            "127.0.0.1", "127.255.255.254", "169.254.0.1", "169.254.255.254",
        }, NO_LINK);
    }

    @Test public void privateBlocksAreRefusedWithoutAnInterfaceLink() {
        assertServed(false, new String[] {
            "10.0.0.1", "10.255.255.254",
            "172.16.0.1", "172.31.255.254",
            "192.168.0.1", "192.168.255.254",
            "fc00::1", "fd12:3456:789a:1::5", "fdff:ffff:ffff:ffff:ffff:ffff:ffff:ffff",
        }, NO_LINK);
    }

    @Test public void privateAddressesOnAnInterfaceLinkAreServedOnlyOnThatLink() {
        List<AddressPrefix> links = List.of(
                link("192.168.7.37", 24), link("fd12:3456:789a:1::37", 64));
        assertServed(true, new String[] {
            "192.168.7.1", "192.168.7.254", "fd12:3456:789a:1::5",
        }, links);
        assertServed(false, new String[] {
            "192.168.6.255", "192.168.8.1", "fd12:3456:789a:2::5",
        }, links);
    }

    @Test public void theNeighboursOfThePrivateBlocksOfIpv4AreRefused() {
        assertServed(false, new String[] {
            "9.255.255.255", "11.0.0.0",
            "172.15.255.255", "172.32.0.0",
            "192.167.255.255", "192.169.0.0",
            "169.253.255.255", "169.255.0.0",
            "126.255.255.255", "128.0.0.0",
        }, NO_LINK);
    }

    @Test public void publicAddressesOfIpv4AreRefused() {
        assertServed(false, new String[] {
            "8.8.8.8", "1.1.1.1", "203.0.113.7", "198.51.100.20", "192.0.2.1",
            "0.0.0.0", "255.255.255.255", "224.0.0.251",
        }, NO_LINK);
    }

    @Test public void theBlockSharedByOperatorsAndPrivateNetworksIsRefused() {
        assertServed(false, new String[] {
            "100.64.0.1", "100.100.100.100", "100.127.255.254",
        }, NO_LINK);
        // Its neighbours are public addresses like any other.
        assertServed(false, new String[] {"100.63.255.255", "100.128.0.0"}, NO_LINK);
    }

    /**
     * Refused even there, the shared block left out the buildings that number the devices
     * of their own network with it: a television on such a network served no telephone of
     * its room in IPv4. An interface in that block that is a tunnel gives no link, so what
     * is on a link here is the network the device is plugged into.
     */
    @Test public void theSharedBlockIsServedOnTheLinkOfAnInterfaceAndRefusedBesideIt() {
        List<AddressPrefix> links = List.of(link("100.100.5.1", 24));
        assertServed(true, new String[] {
            "100.100.5.0", "100.100.5.7", "100.100.5.255",
        }, links);
        assertTrue(LocalNetwork.serves(carried("100.100.5.7"), links));
        // The rest of the block is no nearer than it was.
        assertServed(false, new String[] {
            "100.64.0.1", "100.100.4.255", "100.100.6.0", "100.127.255.254",
        }, links);
        assertFalse(LocalNetwork.serves(carried("100.100.6.7"), links));
        // A link as wide as the block serves the block, and not its neighbours.
        List<AddressPrefix> whole = List.of(link("100.64.0.2", 10));
        assertServed(true, new String[] {"100.64.0.1", "100.127.255.254"}, whole);
        assertServed(false, new String[] {"100.63.255.255", "100.128.0.0"}, whole);
    }

    @Test public void theDeviceItselfAndLinkLocalAddressesAreServedInIpv6() {
        assertServed(true, new String[] {
            "::1",
            "fe80::1", "fe80::a8bb:ccff:fedd:eeff", "febf:ffff:ffff:ffff:ffff:ffff:ffff:ffff",
        }, NO_LINK);
    }

    @Test public void publicAddressesOfIpv6AndTheNeighboursOfTheLocalBlocksAreRefused() {
        assertServed(false, new String[] {
            "2001:db8::1", "2a00:1450:1:2::3", "2606:4700:4700::1111",
            "::", "::2", "fec0::1", "fe7f:ffff::1", "fbff::1", "fe00::1", "ff02::fb",
            // Other ways an IPv4 address is written into an IPv6 one are not that address.
            "::192.168.7.5", "64:ff9b::c0a8:705", "2002:c0a8:705::1",
        }, NO_LINK);
    }

    @Test public void anAddressOnTheLinkOfAnInterfaceIsServedByThePrefixOfThatInterface() {
        assertServed(true, new String[] {
            // 203.0.113.64/26 is 203.0.113.64 to 203.0.113.127.
            "203.0.113.64", "203.0.113.70", "203.0.113.100", "203.0.113.127",
            "2001:db8:1:2::1", "2001:db8:1:2:ffff:ffff:ffff:ffff",
        }, PUBLIC_LINKS);
    }

    @Test public void anAddressBesideTheLinkOfAnInterfaceIsRefused() {
        assertServed(false, new String[] {
            "203.0.113.63", "203.0.113.128", "203.0.114.70", "8.8.8.8",
            "2001:db8:1:3::1", "2001:db8:1:1:ffff:ffff:ffff:ffff", "2001:db9:1:2::1",
        }, PUBLIC_LINKS);
    }

    @Test public void aLinkOfOneFamilySaysNothingOfTheOther() {
        // The first four bytes of the IPv6 link are those of 32.1.13.184.
        assertServed(false, new String[] {"32.1.13.184"},
                List.of(link("2001:db8:1:2::1", 16)));
        assertServed(false, new String[] {"cb00:7146::1"}, List.of(link("203.0.113.70", 8)));
    }

    @Test public void aCarriedIpv4AddressIsJudgedAsTheIpv4AddressItCarries() {
        for (String served : new String[] {"127.0.0.1", "169.254.3.4"}) {
            assertTrue(served, LocalNetwork.serves(carried(served), NO_LINK));
        }
        for (String refused : new String[] {"8.8.8.8", "10.1.2.3", "100.64.0.1",
                "172.20.1.1", "172.32.0.1", "192.168.7.5", "203.0.113.70"}) {
            assertFalse(refused, LocalNetwork.serves(carried(refused), NO_LINK));
        }
        // On the link of an IPv4 interface, and beside it.
        assertTrue(LocalNetwork.serves(carried("203.0.113.70"), PUBLIC_LINKS));
        assertFalse(LocalNetwork.serves(carried("203.0.113.128"), PUBLIC_LINKS));
    }

    @Test public void aLinkToldAsACarriedAddressIsTheIpv4LinkItCarries() {
        AddressPrefix told = AddressPrefix.of(carried("203.0.113.70"), 96 + 26);
        assertEquals(link("203.0.113.70", 26), told);
        assertEquals("203.0.113.64/26", told.toString());
        assertTrue(LocalNetwork.serves(bytes("203.0.113.100"), List.of(told)));
        assertFalse(LocalNetwork.serves(bytes("203.0.113.128"), List.of(told)));
    }

    @Test public void theAddressOfAConnectionIsJudgedAsItsBytesAre() throws Exception {
        InetAddress carriedByJava = InetAddress.getByName("::ffff:192.168.7.5");
        assertTrue(carriedByJava instanceof Inet4Address);
        assertFalse(LocalNetwork.serves(carriedByJava, NO_LINK));
        assertFalse(LocalNetwork.serves(InetAddress.getByName("::ffff:8.8.8.8"), NO_LINK));
        assertTrue(LocalNetwork.serves(InetAddress.getByName("fe80::1"), NO_LINK));
        assertTrue(LocalNetwork.serves(InetAddress.getByName("2001:db8:1:2::9"), PUBLIC_LINKS));
        assertFalse(LocalNetwork.serves(InetAddress.getByName("2001:db8:1:3::9"), PUBLIC_LINKS));
    }

    @Test public void whatIsNotAnAddressIsRefused() {
        assertFalse(LocalNetwork.serves(new byte[0], PUBLIC_LINKS));
        assertFalse(LocalNetwork.serves(new byte[] {10, 0, 0}, PUBLIC_LINKS));
        assertFalse(LocalNetwork.serves(new byte[6], PUBLIC_LINKS));
    }

    @Test public void aPrefixOfNoBitOrOfTooManyIsNotALink() {
        int[][] refused = {{4, 0}, {4, -1}, {4, 33}, {16, 0}, {16, 129}, {6, 8}};
        for (int[] one : refused) {
            try {
                AddressPrefix.of(new byte[one[0]], one[1]);
                throw new AssertionError(one[0] + " bytes with a prefix of " + one[1]);
            } catch (IllegalArgumentException expected) {
                // A link that would hold every address, or none.
            }
        }
        // A carried address has no prefix shorter than what makes it one.
        try {
            AddressPrefix.of(carried("10.0.0.1"), 96);
            throw new AssertionError("a carried address with a prefix of 96 bits");
        } catch (IllegalArgumentException expected) {
            // 96 bits leave no bit of the IPv4 address.
        }
        assertEquals("10.0.0.1/32", AddressPrefix.of(bytes("10.0.0.1"), 32).toString());
        assertEquals("2001:db8:1:2:0:0:0:0/64",
                AddressPrefix.of(bytes("2001:db8:1:2::5"), 64).toString());
    }

    /**
     * A prefix is written by its first address, which is the address it was made of when
     * that address has no bit beyond the prefix: the prefix says so, for whoever writes it
     * where an address of the device must not be read. It is the same prefix all the same.
     */
    @Test public void aPrefixSaysWhenItIsWrittenAsTheAddressItWasMadeOf() throws Exception {
        String[][] cases = {
                {"192.168.7.37", "24", "no"}, {"192.168.7.0", "24", "yes"},
                {"203.0.113.70", "31", "yes"}, {"203.0.113.71", "31", "no"},
                {"203.0.113.70", "32", "yes"},
                {"2001:db8:1:2::5", "64", "no"}, {"2001:db8:1:2::", "64", "yes"},
                {"2001:db8::2", "127", "yes"}, {"2001:db8::3", "127", "no"},
                {"2001:db8:9:9::77", "128", "yes"}};
        for (String[] one : cases) {
            assertEquals(one[0] + "/" + one[1], one[2].equals("yes"),
                    link(one[0], Integer.parseInt(one[1])).writesItsAddress());
        }
        assertTrue(AddressPrefix.of(carried("203.0.113.64"), 96 + 26).writesItsAddress());
        assertFalse(AddressPrefix.of(carried("203.0.113.70"), 96 + 26).writesItsAddress());
        assertEquals(link("203.0.113.70", 31), link("203.0.113.71", 31));
        assertEquals(link("203.0.113.70", 31).hashCode(), link("203.0.113.71", 31).hashCode());
    }
}
