package tv.mooncast.receiver.media;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * The HTTP a {@link SenderRelay} speaks to its player: the head of a request read and
 * told apart, and the answers written, whole, in part, or sending the player elsewhere.
 * Functions on streams, without state of their own; they serve on the thread of the relay
 * that answers the request.
 */
final class RelayHttp {
    private static final int MAX_HEAD_BYTES = 8 * 1024;

    private RelayHttp() {
    }

    /** One request of the player, as its head says it. */
    static final class Request {
        /** A GET. */
        final boolean get;
        /** A HEAD: answered without a body. */
        final boolean headOnly;
        /** What it asks for; null when its first line names nothing. */
        final String target;
        /** The value of its header {@code Range}, or null without one. */
        final String range;

        private Request(boolean get, boolean headOnly, String target, String range) {
            this.get = get;
            this.headOnly = headOnly;
            this.target = target;
            this.range = range;
        }
    }

    /** The request whose head is {@code head} ({@link #readHead}). */
    static Request request(String head) {
        String[] lines = head.split("\r\n");
        String[] start = lines[0].split(" ");
        boolean get = start.length >= 2 && start[0].equals("GET");
        boolean headOnly = start.length >= 2 && start[0].equals("HEAD");
        String range = null;
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            if (colon > 0 && lines[i].substring(0, colon).trim().equalsIgnoreCase("Range")) {
                range = lines[i].substring(colon + 1).trim();
            }
        }
        return new Request(get, headOnly, start.length >= 2 ? start[1] : null, range);
    }

    /** Writes one answer; with {@code range}, the part of {@code body} it asks for. */
    static void respond(OutputStream out, int status, String reason, String type,
            byte[] body, String range, boolean headOnly) throws IOException {
        int from = 0;
        int to = body.length - 1;
        boolean partial = false;
        if (status == 200 && range != null && range.startsWith("bytes=") && body.length > 0) {
            String[] ends = range.substring(6).split("-", -1);
            try {
                if (ends.length == 2 && !ends[0].isEmpty()) {
                    from = Integer.parseInt(ends[0].trim());
                    if (!ends[1].isEmpty()) to = Math.min(to, Integer.parseInt(ends[1].trim()));
                    partial = true;
                } else if (ends.length == 2 && !ends[1].isEmpty()) {
                    from = Math.max(0, body.length - Integer.parseInt(ends[1].trim()));
                    partial = true;
                }
            } catch (NumberFormatException malformed) {
                partial = false;
                from = 0;
                to = body.length - 1;
            }
            if (partial && (from < 0 || from > to)) {
                String refusal = "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */"
                        + body.length + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
                out.write(refusal.getBytes(StandardCharsets.ISO_8859_1));
                out.flush();
                return;
            }
        }
        int length = to - from + 1;
        StringBuilder head = new StringBuilder(200);
        head.append("HTTP/1.1 ").append(partial ? "206 Partial Content" : status + " " + reason)
                .append("\r\n");
        if (status == 200) {
            head.append("Content-Type: ").append(type == null || type.isEmpty()
                    ? "application/octet-stream" : type.replace('\r', ' ').replace('\n', ' '))
                    .append("\r\n");
            head.append("Accept-Ranges: bytes\r\n");
        }
        if (partial) {
            head.append("Content-Range: bytes ").append(from).append('-').append(to).append('/')
                    .append(body.length).append("\r\n");
        }
        head.append("Content-Length: ").append(length).append("\r\n");
        head.append("Cache-Control: no-store\r\nConnection: close\r\n\r\n");
        out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
        if (!headOnly && length > 0) out.write(body, from, length);
        out.flush();
    }

    /**
     * Answers the player that what it asked for is at {@code address}, which it fetches
     * by itself, with the part it asked for if it asked for one: the request it then
     * makes is its own. Always with the status 302, whichever the sender gave: it is the
     * one the player of the platform was seen to follow, on 15 November 2026.
     */
    static void sendElsewhere(OutputStream out, String address) throws IOException {
        out.write(("HTTP/1.1 302 Found\r\nLocation: " + address + "\r\nContent-Length: 0\r\n"
                + "Cache-Control: no-store\r\nConnection: close\r\n\r\n")
                .getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
    }

    /** The head of one request, without the empty line that ends it; null without one. */
    static String readHead(InputStream in) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream(256);
        int matched = 0;
        byte[] end = {'\r', '\n', '\r', '\n'};
        while (matched < end.length) {
            int next = in.read();
            if (next < 0 || head.size() > MAX_HEAD_BYTES) return null;
            head.write(next);
            matched = next == end[matched] ? matched + 1 : (next == end[0] ? 1 : 0);
        }
        return new String(head.toByteArray(), StandardCharsets.ISO_8859_1).trim();
    }
}
