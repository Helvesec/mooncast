package tv.mooncast.receiver.net;

import java.net.InetAddress;
import java.util.Collection;
import java.util.function.Supplier;

/**
 * Which connections a receiver serves, by the address of their other end: the address of
 * the connection itself, whatever the connection then says of where it comes from.
 */
public interface PeerRule {
    /** True when a connection from {@code peer} is served. */
    boolean serves(InetAddress peer);

    /**
     * What a receiver writes to its log when it starts, and again when it is no longer the
     * same ({@link PeerGate}): whom this rule serves and how many links the device has.
     */
    default String told() {
        return "Serving the addresses that a rule given for a trial names";
    }

    /**
     * What the rule tells now: the line of {@link #told}, with what it read of the device
     * to write it. A gate writes the line again when two of these are not equal, though
     * the line be the same: a link that is counted and not written may give way to
     * another, and the devices it served are then refused.
     */
    default Told tells() {
        String line = told();
        return new Told(line, line);
    }

    /** What a rule tells at one instant: its line, and what the line was made of. */
    final class Told {
        private final String line;
        private final Object madeOf;

        /** {@code madeOf} is equal to that of another when the rule read the same. */
        public Told(String line, Object madeOf) {
            this.line = line;
            this.madeOf = madeOf;
        }

        public String line() { return line; }

        @Override public boolean equals(Object other) {
            return other instanceof Told && line.equals(((Told) other).line)
                    && madeOf.equals(((Told) other).madeOf);
        }

        @Override public int hashCode() {
            return line.hashCode() * 31 + madeOf.hashCode();
        }
    }

    /** Serves every address. For a trial only: a receiver is never left open this way. */
    PeerRule ANYONE = new PeerRule() {
        @Override public boolean serves(InetAddress peer) { return true; }

        @Override public String told() {
            return "Serving every address: the rule of the local network is lifted for a trial";
        }
    };

    /** The rule of a receiver: the devices of the local network ({@link LocalNetwork}). */
    static PeerRule localNetwork() {
        return localNetwork(new DeviceLinks());
    }

    /**
     * {@link LocalNetwork} with the links of the device taken from {@code links} each time
     * an address is not local by itself.
     */
    static PeerRule localNetwork(Supplier<? extends Collection<AddressPrefix>> links) {
        return new LocalPeers(links);
    }
}
