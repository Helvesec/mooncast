package tv.mooncast.receiver.net;

import java.net.InetAddress;
import java.util.Arrays;

/**
 * Which addresses may be those of one device. A device on an IPv6 link has several in the
 * prefix of that link, a stable one and temporary ones among them (RFC 8981), and each of
 * its sockets leaves from the one its system chooses: the datagrams of a sender may come
 * from another address than its connection does.
 *
 * <p>This filters strays and proves nothing of who sent them: every device of the link passes
 * for every other. What is let through is still judged by what it carries, audio frames by
 * their timestamps.
 *
 * <p>An IPv4 address is only itself, whether it is carried in an IPv6 one or not, and so is
 * a link-local one: those begin alike on every link.
 */
public final class DeviceAddresses {
    private static final int PREFIX_BYTES = 8;

    private DeviceAddresses() {}

    /**
     * True when {@code one} and {@code other}, of 4 or 16 bytes, are the same address, or are
     * IPv6 addresses of a device on a link that begin with the same 64 bits.
     */
    public static boolean mayBeOfOneDevice(byte[] one, byte[] other) {
        byte[] plain = AddressPrefix.unmapped(one);
        byte[] plainOther = AddressPrefix.unmapped(other);
        if (Arrays.equals(plain, plainOther)) return true;
        if (!isOfALinkPrefix(plain) || !isOfALinkPrefix(plainOther)) return false;
        for (int i = 0; i < PREFIX_BYTES; i++) {
            if (plain[i] != plainOther[i]) return false;
        }
        return true;
    }

    public static boolean mayBeOfOneDevice(InetAddress one, InetAddress other) {
        return mayBeOfOneDevice(one.getAddress(), other.getAddress());
    }

    /** True for an IPv6 address but a link-local, multicast, loopback or unspecified one. */
    private static boolean isOfALinkPrefix(byte[] address) {
        if (address.length != 16) return false;
        int first = address[0] & 0xff;
        if (first == 0xff || first == 0xfe && (address[1] & 0xc0) == 0x80) return false;
        for (int i = 0; i < 15; i++) {
            if (address[i] != 0) return true;
        }
        // :: and ::1.
        return (address[15] & 0xff) > 1;
    }
}
