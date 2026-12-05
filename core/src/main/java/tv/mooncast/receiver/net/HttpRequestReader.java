package tv.mooncast.receiver.net;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.ProtocolException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Reads consecutive requests from one connection. Only {@code Content-Length} bodies exist in AirPlay. */
public final class HttpRequestReader {
    private static final int MAX_HEAD_BYTES = 16 * 1024;

    private final InputStream in;
    private final int maxBodyBytes;
    /** Where room for a body is taken before its array is made. */
    private final BodyBudget budget;
    /** Closes the connection when the room of a body it is slow to send goes to another. */
    private final Runnable cut;
    /** The room held for the body of the request read last, or null. */
    private BodyBudget.Room held;

    /** A reader that shares the room for its bodies with nobody. */
    public HttpRequestReader(InputStream in, int maxBodyBytes) {
        this(in, maxBodyBytes, new BodyBudget(Long.MAX_VALUE), null);
    }

    /** A reader whose connection is never cut for the room of a body: see the other form. */
    public HttpRequestReader(InputStream in, int maxBodyBytes, BodyBudget budget) {
        this(in, maxBodyBytes, budget, null);
    }

    /**
     * A reader whose bodies share {@code budget} with those of other connections: a body
     * there is no room for is refused as one that is too large. The room a body took is
     * held until {@link #release} or the next {@link #read}; {@code cut}, which closes the
     * connection, is run if that room is taken away while the body is still arriving
     * ({@link BodyBudget#take}), and may be null for a connection that is not to be cut.
     */
    public HttpRequestReader(InputStream in, int maxBodyBytes, BodyBudget budget, Runnable cut) {
        this.in = in instanceof BufferedInputStream ? in : new BufferedInputStream(in, 64 * 1024);
        this.maxBodyBytes = maxBodyBytes;
        this.budget = budget;
        this.cut = cut;
    }

    /**
     * Gives back the room held for the body of the request read last: for when that request
     * is answered, and for when the connection ends.
     */
    public void release() {
        if (held != null) held.giveBack();
        held = null;
    }

    /** The buffered stream, for a protocol that takes the connection over after an upgrade. */
    public InputStream stream() { return in; }

    /** Returns the next request, or null when the peer closed the connection between requests. */
    public HttpRequest read() throws IOException {
        release();
        String head = readHead();
        if (head == null) return null;
        String[] lines = head.split("\r?\n");
        String[] start = lines[0].split(" ");
        if (start.length != 3) throw new ProtocolException("Malformed request line");
        Map<String, String> headers = new LinkedHashMap<>();
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            if (colon <= 0) throw new ProtocolException("Malformed header line");
            headers.put(lines[i].substring(0, colon).trim().toLowerCase(Locale.ROOT),
                    lines[i].substring(colon + 1).trim());
        }
        return new HttpRequest(start[0], start[1], start[2], headers,
                readBody(start, headers));
    }

    private String readHead() throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream(512);
        int newlines = 0;
        while (true) {
            int next = in.read();
            if (next < 0) {
                // Line ends alone are no request: a peer may send one after its last request.
                if (text(head).trim().isEmpty()) return null;
                throw new EOFException("Connection closed inside a request head");
            }
            if (next == '\n') {
                // A blank line ends the head; stray blank lines before a request are skipped.
                if (++newlines == 2) {
                    if (text(head).trim().isEmpty()) {
                        head.reset();
                        newlines = 0;
                        continue;
                    }
                    break;
                }
            } else if (next != '\r') {
                newlines = 0;
            }
            head.write(next);
            if (head.size() > MAX_HEAD_BYTES) throw new ProtocolException("Request head too large");
        }
        return text(head).trim();
    }

    /** Through String: ByteArrayOutputStream.toString(Charset) does not exist before Android 13. */
    private static String text(ByteArrayOutputStream head) {
        return new String(head.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    /**
     * Reads the body the head announces. One that is larger than this reader takes is
     * refused by {@link BodyTooLargeException} before a byte of it is read: whoever
     * answers the request then has its head to answer.
     */
    private byte[] readBody(String[] start, Map<String, String> headers) throws IOException {
        String declared = headers.get("content-length");
        if (declared == null) return new byte[0];
        int length;
        try {
            length = Integer.parseInt(declared);
        } catch (NumberFormatException malformed) {
            // Digits alone that no int holds are a length all the same, and too large.
            if (declared.isEmpty() || !declared.chars().allMatch(c -> c >= '0' && c <= '9')) {
                throw new ProtocolException("Malformed Content-Length");
            }
            length = Integer.MAX_VALUE;
        }
        if (length < 0) throw new ProtocolException("Malformed Content-Length");
        if (length > maxBodyBytes) {
            throw new BodyTooLargeException(new HttpRequest(start[0], start[1], start[2],
                    headers, new byte[0]), declared);
        }
        BodyBudget.Received received;
        try {
            received = budget.receive(in, length, cut);
        } catch (EOFException ended) {
            throw new EOFException("Connection closed inside a request body");
        }
        held = received.room;
        return received.body;
    }
}
