package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.Test;

public final class EventMessageTest {
    @Test public void repliesAndRequestsRemainSeparateWithFragmentedInput() throws Exception {
        byte[] body = new byte[] {0, 1, (byte) 255, '\r', '\n'};
        ByteArrayOutputStream wire = new ByteArrayOutputStream();
        wire.write(ascii("RTSP/1.1 204 private-fixture\r\nCSeq: 37\r\nContent-Length: 5\r\n\r\n"));
        wire.write(body);
        wire.write(ascii("POST /command RTSP/1.0\r\nContent-Length: 0\r\n\r\n"));
        ByteArrayInputStream input = new ByteArrayInputStream(wire.toByteArray()) {
            @Override public synchronized int read(byte[] into, int offset, int count) {
                return super.read(into, offset, Math.min(1, count));
            }
        };

        EventMessage reply = EventMessage.read(input);
        assertFalse(reply.command);
        assertEquals(204, reply.status);
        assertEquals("37", reply.sequence);
        assertArrayEquals(body, reply.body);
        EventMessage request = EventMessage.read(input);
        assertTrue(request.command);
        assertEquals(0, request.status);
        assertNull(request.sequence);
        assertEquals(0, request.body.length);
        assertNull(EventMessage.read(input));
    }

    @Test public void emptyRepliesNeedNeitherSequenceNorContentLength() throws Exception {
        EventMessage reply = read("RTSP/1.0 200 OK\r\n\r\n");
        assertEquals(200, reply.status);
        assertNull(reply.sequence);
        assertEquals(0, reply.body.length);
        assertEquals("18", read("RTSP/1.0 400 Refused\r\ncSeQ: 18\r\n"
                + "cOnTeNt-LeNgTh: 0\r\n\r\n").sequence);
    }

    @Test public void onlyKnownStatusAndRequestSyntaxIsAccepted() throws Exception {
        assertTrue(read("POST /command RTSP/1.1\r\n\r\n").command);
        assertTrue(read("POST /command HTTP/1.1\r\n\r\n").command);
        for (String line : new String[] {"", "HTTP/1.1 200 OK", "RTSP/1.0 999 private-fixture",
                "RTSP/1.0 20 OK", "RTSP/1.0 200 OK\nprivate-fixture",
                "GET /private-fixture RTSP/1.0"}) {
            IOException error = assertThrows(IOException.class, () -> read(line + "\r\n\r\n"));
            assertEquals("status_line", EventReadException.kind(error));
            assertFalse(error.getMessage().contains("private-fixture"));
        }
    }

    @Test public void malformedAndAmbiguousLengthsAndSequencesAreRefused() {
        for (String headers : new String[] {"Content-Length: 65537\r\n",
                "Content-Length: 99999999999999999999\r\n", "Content-Length: -1\r\n",
                "Content-Length: 0\r\nContent-Length: 0\r\n", "Content-Length : 0\r\n",
                "Content-Length: private-fixture\r\n", "CSeq: private-fixture\r\n",
                "CSeq: 10000000000\r\n", "CSeq: -1\r\n", "CSeq: 1\r\nCSeq: 1\r\n",
                "Transfer-Encoding: chunked\r\n", "private-fixture\r\n"}) {
            IOException error = assertThrows(IOException.class,
                    () -> read("RTSP/1.0 200 OK\r\n" + headers + "\r\n"));
            assertEquals("header", EventReadException.kind(error));
            assertFalse(error.getMessage().contains("private-fixture"));
        }
    }

    @Test public void messageSizeLimitsApplyBeforeAllocatingOrWaitingForBodies() throws Exception {
        byte[] body = new byte[EventMessage.MAX_BODY];
        ByteArrayOutputStream wire = new ByteArrayOutputStream();
        wire.write(ascii("RTSP/1.0 200 OK\r\nContent-Length: 65536\r\n\r\n"));
        wire.write(body);
        assertArrayEquals(body, EventMessage.read(new ByteArrayInputStream(wire.toByteArray())).body);
        IOException error = assertThrows(IOException.class, () -> read("RTSP/1.0 200 OK\r\nX-Test: "
                + "x".repeat(8192) + "\r\n\r\n"));
        assertEquals("header", EventReadException.kind(error));
    }

    @Test public void truncatedHeadersAndBodiesAreNotCleanPeerClosures() {
        assertThrows(EOFException.class, () -> read("RTSP/1.0 200 OK\r\n"));
        assertThrows(EOFException.class,
                () -> read("RTSP/1.0 200 OK\r\nContent-Length: 2\r\n\r\nx"));
    }

    private static EventMessage read(String wire) throws IOException {
        return EventMessage.read(new ByteArrayInputStream(ascii(wire)));
    }

    private static byte[] ascii(String value) { return value.getBytes(StandardCharsets.US_ASCII); }
}
