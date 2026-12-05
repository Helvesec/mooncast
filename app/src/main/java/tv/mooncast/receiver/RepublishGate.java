package tv.mooncast.receiver;

/**
 * Follows the network the discovery records were announced on. They are tied to it: after the
 * device moved to another network, or got other addresses, senders no longer find the receiver
 * until it is announced afresh; and while the device has no network at all, nobody can find
 * the receiver whatever the system answered for its records before. Reports of an unchanged
 * network, which the system repeats freely, must not withdraw and announce the records again.
 */
public final class RepublishGate {
    /** What a report of the network calls for. */
    public enum Change {
        /** Nothing: the network is the one known. */
        NONE,
        /** The device has no network any more: senders cannot find the receiver. */
        LOST,
        /** The device is on another network, or back on one: the records are announced again. */
        ANNOUNCE_AGAIN
    }

    /** The network of the last report; null before the first one. */
    private String announcedOn;
    private boolean lost;

    /**
     * @param network a description of the current network and its addresses; null when the
     *        device has no network
     * @return what the report calls for
     */
    public synchronized Change onNetwork(String network) {
        if (network == null) {
            if (lost) return Change.NONE;
            // Nothing to announce on; whatever comes next counts as a change.
            lost = true;
            return Change.LOST;
        }
        if (lost) {
            lost = false;
            announcedOn = network;
            return Change.ANNOUNCE_AGAIN;
        }
        if (announcedOn == null) {
            // First report after the initial announcement: this is the network it went out on.
            announcedOn = network;
            return Change.NONE;
        }
        if (network.equals(announcedOn)) return Change.NONE;
        announcedOn = network;
        return Change.ANNOUNCE_AGAIN;
    }

    /**
     * False from a report that the device has no network until a network is reported again.
     * True before any report: the announcement then tells what is known.
     */
    public synchronized boolean connected() {
        return !lost;
    }
}
