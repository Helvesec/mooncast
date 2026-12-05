package tv.mooncast.receiver.net;

import java.net.InetAddress;
import java.util.Collection;
import java.util.List;

/**
 * Which addresses are those of a device of the local network: the only devices a receiver
 * serves. A television answers on every interface it has, and without this rule it served
 * whoever reached its port: the other end of a virtual private network, or of the network
 * of an operator, as well as the telephone in the room.
 *
 * <p>An address is local when it is the device itself (loopback), when it only exists on a
 * link (169.254.0.0/16, fe80::/10), or when it is on the link of one of the interfaces of
 * the device: it begins as an address of that interface does, over the length of its prefix.
 * Private address blocks alone prove nothing: a routed VPN may use the same blocks. Every
 * address not on an interface link is refused.
 *
 * <p>The block the operators share between their customers (100.64.0.0/10), which virtual
 * private networks use as well, is no private block here: beside the links of the device,
 * its addresses are those of other people. On the link of an interface it is served as any
 * address on a link is: some buildings number the devices of their own network there, and
 * the tunnels, where the other people are, give no link ({@link DeviceLinks}).
 *
 * <p>The rule reads no interface and opens nothing: the links are given to it.
 */
public final class LocalNetwork {
    private static final List<AddressPrefix> ALWAYS_LOCAL = List.of(
            prefix(8, 127),
            prefix(16, 169, 254),
            prefix(128, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1),
            prefix(10, 0xfe, 0x80, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0));
    private LocalNetwork() {}

    /**
     * True when {@code peer}, an address of 4 or 16 bytes, is one of a device of the local
     * network, {@code links} being the links the interfaces of this device are on.
     */
    public static boolean serves(byte[] peer, Collection<AddressPrefix> links) {
        return isAlwaysLocal(peer) || isOnLink(peer, links);
    }

    public static boolean serves(InetAddress peer, Collection<AddressPrefix> links) {
        return serves(peer.getAddress(), links);
    }

    /** True for the addresses that are local whatever the interfaces of the device are. */
    public static boolean isAlwaysLocal(byte[] peer) {
        return within(peer, ALWAYS_LOCAL);
    }

    /** True when {@code peer} is on one of {@code links}. */
    public static boolean isOnLink(byte[] peer, Collection<AddressPrefix> links) {
        return within(peer, links);
    }

    private static boolean within(byte[] address, Collection<AddressPrefix> prefixes) {
        if (address.length != 4 && address.length != 16) return false;
        for (AddressPrefix prefix : prefixes) {
            if (prefix.contains(address)) return true;
        }
        return false;
    }

    /** The prefix of {@code bits} bits whose first bytes are {@code head}. */
    private static AddressPrefix prefix(int bits, int... head) {
        byte[] address = new byte[head.length <= 4 ? 4 : 16];
        for (int i = 0; i < head.length; i++) address[i] = (byte) head[i];
        return AddressPrefix.of(address, bits);
    }
}
