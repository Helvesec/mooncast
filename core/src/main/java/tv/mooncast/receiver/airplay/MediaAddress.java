package tv.mooncast.receiver.airplay;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.Set;

/**
 * Decides who may fetch what is at the address of a video. Any device of the network can
 * send a play request, and a player opens what it is given: a file of the receiver, a
 * content provider, a service that listens on the receiver itself. Only what a sender has a
 * reason to send goes to the host's player: an HTTP or HTTPS address on another machine.
 *
 * <p>Some senders hand over an address that only they can read: one with a scheme of an
 * application's own making. Such an address is never opened by the receiver. A host that
 * can ({@link PlaybackSink#playsThroughSender}) asks the sender itself for what is there,
 * through {@link SenderResources}; for any other host it is refused as before.
 *
 * <p>One such scheme is measured: the application YouTube hands over
 * {@code mlhls://localhost/master.m3u8} from an iPhone (15 November 2026). That any scheme
 * an application makes up is given by its sender in the same way is supposed, not
 * measured: a sender that knows nothing of such an address is asked, gives nothing, and
 * its video fails after the wait of its host. So what is certainly not of that kind is
 * refused at once, as it always was: the web address of "this machine", which nothing
 * measured says a sender gives, and a scheme that names another protocol or a place of the
 * device ({@link #OTHER_SCHEMES}).
 *
 * <p>Machines of the local network pass: a sender serves its own files from its address.
 * A name is never resolved here, so a name that points to the loopback address of the
 * receiver or to a link-local address, or a server that sends the player on to one, is not
 * caught here: the web client of the Android host's player and relay refuses such a
 * connection at the moment it makes it, once the name is resolved and after each redirect.
 * The player of the platform, which only a bench may choose instead, fetches without that
 * check.
 */
public final class MediaAddress {
    /** Who can fetch what is at an address. */
    public enum Reach {
        /** An HTTP or HTTPS address on another machine: the player of the host fetches it. */
        PLAYER,
        /**
         * An address only the sender that gave it can read: a scheme of an application's
         * own making, with a host. Nothing of the receiver ever opens it.
         */
        SENDER,
        /** Nothing anyone here can fetch. */
        NOBODY
    }

    /**
     * The schemes that are not of the web and not of an application's own making either:
     * each names another protocol, or a place of the device that plays. No sender is asked
     * for what is at such an address, with a host or without.
     */
    private static final Set<String> OTHER_SCHEMES = Set.of(
            "file", "content", "android.resource", "jar", "ftp", "ftps", "sftp", "smb", "nfs",
            "rtsp", "rtsps", "rtmp", "rtmps", "rtp", "udp", "mms", "ws", "wss", "skd");

    private MediaAddress() {}

    /** What the journal may say of an address without exposing its contents. */
    public static String start(String address) {
        return "an address of " + address.length() + " characters";
    }

    /** Where the authority of {@code address} ends: at its path, its query or its end. */
    public static int hostEnd(String address, int schemeEnd) {
        for (int i = schemeEnd + 3; i < address.length(); i++) {
            char c = address.charAt(i);
            if (c == '/' || c == '?' || c == '#') return i;
        }
        return address.length();
    }

    /** Who can fetch what is at {@code location}: see {@link Reach}. */
    public static Reach reach(String location) {
        return judge(location).reach;
    }

    /**
     * Why the player may not open {@code location}, in words fit for the journal, or null
     * when it may be played.
     */
    public static String refusal(String location) {
        return judge(location).refusal;
    }

    private static final class Verdict {
        final Reach reach;
        final String refusal;

        Verdict(Reach reach, String refusal) {
            this.reach = reach;
            this.refusal = refusal;
        }
    }

    private static Verdict nobody(String why) { return new Verdict(Reach.NOBODY, why); }

    private static Verdict judge(String location) {
        // Only the part before the query is parsed: that is where the scheme and the host
        // are, and a query may hold characters a strict parser refuses though players take
        // them.
        int end = location.length();
        for (int i = 0; i < end; i++) {
            char c = location.charAt(i);
            if (c == '?' || c == '#') end = i;
        }
        URI address;
        try {
            address = new URI(location.substring(0, end));
        } catch (URISyntaxException malformed) {
            return nobody("an address that cannot be parsed");
        }
        String scheme = address.getScheme();
        if (scheme == null) return nobody("an address without a scheme");
        scheme = scheme.toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            // With a host it is an address of its sender's own making, in which the names
            // of a playlist can be resolved; without one it is nothing to fetch.
            String authority = address.getRawAuthority();
            boolean ofItsSender = authority != null && !authority.isEmpty()
                    && !OTHER_SCHEMES.contains(scheme);
            return new Verdict(ofItsSender ? Reach.SENDER : Reach.NOBODY,
                    OTHER_SCHEMES.contains(scheme) ? "scheme \"" + scheme + "\""
                            : "an address with another scheme");
        }
        // Null for whatever is not a plain name or a well-formed numeric address: the short
        // and the hexadecimal forms of an IPv4 address among them.
        String host = address.getHost();
        if (host == null || host.isEmpty()) {
            return nobody(scheme + " address without a usable host");
        }
        if (address.getUserInfo() != null) {
            return nobody(scheme + " address with user information");
        }
        host = host.toLowerCase(Locale.ROOT);
        while (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        if (host.equals("localhost") || host.endsWith(".localhost")) {
            return nobody(scheme + " address of the receiver itself");
        }
        if (isNumeric(host)) {
            // A lenient parser reads a number that starts with 0 in base 8: 0177 is 127.
            if (!host.startsWith("[") && !isPlainQuad(host)) {
                return nobody(scheme + " address without a usable host");
            }
            InetAddress numeric;
            try {
                // A numeric address is parsed, not looked up: no query leaves the receiver.
                numeric = InetAddress.getByName(host);
            } catch (UnknownHostException malformed) {
                return nobody(scheme + " address without a usable host");
            }
            if (numeric.isLoopbackAddress() || numeric.isAnyLocalAddress()) {
                return nobody(scheme + " address of the receiver itself");
            }
            if (numeric.isLinkLocalAddress()) return nobody(scheme + " link-local address");
        }
        return new Verdict(Reach.PLAYER, null);
    }

    /** True for an IPv6 address in brackets and for four numbers with dots. */
    private static boolean isNumeric(String host) {
        if (host.startsWith("[")) return true;
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if (c != '.' && (c < '0' || c > '9')) return false;
        }
        return !host.isEmpty();
    }

    /** True for four numbers from 0 to 255 written without a zero in front. */
    private static boolean isPlainQuad(String host) {
        String[] parts = host.split("\\.", -1);
        if (parts.length != 4) return false;
        for (String part : parts) {
            if (part.isEmpty() || part.length() > 3) return false;
            if (part.length() > 1 && part.charAt(0) == '0') return false;
            if (Integer.parseInt(part) > 255) return false;
        }
        return true;
    }
}
