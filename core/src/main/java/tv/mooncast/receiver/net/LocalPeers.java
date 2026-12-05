package tv.mooncast.receiver.net;

import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The rule of a receiver: {@link LocalNetwork}, with the links of the device taken as they
 * are each time an address is not local by itself.
 */
final class LocalPeers implements PeerRule {
    private static final String SERVING =
            "Serving the devices on this device's interface links, plus link-local addresses";

    private final Supplier<? extends Collection<AddressPrefix>> links;

    LocalPeers(Supplier<? extends Collection<AddressPrefix>> links) {
        this.links = links;
    }

    /**
     * A device whose interfaces cannot be read has no link that is known: the addresses
     * that are local by themselves are served all the same, and the others refused. Left
     * to go up, the failure ended the thread that accepts the connections, and the
     * receiver with it.
     */
    @Override public boolean serves(InetAddress peer) {
        byte[] address = peer.getAddress();
        if (LocalNetwork.isAlwaysLocal(address)) return true;
        try {
            return LocalNetwork.isOnLink(address, links.get());
        } catch (RuntimeException unreadable) {
            return false;
        }
    }

    @Override public String told() {
        return tells().line();
    }

    /** Counts links in the journal and compares their prefixes privately for changes. */
    @Override public Told tells() {
        try {
            Set<AddressPrefix> read = new HashSet<>(links.get());
            String line = read.isEmpty()
                    ? SERVING + " only, the interfaces of this device are on no link"
                    : SERVING + ". Known links: " + read.size();
            return new Told(line, read);
        } catch (RuntimeException unreadable) {
            Throwable why = unreadable instanceof UncheckedIOException
                    ? unreadable.getCause() : unreadable;
            String line = SERVING + " only, the interfaces of this device could not be read ("
                    + why.getClass().getName() + ")";
            return new Told(line, line);
        }
    }
}
