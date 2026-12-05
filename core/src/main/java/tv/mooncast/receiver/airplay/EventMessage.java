package tv.mooncast.receiver.airplay;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** A bounded event request or reply. Untrusted status text and headers are never exposed. */
final class EventMessage {
    static final int MAX_BODY = 64 * 1024;
    private static final int MAX_HEAD = 8192;
    private static final byte[] HEAD_END = {'\r', '\n', '\r', '\n'};
    final int status;
    final boolean command;
    final String sequence;
    final byte[] body;

    private EventMessage(int status, boolean command, String sequence, byte[] body) {
        this.status = status;
        this.command = command;
        this.sequence = sequence;
        this.body = body;
    }

    static EventMessage read(InputStream in) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int end = 0;
        while (end != HEAD_END.length) {
            int next = in.read();
            if (next < 0) {
                if (head.size() == 0) return null;
                throw new EOFException();
            }
            head.write(next);
            if (head.size() > MAX_HEAD) throw new EventReadException(EventReadException.Kind.HEADER);
            end = next == HEAD_END[end] ? end + 1 : next == '\r' ? 1 : 0;
        }
        String[] lines = new String(head.toByteArray(), StandardCharsets.US_ASCII).split("\r\n");
        if (lines.length == 0) {
            throw new EventReadException(EventReadException.Kind.STATUS_LINE);
        }
        boolean command = lines[0].equals("POST /command RTSP/1.0")
                || lines[0].equals("POST /command RTSP/1.1")
                || lines[0].equals("POST /command HTTP/1.1");
        int status = 0;
        if (!command) {
            if (!lines[0].matches("RTSP/1\\.[01] [1-5][0-9][0-9]( [\\x20-\\x7e]*)?")) {
                throw new EventReadException(EventReadException.Kind.STATUS_LINE);
            }
            status = Integer.parseInt(lines[0].substring(9, 12));
        }
        int length = 0;
        boolean lengthSeen = false;
        String sequence = null;
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            if (colon <= 0 || !lines[i].substring(0, colon)
                    .matches("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) {
                throw new EventReadException(EventReadException.Kind.HEADER);
            }
            String key = lines[i].substring(0, colon).toLowerCase(Locale.ROOT);
            String value = lines[i].substring(colon + 1).trim();
            if (key.equals("content-length")) {
                if (lengthSeen || !value.matches("[0-9]{1,6}")) {
                    throw new EventReadException(EventReadException.Kind.HEADER);
                }
                lengthSeen = true;
                length = Integer.parseInt(value);
                if (length > MAX_BODY) throw new EventReadException(EventReadException.Kind.HEADER);
            } else if (key.equals("cseq")) {
                if (sequence != null || !value.matches("[0-9]{1,10}")) {
                    throw new EventReadException(EventReadException.Kind.HEADER);
                }
                sequence = value;
            } else if (key.equals("transfer-encoding")) {
                throw new EventReadException(EventReadException.Kind.HEADER);
            }
        }
        byte[] body = new byte[length];
        int offset = 0;
        while (offset < body.length) {
            int count = in.read(body, offset, body.length - offset);
            if (count < 0) throw new EOFException();
            if (count == 0) continue;
            offset += count;
        }
        return new EventMessage(status, command, sequence, body);
    }
}
