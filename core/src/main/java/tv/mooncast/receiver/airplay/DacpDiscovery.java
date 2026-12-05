package tv.mooncast.receiver.airplay;

import java.net.InetSocketAddress;
import java.util.function.Consumer;

/** Finds only the DACP instance named by a session; never an arbitrary remote-control peer. */
public interface DacpDiscovery {
    String SERVICE_TYPE = "_dacp._tcp.";

    /**
     * Starts a bounded asynchronous lookup. A failed answer gives the reason no endpoint is usable.
     * Closing the returned handle cancels the lookup; late answers must be ignored by the owner.
     */
    Registration find(String instance, Answer answer);

    /**
     * A lookup reports only a fixed failure category, never service names or addresses.
     * Only the answered port is used: the session's control connection supplies the peer.
     */
    @FunctionalInterface
    interface Answer extends Consumer<InetSocketAddress> {
        default void failed(Failure reason) { accept(null); }
    }

    enum Failure {
        NOT_SEEN, DISCOVERY_FAILED, RESOLUTION_FAILED, TYPE_MISMATCH, NAME_MISMATCH,
        INVALID_PORT
    }

    interface Registration extends AutoCloseable {
        @Override void close();
    }

    DacpDiscovery NONE = (instance, answer) -> () -> { };

    /** DNS-SD names are case-insensitive; the hexadecimal identifier may have leading zeroes. */
    static boolean sameInstance(String expected, String seen) {
        String prefix = "iTunes_Ctrl_";
        if (expected == null || seen == null || !expected.regionMatches(true, 0, prefix, 0,
                prefix.length()) || !seen.regionMatches(true, 0, prefix, 0, prefix.length())) {
            return false;
        }
        String left = expected.substring(prefix.length());
        String right = seen.substring(prefix.length());
        return hex(left) && hex(right)
                && Long.parseUnsignedLong(left, 16) == Long.parseUnsignedLong(right, 16);
    }

    /** Android returns both browse and resolved forms, including a leading dot. */
    static boolean sameType(String type) {
        if (type == null) return false;
        int start = 0, end = type.length();
        while (start < end && type.charAt(start) == '.') start++;
        while (end > start && type.charAt(end - 1) == '.') end--;
        return "_dacp._tcp".equalsIgnoreCase(type.substring(start, end));
    }

    static boolean hex(String value) {
        if (value == null || value.isEmpty() || value.length() > 16) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F'))) return false;
        }
        return true;
    }
}
