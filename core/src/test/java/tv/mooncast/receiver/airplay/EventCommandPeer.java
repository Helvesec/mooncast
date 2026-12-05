package tv.mooncast.receiver.airplay;

import static org.junit.Assert.*;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import tv.mooncast.receiver.protocol.BplistCodec;

/** Fake sender with framing independent of EventMessage. */
final class EventCommandPeer implements AutoCloseable {
    final Socket socket;
    int responseDelayMs;
    private final InputStream input;
    EventCommandPeer(Socket socket) throws Exception {
        this.socket = socket;
        socket.setSoTimeout(3_000);
        input = socket.getInputStream();
    }

    Request request() throws Exception {
        ByteArrayOutputStream header = new ByteArrayOutputStream();
        while (true) {
            int next = input.read();
            if (next < 0) throw new EOFException();
            header.write(next);
            assertTrue("request header limit", header.size() <= 8192);
            byte[] bytes = header.toByteArray();
            int n = bytes.length;
            if (n >= 4 && bytes[n - 4] == 13 && bytes[n - 3] == 10
                    && bytes[n - 2] == 13 && bytes[n - 1] == 10) break;
        }
        String[] lines = header.toString(StandardCharsets.US_ASCII).split("\r\n");
        assertEquals("POST /command RTSP/1.0", lines[0]);
        Map<String, String> fields = new LinkedHashMap<>();
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            assertTrue(colon > 0);
            fields.put(lines[i].substring(0, colon), lines[i].substring(colon + 1).trim());
        }
        assertEquals("application/x-apple-binary-plist", fields.get("Content-Type"));
        int size = Integer.parseInt(fields.get("Content-Length"));
        assertTrue(size > 0 && size <= 65_536);
        byte[] body = new byte[size];
        for (int i = 0; i < size; i++) {
            int value = input.read();
            if (value < 0) throw new EOFException();
            body[i] = (byte) value;
        }
        assertEquals("bplist00", new String(body, 0, 8, StandardCharsets.US_ASCII));
        return new Request(fields.get("CSeq"), BplistCodec.readTreeDictionary(body));
    }

    /** Native acknowledgement: no sequence header and no body. */
    void reply() throws Exception { reply(200, null, new byte[0]); }

    void reply(int status, String sequence, byte[] body) throws Exception {
        reply(status, sequence, body, "OK");
    }

    void reply(int status, String sequence, byte[] body, String reason) throws Exception {
        if (responseDelayMs > 0) Thread.sleep(responseDelayMs);
        ByteArrayOutputStream message = new ByteArrayOutputStream();
        message.write(("RTSP/1.0 " + status + " " + reason + "\r\n"
                + (sequence == null ? "" : "CSeq: " + sequence + "\r\n")
                + "Content-Length: " + body.length + "\r\n\r\n")
                .getBytes(StandardCharsets.US_ASCII));
        message.write(body);
        send(message.toByteArray());
    }

    void send(byte[] bytes) throws Exception {
        // Fragment headers and bodies independently of the receiver's reads.
        for (int offset = 0; offset < bytes.length; offset += 3) {
            int size = Math.min(3, bytes.length - offset);
            socket.getOutputStream().write(bytes, offset, size);
        }
        socket.getOutputStream().flush();
    }

    void silent() throws Exception {
        socket.setSoTimeout(80);
        try { assertThrows(SocketTimeoutException.class, () -> input.read()); }
        finally { socket.setSoTimeout(3_000); }
    }

    @Override public void close() throws IOException { socket.close(); }

    record Request(String sequence, Map<String, Object> body) {}
}
