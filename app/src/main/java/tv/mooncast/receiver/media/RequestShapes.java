package tv.mooncast.receiver.media;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import tv.mooncast.receiver.airplay.MediaAddress;

/**
 * What the log says of a request of the player, and of an address it is sent to, without
 * the address itself: an address a sender gives lets whoever holds it fetch the resource,
 * and may hold the address of the sender, or who watches. Its shape is said instead, so
 * that two tries can be told apart: its scheme, how many steps its path has and those of
 * them that are on the list of known names, the known parameter names in its query, how
 * many {@code %} it holds and its length. The body is described by its length and whether
 * it is text. What is said stays on one line.
 */
final class RequestShapes {
    private static final Set<String> SCHEMES = Set.of("http", "https", "mlhls", "file");
    private static final Set<String> HEADER_NAMES = Set.of("accept", "accept-encoding",
            "authorization", "cache-control", "connection", "content-encoding", "content-length",
            "content-range", "content-type", "cookie", "date", "etag", "host", "icy-metadata",
            "last-modified", "location", "range", "set-cookie", "transfer-encoding", "user-agent");
    private static final Set<String> RELAY_SUFFIXES =
            Set.of("m3u", "m3u8", "m4a", "m4s", "mp3", "mp4", "ts", "aac", "webm");
    /**
     * Path segments safe to log, drawn from the known names in YouTube media URLs.
     * Any other segment may be a value where a name was
     * expected, or a name that is a value (a user, an album, a token): it is said as
     * {@code ?}. A value that is one of these words says no more than the word.
     */
    static final Set<String> PATH_NAMES = Set.of("videoplayback", "expire", "ei", "ip", "id",
            "itag", "source", "requiressl", "sparams", "sig", "lsparams", "lsig", "mh", "mm",
            "mn", "ms", "mv", "mvi", "pl", "pcm2", "initcwndbps", "vprv", "svpuc", "mime", "ns",
            "gir", "clen", "dur", "lmt", "mt", "fvip", "keepalive", "fexp", "c", "txp", "n",
            "rqh", "met", "rm", "siu", "ratebypass", "aitags", "xpc", "bui", "spc", "ctier",
            "rbqsm", "hightc", "pcm2cms", "nh", "cps", "sq", "rn", "range", "slices", "file",
            "hls_chunk_host", "playlist_type", "playlist_duration", "manifest_duration",
            "gcr", "cnr", "otf", "otfp", "dover", "rbuf", "alr", "cpn", "cver", "ump", "srfvp",
            "noclen", "redirect_counter", "cms_redirect", "upn", "begin", "cmo", "pfa",
            "hfr", "tx", "beids", "hcs", "sc", "tts_caps", "mpd_version", "playlist");
    /** The address of the relay a player is given: http://127.0.0.1:port/number/name. */
    private static final String RELAY_START = "http://127.0.0.1:";
    /** The number drawn for the video, in hexadecimal: see {@link SenderRelay}. */
    private static final int TOKEN_CHARS = 32;

    private RequestShapes() {}

    /**
     * The shape of {@code address}. A step of its path is said to be a name when it stands
     * where a name stands in a path made of pairs, one step in two after the first, and is
     * one of {@link #PATH_NAMES}; the first step is said when it is one of them too. Any
     * other step is counted, not said. Query parameters are counted, and their names
     * are reported when they occur in the same list.
     */
    static String address(String address) {
        if (address == null) return "no address";
        int schemeEnd = address.indexOf("://");
        if (schemeEnd < 0) {
            return "an address without a scheme, " + percents(address) + ", "
                    + address.length() + " characters";
        }
        String scheme = address.substring(0, schemeEnd).toLowerCase(Locale.ROOT);
        StringBuilder said = new StringBuilder(SCHEMES.contains(scheme) ? scheme : "?");
        int pathStart = MediaAddress.hostEnd(address, schemeEnd);
        int tail = pathStart;
        while (tail < address.length() && address.charAt(tail) != '?'
                && address.charAt(tail) != '#') {
            tail++;
        }
        String path = address.substring(pathStart, tail);
        String[] steps = path.isEmpty() || path.equals("/") ? new String[0]
                : path.substring(1).split("/", -1);
        said.append(", ").append(steps.length).append(steps.length == 1 ? " step" : " steps")
                .append(" in its path");
        List<String> names = new ArrayList<>();
        for (int i = 0; i < steps.length; i += i == 0 ? 1 : 2) {
            names.add(PATH_NAMES.contains(steps[i]) ? steps[i] : "?");
        }
        if (!names.isEmpty()) said.append(" named ").append(String.join("/", names));
        int query = address.indexOf('?', schemeEnd + 3);
        if (query < 0) {
            said.append(", no query");
        } else {
            int fragment = address.indexOf('#', query);
            String parameters = address.substring(query + 1,
                    fragment < 0 ? address.length() : fragment);
            List<String> named = new ArrayList<>();
            for (String parameter : parameters.split("&")) {
                if (parameter.isEmpty()) continue;
                int equals = parameter.indexOf('=');
                // Without a name, all of it is a value: a token, an address.
                String name = equals < 0 ? "" : parameter.substring(0, equals);
                named.add(PATH_NAMES.contains(name) ? name : "?");
            }
            said.append(", a query of ").append(named.size()).append(" parameters ")
                    .append(named);
        }
        return said.append(", ").append(percents(address)).append(", ")
                .append(address.length()).append(" characters").toString();
    }

    /**
     * What a request the relay is asked, {@code target}, names, without the number
     * drawn for the video that it starts with: one of its names, or none.
     */
    static String relayTarget(String target, String token) {
        String prefix = "/" + token + "/";
        if (target == null || !target.startsWith(prefix)) {
            return "a name of no video of this relay, " + (target == null ? 0 : target.length())
                    + " characters";
        }
        return relayName(target.substring(prefix.length()));
    }

    /**
     * A name of the relay, {@code rest}, as it gives them: a number, and the kind of a file
     * after a dot. What follows that is counted, not said.
     */
    private static String relayName(String rest) {
        int end = 0;
        while (end < rest.length() && end < 9 && rest.charAt(end) >= '0'
                && rest.charAt(end) <= '9') {
            end++;
        }
        if (end == 0) return "a name of " + rest.length() + " characters the relay never gives";
        if (end < rest.length() && rest.charAt(end) == '.') {
            int kind = end + 1;
            while (kind < rest.length() && kind - end <= 5 && isPlain(rest.charAt(kind))) {
                kind++;
            }
            if (RELAY_SUFFIXES.contains(rest.substring(end + 1, kind).toLowerCase(Locale.ROOT))) {
                end = kind;
            }
        }
        return "name " + rest.substring(0, end)
                + (end < rest.length() ? " and " + (rest.length() - end) + " characters more"
                        : "");
    }

    /**
     * The start of the addresses of the relay the player was given at {@code loaded},
     * {@code http://127.0.0.1:port/number/}, or null when it was given no address of a relay.
     */
    static String relayOf(String loaded) {
        if (loaded == null || !loaded.startsWith(RELAY_START)) return null;
        int portEnd = loaded.indexOf('/', RELAY_START.length());
        if (portEnd < 0 || !loaded.substring(RELAY_START.length(), portEnd)
                .matches("[0-9]{1,5}")) {
            return null;
        }
        int tokenEnd = portEnd + 1 + TOKEN_CHARS;
        if (loaded.length() <= tokenEnd || loaded.charAt(tokenEnd) != '/'
                || !loaded.substring(portEnd + 1, tokenEnd).matches("[0-9a-f]+")) {
            return null;
        }
        return loaded.substring(0, tokenEnd + 1);
    }

    /**
     * A request of the player that was answered with a status that is no answer: where
     * it was made, the names of the headers it was made with and the value of the one
     * header {@code Range}, the status, the names of the headers of the answer, the length
     * of its body and whether that body is text. What the body says is not written: a
     * server may say there the address it was asked, a key or who asked.
     *
     * @param relay the start of the addresses of the relay the player reads from
     *        ({@link #relayOf}), or null
     * @param range the value of the header {@code Range} it was made with, or null
     */
    static String failed(String address, String relay, Collection<String> requestHeaders,
            String range, int status, Collection<String> answerHeaders, byte[] body) {
        StringBuilder said = new StringBuilder("asked at ");
        said.append(relay != null && address != null && address.startsWith(relay)
                ? "the relay, " + relayName(address.substring(relay.length()))
                : address(address));
        said.append("; request headers ").append(sorted(requestHeaders))
                .append(range == null ? ", no Range" : ", Range " + range(range))
                .append("; answered ").append(status).append(" with headers ")
                .append(sorted(answerHeaders)).append(" and a body of ")
                .append(body == null ? 0 : body.length).append(" bytes");
        if (body != null && body.length > 0) said.append(isText(body) ? ", text" : ", not text");
        return said.toString();
    }

    /**
     * The value of the header {@code Range} a player sends to read {@code length} bytes
     * from {@code position}, a length below 0 reading to the end; null when it reads the
     * whole, which it asks without one.
     */
    static String range(long position, long length) {
        if (position == 0 && length < 0) return null;
        return "bytes=" + position + "-" + (length < 0 ? "" : position + length - 1);
    }

    /** True when {@code body} is made of the characters of a text in ASCII. */
    private static boolean isText(byte[] body) {
        for (byte value : body) {
            int c = value & 0xff;
            if ((c < 0x20 && c != '\r' && c != '\n' && c != '\t') || c >= 0x7f) return false;
        }
        return true;
    }

    private static List<String> sorted(Collection<String> names) {
        List<String> said = new ArrayList<>();
        if (names == null) return said;
        for (String name : names) {
            // The line of the status comes as a header without a name.
            if (name != null) said.add(HEADER_NAMES.contains(name.toLowerCase(Locale.ROOT))
                    ? name : "?");
        }
        said.sort(String.CASE_INSENSITIVE_ORDER);
        return said;
    }

    /** A value of {@code Range} as the player makes it, or {@code ?}. */
    private static String range(String value) {
        return value.matches("bytes=[0-9]{0,19}-[0-9]{0,19}") ? value : "?";
    }

    private static String percents(String address) {
        int count = 0;
        for (int i = 0; i < address.length(); i++) {
            if (address.charAt(i) == '%') count++;
        }
        return count + " '%'";
    }

    private static boolean isPlain(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
    }
}
