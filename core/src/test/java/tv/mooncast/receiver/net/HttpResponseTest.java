package tv.mooncast.receiver.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.junit.Test;

public final class HttpResponseTest {
    @Test public void answersAnRtspRequestInRtspWithItsSequenceNumber() throws Exception {
        HttpRequest request = request("RECORD rtsp://tv/1 RTSP/1.0\r\ncseq: 12\r\n\r\n");
        String wire = text(HttpResponse.ok().header("Audio-Latency", "0").encode(request, "Tv/1"));
        assertEquals("RTSP/1.0 200 OK\r\n"
                + "CSeq: 12\r\n"
                + "Server: Tv/1\r\n"
                + "Audio-Latency: 0\r\n"
                + "Content-Length: 0\r\n\r\n", wire);
    }

    @Test public void answersAnHttpRequestInHttpWithoutASequenceNumber() throws Exception {
        HttpRequest request = request("GET /info HTTP/1.1\r\n\r\n");
        byte[] body = {0, 1, 2, (byte) 0xff, '\r', '\n'};
        byte[] wire = HttpResponse.ok().body("application/octet-stream", body)
                .encode(request, "Tv/1");
        String head = "HTTP/1.1 200 OK\r\n"
                + "Server: Tv/1\r\n"
                + "Content-Type: application/octet-stream\r\n"
                + "Content-Length: 6\r\n\r\n";
        assertEquals(head, text(wire).substring(0, head.length()));
        assertEquals(head.length() + body.length, wire.length);
        for (int i = 0; i < body.length; i++) assertEquals(body[i], wire[head.length() + i]);
    }

    @Test public void carriesItsStatusReasonAndWhetherTheConnectionCloses() throws Exception {
        HttpRequest request = request("SETUP rtsp://tv/1 RTSP/1.0\r\nCSeq: 3\r\n\r\n");
        HttpResponse refused = HttpResponse.status(403, "Forbidden").closeConnection();
        assertEquals(403, refused.status());
        assertTrue(refused.closesConnection());
        assertTrue(text(refused.encode(request, "Tv/1")).startsWith("RTSP/1.0 403 Forbidden\r\n"));
        assertFalse(HttpResponse.ok().closesConnection());
        assertEquals(200, HttpResponse.ok().status());
    }

    @Test public void aHeaderSetTwiceKeepsItsLastValue() throws Exception {
        HttpRequest request = request("OPTIONS * RTSP/1.0\r\nCSeq: 1\r\n\r\n");
        String wire = text(HttpResponse.ok().header("Public", "A").header("Public", "B")
                .encode(request, "Tv/1"));
        assertTrue(wire.contains("Public: B\r\n"));
        assertFalse(wire.contains("Public: A\r\n"));
    }

    private static HttpRequest request(String wire) throws Exception {
        return new HttpRequestReader(new ByteArrayInputStream(
                wire.getBytes(StandardCharsets.ISO_8859_1)), 16).read();
    }

    private static String text(byte[] wire) {
        return new String(wire, StandardCharsets.ISO_8859_1);
    }
}
