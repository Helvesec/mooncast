package tv.mooncast.receiver.media;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import tv.mooncast.receiver.airplay.MediaAddress;

/**
 * A live-stream playlist, as far as the relay of a video read through its sender looks at
 * it: which resources it names, under which addresses, and whether one of them is a key of
 * protected content. The form is the one of RFC 8216: lines that start with {@code #EXT} are
 * tags, some of which name a resource in an attribute {@code URI="..."}; every other line
 * that does not start with {@code #} is the address of a resource, relative to the playlist
 * or not.
 *
 * <p>Nothing here fetches anything.
 */
final class HlsPlaylist {
    private static final Set<String> KEY_METHODS =
            Set.of("NONE", "AES-128", "SAMPLE-AES", "SAMPLE-AES-CTR");
    private static final Set<String> KEY_FORMATS = Set.of("identity",
            "com.apple.streamingkeydelivery", "urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed");

    /** What a playlist names a resource for. */
    enum Kind {
        /** Another playlist: the relay reads it as well, wherever it is. */
        PLAYLIST,
        /** A piece of the video, a key or a subtitle: bytes for the player. */
        PART
    }

    /** Gives the name a resource has for the player: see {@link #rewrite}. */
    interface Names {
        /**
         * The name to write for the resource at {@code address}, which the player must not
         * or cannot fetch by itself.
         */
        String local(String address, Kind kind);
    }

    /** A playlist names a key of protected content: nothing here will ask for it. */
    static final class ProtectedException extends Exception {
        private static final long serialVersionUID = 1L;

        ProtectedException(String what) {
            super(what);
        }
    }

    private HlsPlaylist() {}

    /** True when {@code body} starts as a playlist does. */
    static boolean looksLikeOne(byte[] body) {
        int at = 0;
        if (body.length >= 3 && (body[0] & 0xff) == 0xef && (body[1] & 0xff) == 0xbb
                && (body[2] & 0xff) == 0xbf) {
            at = 3;
        }
        while (at < body.length && (body[at] == ' ' || body[at] == '\t' || body[at] == '\r'
                || body[at] == '\n')) {
            at++;
        }
        byte[] start = "#EXTM3U".getBytes(StandardCharsets.US_ASCII);
        if (body.length - at < start.length) return false;
        for (int i = 0; i < start.length; i++) {
            if (body[at + i] != start[i]) return false;
        }
        return true;
    }

    /**
     * True when the player of the platform takes what is at {@code address} for a
     * playlist: it tells one by its address alone, which must hold {@code m3u8}, and
     * reads anything else as a file. Measured on the bench (Android 16): a playlist
     * played under {@code index.m3u8}, {@code index.m3u8?x=1} and {@code stream?kind=m3u8}
     * was refused under {@code stream}, with the type of a playlist in the answer of its
     * server, and under {@code INDEX.M3U8?x=1} ("player error 1"). In capitals the player
     * took the word only where the address ends with it ({@code INDEX.M3U8} played).
     *
     * <p>This says yes for the word in small letters only. An address wrongly said not
     * to be one costs nothing while its player plays it, and a second try once the
     * player has given it up; one wrongly said to be one is a playlist that plays and
     * is refused.
     */
    static boolean saysItIsOne(String address) {
        return address.contains("m3u8");
    }

    /**
     * The playlist {@code text}, read at {@code base}, as the player is given it. A piece
     * with an ordinary web address keeps that address, written whole: the player fetches
     * it by itself. Every other resource gets the name {@code names} gives it: another
     * playlist wherever it is, since it may name in its turn what only the sender reads,
     * and whatever has an address the player cannot or must not open.
     *
     * @throws ProtectedException when the playlist names a key of protected content
     */
    static String rewrite(String text, String base, Names names) throws ProtectedException {
        // Line by line, without a list of the lines: a playlist of short lines would take
        // many times its size that way.
        boolean master = false;
        for (int at = 0; at < text.length() && !master; at = lineEnd(text, at) + 1) {
            master = text.startsWith("#EXT-X-STREAM-INF", at)
                    || text.startsWith("#EXT-X-MEDIA:", at)
                    || text.startsWith("#EXT-X-I-FRAME-STREAM-INF", at);
        }
        StringBuilder given = new StringBuilder(text.length() + 64);
        for (int at = 0; ; ) {
            int end = lineEnd(text, at);
            String line = text.substring(at, end > at && text.charAt(end - 1) == '\r' ? end - 1
                    : end);
            String trimmed = line.trim();
            if (trimmed.startsWith("#EXT")) {
                if (trimmed.startsWith("#EXT-X-KEY:") || trimmed.startsWith("#EXT-X-SESSION-KEY:")) {
                    String protection = protection(trimmed);
                    if (protection != null) throw new ProtectedException(protection);
                }
                Kind kind = trimmed.startsWith("#EXT-X-MEDIA:")
                        || trimmed.startsWith("#EXT-X-I-FRAME-STREAM-INF:") ? Kind.PLAYLIST
                        : Kind.PART;
                line = withAttribute(line, "URI", base, kind, names);
            } else if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                line = name(resolve(base, trimmed), master ? Kind.PLAYLIST : Kind.PART, names);
            }
            given.append(line);
            if (end == text.length()) break;
            given.append('\n');
            at = end + 1;
        }
        return given.toString();
    }

    /** Where the line that starts at {@code at} ends: its line feed, or the end of the text. */
    private static int lineEnd(String text, int at) {
        int end = text.indexOf('\n', at);
        return end < 0 ? text.length() : end;
    }

    /**
     * How the player is to ask for what is at {@code address}: by its own address when
     * that is an ordinary one of the web and the resource is a piece of the video, through
     * the relay otherwise.
     */
    private static String name(String address, Kind kind, Names names) {
        if (kind == Kind.PART && MediaAddress.reach(address) == MediaAddress.Reach.PLAYER) {
            return address;
        }
        return names.local(address, kind);
    }

    /**
     * Why the key the tag {@code line} names is one of protected content, in words fit
     * for the log; null when it is none: no encryption, or the plain encryption of a
     * live stream ({@code AES-128} with the key given as it is), which every player of
     * such streams reads and which protects nothing from whoever is given the playlist.
     *
     * <p>Only a line written as RFC 8216 writes one is read as none: with its METHOD,
     * each attribute once, and nothing of a key of protected content beside it. Any other
     * is held for one, since nothing says how the player would read it.
     */
    static String protection(String line) {
        List<String[]> attributes = attributes(line);
        if (attributes == null) return "a key line that cannot be read";
        String method = null;
        String format = null;
        String address = null;
        for (String[] attribute : attributes) {
            String name = attribute[0];
            boolean again = name.equals("METHOD") ? method != null
                    : name.equals("KEYFORMAT") ? format != null
                    : name.equals("URI") && address != null;
            if (again) return name + " written more than once";
            if (name.equals("METHOD")) method = attribute[1];
            if (name.equals("KEYFORMAT")) format = attribute[1];
            if (name.equals("URI")) address = attribute[1];
        }
        boolean identity = format == null || format.equals("identity");
        boolean keyDelivery = address != null
                && address.toLowerCase(Locale.ROOT).startsWith("skd:");
        boolean plain = method != null && (method.equals("NONE") || method.equals("AES-128"));
        if (plain && identity && !keyDelivery) return null;
        String methodDescription = method == null ? "no METHOD"
                : "METHOD=" + (KEY_METHODS.contains(method) ? method : "unknown");
        return methodDescription + (format == null ? ""
                : ", KEYFORMAT=" + (KEY_FORMATS.contains(format) ? format : "unknown"));
    }

    /**
     * The attributes of the tag {@code line}, each with its name and its value without
     * quotes, in the order of the line; null when the line is not a list of attributes:
     * a name without a value, a quote that does not close or that is not the first and
     * the last character of its value.
     */
    private static List<String[]> attributes(String line) {
        List<String[]> found = new ArrayList<>();
        int at = line.indexOf(':') + 1;
        if (at == 0) return null;
        while (at < line.length()) {
            int equals = line.indexOf('=', at);
            if (equals < 0) return null;
            String name = line.substring(at, equals).trim();
            if (name.isEmpty() || name.indexOf(',') >= 0 || name.indexOf('"') >= 0) return null;
            int start = equals + 1;
            int end;
            int next;
            if (start < line.length() && line.charAt(start) == '"') {
                start++;
                end = line.indexOf('"', start);
                if (end < 0) return null;
                next = end + 1;
                if (next < line.length() && line.charAt(next) != ',') return null;
            } else {
                next = line.indexOf(',', start);
                if (next < 0) next = line.length();
                end = next;
                int quote = line.indexOf('"', start);
                if (quote >= 0 && quote < end) return null;
            }
            found.add(new String[] {name, line.substring(start, end)});
            at = next + 1;
        }
        return found;
    }

    /**
     * Where the value of the attribute {@code name} is in the tag {@code line}, without
     * its quotes: its first character and the one after its last; null without one.
     */
    private static int[] attributeSpan(String line, String name) {
        int at = line.indexOf(':');
        if (at < 0) return null;
        at++;
        while (at < line.length()) {
            int equals = line.indexOf('=', at);
            if (equals < 0) return null;
            String found = line.substring(at, equals).trim();
            int start = equals + 1;
            int end;
            int next;
            if (start < line.length() && line.charAt(start) == '"') {
                start++;
                end = line.indexOf('"', start);
                if (end < 0) return null;
                next = line.indexOf(',', end);
            } else {
                next = line.indexOf(',', start);
                end = next < 0 ? line.length() : next;
            }
            if (found.equals(name)) return new int[] {start, end};
            if (next < 0) return null;
            at = next + 1;
        }
        return null;
    }

    private static String withAttribute(String line, String attribute, String base, Kind kind,
            Names names) {
        int[] span = attributeSpan(line, attribute);
        if (span == null || span[0] == span[1]) return line;
        String named = name(resolve(base, line.substring(span[0], span[1]).trim()), kind, names);
        return line.substring(0, span[0]) + named + line.substring(span[1]);
    }

    /** The addresses of the playlists and of the pieces {@code text}, read at {@code base}, names. */
    static List<String[]> named(String text, String base) {
        List<String[]> found = new ArrayList<>();
        try {
            rewrite(text, base, (address, kind) -> {
                found.add(new String[] {address, kind.name()});
                return address;
            });
        } catch (ProtectedException ignored) {
            // Whoever reads the playlist for the player will say so.
        }
        return found;
    }

    /**
     * The address {@code reference} stands for in a playlist read at {@code base}. Done on
     * the text, without a parser that would refuse what an address of a sender's own
     * making, or a token in a query, may hold.
     */
    static String resolve(String base, String reference) {
        if (hasScheme(reference)) return reference;
        int schemeEnd = base.indexOf("://");
        if (schemeEnd < 0) return reference;
        int pathStart = base.indexOf('/', schemeEnd + 3);
        int tail = base.length();
        for (int i = schemeEnd + 3; i < base.length(); i++) {
            char c = base.charAt(i);
            if (c == '?' || c == '#') {
                tail = i;
                break;
            }
        }
        if (pathStart < 0 || pathStart > tail) pathStart = tail;
        String origin = base.substring(0, pathStart);
        String path = base.substring(pathStart, tail);
        if (reference.startsWith("//")) return base.substring(0, schemeEnd + 1) + reference;
        if (reference.startsWith("?")) return origin + path + reference;
        if (reference.startsWith("#")) return origin + path;
        int referenceTail = reference.length();
        for (int i = 0; i < reference.length(); i++) {
            char c = reference.charAt(i);
            if (c == '?' || c == '#') {
                referenceTail = i;
                break;
            }
        }
        String referencePath = reference.substring(0, referenceTail);
        String merged = referencePath.startsWith("/") ? referencePath
                : path.substring(0, path.lastIndexOf('/') + 1) + referencePath;
        return origin + withoutDots(merged) + reference.substring(referenceTail);
    }

    private static boolean hasScheme(String reference) {
        for (int i = 0; i < reference.length(); i++) {
            char c = reference.charAt(i);
            if (c == ':') return i > 0;
            boolean letter = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
            if (!(letter || (i > 0 && ((c >= '0' && c <= '9') || c == '+' || c == '-'
                    || c == '.')))) {
                return false;
            }
        }
        return false;
    }

    /** {@code path} without its {@code .} and {@code ..} steps. */
    private static String withoutDots(String path) {
        List<String> kept = new ArrayList<>();
        String[] steps = path.split("/", -1);
        for (int i = 0; i < steps.length; i++) {
            String step = steps[i];
            boolean last = i == steps.length - 1;
            if (step.equals(".")) {
                if (last) kept.add("");
            } else if (step.equals("..")) {
                if (kept.size() > 1) kept.remove(kept.size() - 1);
                if (last) kept.add("");
            } else {
                kept.add(step);
            }
        }
        String joined = String.join("/", kept);
        return joined.startsWith("/") ? joined : "/" + joined;
    }
}
