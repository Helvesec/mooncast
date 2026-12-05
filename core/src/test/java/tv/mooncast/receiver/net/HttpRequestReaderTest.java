package tv.mooncast.receiver.net;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.ProtocolException;
import java.nio.charset.StandardCharsets;
import org.junit.Test;

public final class HttpRequestReaderTest {
    private static final int MAX_BODY = 64;

    @Test public void readsARequestWhoseBytesArriveAFewAtATime() throws Exception {
        String wire = "SETUP rtsp://10.0.0.2/1234?probe=1 RTSP/1.0\r\n"
                + "CSeq: 7\r\n"
                + "content-TYPE:  application/x-apple-binary-plist \r\n"
                + "Content-Length: 5\r\n"
                + "\r\n"
                + "hello";
        for (int chunk = 1; chunk <= 7; chunk++) {
            HttpRequestReader reader = new HttpRequestReader(new Trickle(wire, chunk), MAX_BODY);
            HttpRequest request = reader.read();
            assertEquals("SETUP", request.method());
            assertEquals("rtsp://10.0.0.2/1234?probe=1", request.target());
            assertEquals("/1234", request.path());
            assertEquals("probe=1", request.query());
            assertEquals("RTSP/1.0", request.version());
            assertTrue(request.isRtsp());
            assertEquals("7", request.header("cseq"));
            assertEquals("application/x-apple-binary-plist", request.header("Content-Type"));
            assertArrayEquals(bytes("hello"), request.body());
            assertNull("end of stream after the request, chunk " + chunk, reader.read());
        }
    }

    @Test public void readsConsecutiveRequestsAndLeavesEachBodyToItsRequest() throws Exception {
        HttpRequestReader reader = reader("POST /a HTTP/1.1\r\nContent-Length: 3\r\n\r\nabc"
                + "GET /info HTTP/1.1\r\n\r\n"
                + "POST /b HTTP/1.1\r\nContent-Length: 0\r\n\r\n"
                + "POST /c HTTP/1.1\r\nContent-Length: 2\r\n\r\nxy");
        HttpRequest first = reader.read();
        assertEquals("/a", first.path());
        assertArrayEquals(bytes("abc"), first.body());
        HttpRequest second = reader.read();
        assertEquals("GET", second.method());
        assertFalse(second.isRtsp());
        assertEquals(0, second.body().length);
        assertEquals("", second.query());
        assertEquals(0, reader.read().body().length);
        assertArrayEquals(bytes("xy"), reader.read().body());
        assertNull(reader.read());
    }

    @Test public void skipsBlankLinesBeforeARequest() throws Exception {
        HttpRequestReader reader = reader("\r\n\r\n\r\nOPTIONS * RTSP/1.0\r\nCSeq: 1\r\n\r\n"
                + "\r\nOPTIONS * RTSP/1.0\r\nCSeq: 2\r\n\r\n");
        assertEquals("1", reader.read().header("CSeq"));
        assertEquals("2", reader.read().header("CSeq"));
        assertNull(reader.read());
    }

    @Test public void acceptsBareLineFeeds() throws Exception {
        HttpRequest request = reader("GET /info HTTP/1.1\nHost: tv\nContent-Length: 1\n\nz").read();
        assertEquals("tv", request.header("host"));
        assertArrayEquals(bytes("z"), request.body());
    }

    @Test public void endOfStreamBetweenRequestsIsNotAnError() throws Exception {
        assertNull(reader("").read());
    }

    @Test public void endOfStreamAfterAStrayBlankLineIsNotAnError() throws Exception {
        HttpRequestReader reader = reader("GET /info HTTP/1.1\r\n\r\n\r\n");
        assertEquals("/info", reader.read().path());
        assertNull("a line end after the last request is not the start of another",
                reader.read());
        assertNull(reader("\r\n").read());
        assertNull(reader("\n\r\n\r").read());
    }

    @Test public void endOfStreamInsideAHeadIsAnError() {
        assertThrows(EOFException.class, () -> reader("GET /info HTTP/1.1\r\nHost: t").read());
        assertThrows(EOFException.class, () -> reader("GET /info HTTP/1.1\r\n").read());
    }

    @Test public void endOfStreamInsideABodyIsAnError() {
        assertThrows(EOFException.class,
                () -> reader("POST /a HTTP/1.1\r\nContent-Length: 4\r\n\r\nabc").read());
    }

    @Test public void bodyAtTheLimitIsReadAndOneByteMoreIsRefused() throws Exception {
        String body = "x".repeat(MAX_BODY);
        assertEquals(MAX_BODY, reader("POST /a HTTP/1.1\r\nContent-Length: " + MAX_BODY
                + "\r\n\r\n" + body).read().body().length);
        assertThrows(ProtocolException.class, () -> reader("POST /a HTTP/1.1\r\nContent-Length: "
                + (MAX_BODY + 1) + "\r\n\r\n" + body + "x").read());
    }

    @Test public void unreadableContentLengthIsRefused() {
        for (String length : new String[] {"-1", "ten", "99999999999", "", "+5x", "1 2"}) {
            assertThrows("Content-Length: " + length, ProtocolException.class,
                    () -> reader("POST /a HTTP/1.1\r\nContent-Length: " + length + "\r\n\r\n")
                            .read());
        }
    }

    /**
     * A body larger than the reader takes was refused as a malformed request is, with
     * nothing to answer it by: the refusal now carries the head, read before any byte of
     * the body, and tells a length that is too large from one that is none.
     */
    @Test public void aBodyTooLargeIsRefusedWithItsHeadAndBeforeAByteOfItIsRead()
            throws Exception {
        String thousandDigits = "9".repeat(1000);
        for (String length : new String[] {String.valueOf(MAX_BODY + 1), "2147483647",
                "2147483648", "99999999999", thousandDigits}) {
            HttpRequestReader reader = reader("SET_PARAMETER rtsp://h/7?x RTSP/1.0\r\n"
                    + "CSeq: 12\r\nContent-Length: " + length + "\r\n\r\nbody");
            BodyTooLargeException refused = assertThrows("Content-Length: " + length,
                    BodyTooLargeException.class, reader::read);
            assertEquals("SET_PARAMETER", refused.head().method());
            assertEquals("/7", refused.head().path());
            assertEquals("RTSP/1.0", refused.head().version());
            assertEquals("12", refused.head().header("CSeq"));
            assertEquals(0, refused.head().body().length);
            assertEquals(length.length() <= 20 ? length : "9".repeat(20) + "...",
                    refused.announced());
            assertEquals("the body is still there to be read", 4,
                    reader.stream().available());
        }
        for (String none : new String[] {"-1", "ten", ""}) {
            ProtocolException malformed = assertThrows(ProtocolException.class,
                    () -> reader("POST /a HTTP/1.1\r\nContent-Length: " + none + "\r\n\r\n")
                            .read());
            assertFalse("Content-Length: " + none, malformed instanceof BodyTooLargeException);
        }
    }

    @Test public void headOverSixteenKilobytesIsRefused() {
        String padding = "X-Padding: " + "p".repeat(1000) + "\r\n";
        assertThrows(ProtocolException.class,
                () -> reader("GET /info HTTP/1.1\r\n" + padding.repeat(17) + "\r\n").read());
    }

    @Test public void malformedRequestLineOrHeaderIsRefused() {
        assertThrows(ProtocolException.class, () -> reader("GET /info\r\n\r\n").read());
        assertThrows(ProtocolException.class,
                () -> reader("GET /info HTTP/1.1 extra\r\n\r\n").read());
        assertThrows(ProtocolException.class,
                () -> reader("GET /info HTTP/1.1\r\nno colon here\r\n\r\n").read());
        assertThrows(ProtocolException.class,
                () -> reader("GET /info HTTP/1.1\r\n: no name\r\n\r\n").read());
    }

    @Test public void pathOfAnAbsoluteTargetWithoutPathIsTheRoot() throws Exception {
        assertEquals("/", reader("OPTIONS rtsp://10.0.0.2 RTSP/1.0\r\n\r\n").read().path());
    }

    private static HttpRequestReader reader(String wire) {
        return new HttpRequestReader(new ByteArrayInputStream(bytes(wire)), MAX_BODY);
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }

    /** A connection that delivers at most {@code chunk} bytes per read, as a slow network does. */
    private static final class Trickle extends InputStream {
        private final byte[] data;
        private final int chunk;
        private int offset;

        Trickle(String wire, int chunk) {
            this.data = bytes(wire);
            this.chunk = chunk;
        }

        @Override public int read() {
            return offset < data.length ? data[offset++] & 0xff : -1;
        }

        @Override public int read(byte[] target, int at, int length) throws IOException {
            if (offset >= data.length) return -1;
            int count = Math.min(Math.min(chunk, length), data.length - offset);
            System.arraycopy(data, offset, target, at, count);
            offset += count;
            return count;
        }
    }
}
