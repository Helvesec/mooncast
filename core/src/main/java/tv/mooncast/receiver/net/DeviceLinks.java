package tv.mooncast.receiver.net;

import java.io.UncheckedIOException;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * The links the interfaces of the device are on, as they are now. A device joins a
 * wireless network, has a cable plugged in or loses either while the receiver runs, so the
 * interfaces are read again each time they are asked for, and not kept from the start.
 * What was read serves for {@link #MAX_AGE_NS}: whoever opens connections without end from
 * an address that is refused must not have the interfaces read for each of them.
 *
 * <p>Left out are the interfaces that are down, the loopback, whose addresses are local
 * anyway, and the interfaces between two points: those are tunnels, of a virtual private
 * network for one, and the far end of a tunnel is not a device of the local network
 * whatever prefix the tunnel was given.
 */
public final class DeviceLinks implements Supplier<List<AddressPrefix>> {
    /** How long a reading of the interfaces serves: one second. */
    static final long MAX_AGE_NS = 1_000_000_000L;

    private final Supplier<List<AddressPrefix>> reading;
    private final LongSupplier clock;
    /** What the last reading gave: links, or the failure it ended with. */
    private List<AddressPrefix> last;
    private RuntimeException failure;
    private boolean read;
    private long lastReadNs;

    /** The links of the interfaces of this device. */
    public DeviceLinks() {
        this(DeviceLinks::read, System::nanoTime);
    }

    /** Links taken from {@code reading}, the time, in nanoseconds, from {@code clock}. */
    DeviceLinks(Supplier<List<AddressPrefix>> reading, LongSupplier clock) {
        this.reading = reading;
        this.clock = clock;
    }

    /**
     * The links as they are now. A reading that fails serves for {@link #MAX_AGE_NS} as
     * one that went well does, and its failure is thrown to whoever asks in that time:
     * interfaces that cannot be read are not read again for each connection either.
     */
    @Override public synchronized List<AddressPrefix> get() {
        long now = clock.getAsLong();
        if (!read || now - lastReadNs >= MAX_AGE_NS) {
            last = null;
            failure = null;
            try {
                last = reading.get();
            } catch (RuntimeException unreadable) {
                failure = unreadable;
            }
            read = true;
            lastReadNs = now;
        }
        if (failure != null) throw failure;
        return last;
    }

    /**
     * Reads the interfaces of the device. One that cannot be read is left out; when they
     * cannot be listed at all, the failure is thrown.
     */
    static List<AddressPrefix> read() {
        List<AddressPrefix> links = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces != null) addLinks(interfaces, links);
        } catch (SocketException unlisted) {
            throw new UncheckedIOException(unlisted);
        }
        return Collections.unmodifiableList(links);
    }

    private static void addLinks(Enumeration<NetworkInterface> interfaces,
            List<AddressPrefix> links) {
        while (interfaces.hasMoreElements()) {
            NetworkInterface one = interfaces.nextElement();
            try {
                if (!one.isUp() || one.isLoopback() || one.isPointToPoint()) continue;
            } catch (SocketException unreadable) {
                continue;
            }
            for (InterfaceAddress address : one.getInterfaceAddresses()) {
                if (address == null || address.getAddress() == null) continue;
                try {
                    links.add(AddressPrefix.of(address.getAddress(),
                            address.getNetworkPrefixLength()));
                } catch (IllegalArgumentException noLink) {
                    // A prefix of no bit, or one the system could not tell.
                }
            }
            // The other addresses of an interface, where a system lists them under it.
            addLinks(one.getSubInterfaces(), links);
        }
    }
}
