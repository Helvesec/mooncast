package tv.mooncast.receiver.harness;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The sender's end of the control connection: one request, then its reply, in turn. Requests
 * come from several threads (the periodic feedback runs beside everything else), so each
 * exchange holds the connection until its reply is read.
 */
final class RtspClient implements Closeable {
    private static final int MAX_HEAD_BYTES = 16 * 1024;
    private static final int MAX_BODY_BYTES = 4 * 1024 * 1024;

    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;
    private final String userAgent;
    private int sequence;

    RtspClient(Socket socket, String userAgent) throws IOException {
        this.socket = socket;
        this.in = new BufferedInputStream(socket.getInputStream(), 16 * 1024);
        this.out = socket.getOutputStream();
        this.userAgent = userAgent;
    }

    /** Sends one request and returns its reply, whatever its status. */
    RtspReply exchange(String method, String target, String contentType, byte[] body)
            throws IOException {
        return exchange(method, target, contentType, body, new String[0]);
    }

    /** As {@link #exchange}, with more header lines, each a name, a colon and a value. */
    synchronized RtspReply exchange(String method, String target, String contentType, byte[] body,
            String[] headerLines) throws IOException {
        StringBuilder head = new StringBuilder(256);
        head.append(method).append(' ').append(target).append(" RTSP/1.0\r\n");
        head.append("CSeq: ").append(++sequence).append("\r\n");
        head.append("User-Agent: ").append(userAgent).append("\r\n");
        for (String line : headerLines) head.append(line).append("\r\n");
        if (body != null) {
            head.append("Content-Type: ").append(contentType).append("\r\n");
            head.append("Content-Length: ").append(body.length).append("\r\n");
        }
        head.append("\r\n");
        out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
        if (body != null) out.write(body);
        out.flush();
        RtspReply reply = readReply();
        String echoed = reply.header("CSeq");
        if (echoed == null || !echoed.equals(Integer.toString(sequence))) {
            throw new SenderException(SenderException.Reason.MALFORMED_REPLY,
                    method + " " + target + ": reply carries CSeq " + echoed + ", not " + sequence);
        }
        return reply;
    }

    /** As {@link #exchange}, for a request that must succeed. */
    RtspReply request(String method, String target, String contentType, byte[] body)
            throws IOException {
        return request(method, target, contentType, body, new String[0]);
    }

    /** As {@link #request}, with more header lines. */
    RtspReply request(String method, String target, String contentType, byte[] body,
            String[] headerLines) throws IOException {
        RtspReply reply = exchange(method, target, contentType, body, headerLines);
        if (reply.status() != 200) {
            throw SenderException.refused(method, target, reply.status());
        }
        return reply;
    }

    /**
     * Waits for the receiver to close the connection, which it does after ending a session.
     * Returns false if it sent something instead, or did nothing for {@code timeoutMs}.
     */
    synchronized boolean awaitClosed(int timeoutMs) throws IOException {
        socket.setSoTimeout(timeoutMs);
        try {
            return in.read() < 0;
        } catch (SocketTimeoutException stillOpen) {
            return false;
        } catch (SocketException reset) {
            return true;
        } finally {
            if (!socket.isClosed()) socket.setSoTimeout(0);
        }
    }

    private RtspReply readReply() throws IOException {
        String[] lines = readHead().split("\r\n");
        String[] start = lines[0].split(" ", 3);
        int status;
        try {
            status = start.length < 2 ? -1 : Integer.parseInt(start[1]);
        } catch (NumberFormatException malformed) {
            status = -1;
        }
        if (status < 0 || !start[0].equals("RTSP/1.0")) {
            throw new SenderException(SenderException.Reason.MALFORMED_REPLY,
                    "Status line \"" + lines[0] + "\"");
        }
        Map<String, String> headers = new LinkedHashMap<>();
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            if (colon <= 0) {
                throw new SenderException(SenderException.Reason.MALFORMED_REPLY,
                        "Header line \"" + lines[i] + "\"");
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
                        "Control connection closed where a reply was expected");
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
                    "Control connection closed inside a reply body");
        }
        return body;
    }

    @Override public void close() throws IOException {
        socket.close();
    }
}
