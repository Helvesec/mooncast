package tv.mooncast.receiver.net;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;

/**
 * The addresses that begin as one address does, over a number of bits: a block such as
 * 10.0.0.0/8, or the link an interface is on, which is the address of the interface with
 * the length of its prefix.
 *
 * <p>An IPv4 address carried in an IPv6 one ({@code ::ffff:a.b.c.d}) is the IPv4 address
 * here, on both sides of {@link #contains}: a connection that reaches an IPv6 socket from
 * an IPv4 device is told that way, and is the same device.
 */
public final class AddressPrefix {
    private static final int MAPPED_BITS = 96;

    private final byte[] start;
    private final int bits;
    /** The address this prefix was made of, which need not be its first one. */
    private final byte[] madeOf;

    private AddressPrefix(byte[] start, int bits, byte[] madeOf) {
        this.start = start;
        this.bits = bits;
        this.madeOf = madeOf;
    }

    /**
     * The prefix of {@code bits} bits that {@code address}, of 4 or 16 bytes, lies in. A
     * prefix of no bit is refused: it holds every address, and says nothing of a link.
     */
    public static AddressPrefix of(byte[] address, int bits) {
        if (address.length != 4 && address.length != 16) {
            throw new IllegalArgumentException("An address of " + address.length + " bytes");
        }
        byte[] plain = unmapped(address);
        // The prefix of a carried address counts from the IPv4 address it carries.
        int length = plain.length == address.length ? bits : bits - MAPPED_BITS;
        if (length < 1 || length > plain.length * 8) {
            throw new IllegalArgumentException("A prefix of " + bits + " bits for an address of "
                    + address.length + " bytes");
        }
        byte[] start = plain.clone();
        for (int bit = length; bit < start.length * 8; bit++) {
            start[bit / 8] &= (byte) ~(0x80 >> (bit % 8));
        }
        return new AddressPrefix(start, length, plain.clone());
    }

    public static AddressPrefix of(InetAddress address, int bits) {
        return of(address.getAddress(), bits);
    }

    /** True when {@code address}, of 4 or 16 bytes, begins as this prefix does. */
    public boolean contains(byte[] address) {
        byte[] plain = unmapped(address);
        if (plain.length != start.length) return false;
        for (int bit = 0; bit < bits; bit += 8) {
            int mask = bits - bit >= 8 ? 0xff : (0xff << (8 - (bits - bit))) & 0xff;
            if (((plain[bit / 8] ^ start[bit / 8]) & mask) != 0) return false;
        }
        return true;
    }

    /**
     * True when {@link #toString} writes, whole, the address this prefix was made of: that
     * address is the first of the prefix. A prefix as long as an address always does, and
     * so does the link of an interface numbered with the first address of its network, as
     * each end of a link of two addresses may be.
     */
    public boolean writesItsAddress() {
        return startsAtTheAddressOf(this);
    }

    /** True when the first address of this prefix is the one {@code other} was made of. */
    public boolean startsAtTheAddressOf(AddressPrefix other) {
        return Arrays.equals(start, other.madeOf);
    }

    /**
     * {@code address} itself, or the four bytes of the IPv4 address it carries when it is
     * of the form {@code ::ffff:a.b.c.d}.
     */
    public static byte[] unmapped(byte[] address) {
        if (address.length != 16) return address;
        for (int i = 0; i < 10; i++) {
            if (address[i] != 0) return address;
        }
        if (address[10] != (byte) 0xff || address[11] != (byte) 0xff) return address;
        return Arrays.copyOfRange(address, 12, 16);
    }

    /** Prefixes of the same addresses are equal, whichever address each was made of. */
    @Override public boolean equals(Object other) {
        return other instanceof AddressPrefix && bits == ((AddressPrefix) other).bits
                && Arrays.equals(start, ((AddressPrefix) other).start);
    }

    @Override public int hashCode() {
        return Arrays.hashCode(start) * 131 + bits;
    }

    @Override public String toString() {
        try {
            return InetAddress.getByAddress(start).getHostAddress() + "/" + bits;
        } catch (UnknownHostException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
