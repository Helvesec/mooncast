package tv.mooncast.receiver.harness;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The sender's end of a connection that carries media requests: plain HTTP/1.1, one request
 * then its reply, with no sequence number, which is how a sender asks for a video to be
 * played where it asks for mirroring in RTSP.
 */
final class HttpClient implements Closeable {
    private static final int MAX_HEAD_BYTES = 16 * 1024;
    private static final int MAX_BODY_BYTES = 4 * 1024 * 1024;

    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;
    private final String userAgent;

    HttpClient(Socket socket, String userAgent) throws IOException {
        this.socket = socket;
        this.in = new BufferedInputStream(socket.getInputStream(), 16 * 1024);
        this.out = socket.getOutputStream();
        this.userAgent = userAgent;
    }

    /** The buffered stream, for the reader of what the receiver sends after an upgrade. */
    InputStream stream() { return in; }

    OutputStream output() { return out; }

    /** Sends one request and returns its reply, whatever its status. */
    synchronized RtspReply exchange(String method, String target, Map<String, String> headers,
            String contentType, byte[] body) throws IOException {
        StringBuilder head = new StringBuilder(256);
        head.append(method).append(' ').append(target).append(" HTTP/1.1\r\n");
        head.append("User-Agent: ").append(userAgent).append("\r\n");
        for (Map.Entry<String, String> header : headers.entrySet()) {
            head.append(header.getKey()).append(": ").append(header.getValue()).append("\r\n");
        }
        if (contentType != null) head.append("Content-Type: ").append(contentType).append("\r\n");
        head.append("Content-Length: ").append(body == null ? 0 : body.length).append("\r\n\r\n");
        out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
        if (body != null) out.write(body);
        out.flush();
        return readReply(method + " " + target);
    }

    private RtspReply readReply(String request) throws IOException {
        String[] lines = readHead().split("\r\n");
        String[] start = lines[0].split(" ", 3);
        int status;
        try {
            status = start.length < 2 ? -1 : Integer.parseInt(start[1]);
        } catch (NumberFormatException malformed) {
            status = -1;
        }
        // A receiver answers in the protocol it was asked in.
        if (status < 0 || !start[0].equals("HTTP/1.1")) {
            throw new SenderException(SenderException.Reason.MALFORMED_REPLY,
                    request + ": status line \"" + lines[0] + "\"");
        }
        Map<String, String> headers = new LinkedHashMap<>();
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            if (colon <= 0) {
                throw new SenderException(SenderException.Reason.MALFORMED_REPLY,
                        request + ": header line \"" + lines[i] + "\"");
            }
            headers.put(lines[i].substring(0, colon).trim().toLowerCase(Locale.ROOT),
                    lines[i].substring(colon + 1).trim());
        }
        return new RtspReply(status, headers, readBody(headers.get("content-length")));
    }

    private String readHead() throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream(256);
        int matched = 0;
        byte[] end = {'\r', '\n', '\r', '\n'};
        while (matched < end.length) {
            int next = in.read();
            if (next < 0) {
                throw new SenderException(SenderException.Reason.CONNECTION_CLOSED,
                        "Connection closed where a reply was expected");
            }
            head.write(next);
            matched = next == end[matched] ? matched + 1 : (next == end[0] ? 1 : 0);
            if (head.size() > MAX_HEAD_BYTES) {
                throw new SenderException(SenderException.Reason.MALFORMED_REPLY,
                        "Reply head too large");
            }
        }
        return head.toString(StandardCharsets.ISO_8859_1.name()).trim();
    }

    private byte[] readBody(String declared) throws IOException {
        if (declared == null) return new byte[0];
        int length;
        try {
            length = Integer.parseInt(declared);
        } catch (NumberFormatException malformed) {
            length = -1;
        }
        if (length < 0 || length > MAX_BODY_BYTES) {
            throw new SenderException(SenderException.Reason.MALFORMED_REPLY,
                    "Content-Length \"" + declared + "\"");
        }
        byte[] body = in.readNBytes(length);
        if (body.length != length) {
            throw new SenderException(SenderException.Reason.CONNECTION_CLOSED,
                    "Connection closed inside a reply body");
        }
        return body;
    }

    @Override public void close() throws IOException {
        socket.close();
    }
}
