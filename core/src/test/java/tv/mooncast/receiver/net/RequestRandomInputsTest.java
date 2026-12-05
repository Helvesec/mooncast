package tv.mooncast.receiver.net;

import static org.junit.Assert.assertTrue;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import tv.mooncast.receiver.RandomInputs;

/** The reader of requests fed at random: see {@link RandomInputs}. */
public final class RequestRandomInputsTest {
    private static final int MAX_BODY = 4096;

    private static byte[] wire(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }

    /** What senders write, in both protocols, with and without a body, one and several. */
    private static final byte[][] REQUESTS = {
        wire("GET /info RTSP/1.0\r\nCSeq: 1\r\nUser-Agent: AirPlay/860.7.1\r\n\r\n"),
        wire("SETUP rtsp://192.0.2.7/4242424242 RTSP/1.0\r\nCSeq: 5\r\n"
                + "Content-Type: application/x-apple-binary-plist\r\nContent-Length: 12\r\n\r\n"
                + "bplist00Ð\u0008\u0000\u0000"),
        wire("POST /pair-verify HTTP/1.1\r\nContent-Length: 4\r\n\r\n\u0001\u0000\u0000\u0000"
                + "POST /feedback RTSP/1.0\r\nCSeq: 9\r\n\r\n"),
        wire("\r\n\r\nSET_PARAMETER rtsp://192.0.2.7/1 RTSP/1.0\r\nCSeq: 6\r\n"
                + "Content-Type: text/parameters\r\ncontent-length:  19 \r\n\r\n"
                + "volume: -11.500000\n"),
        wire("POST /scrub?position=12.5 HTTP/1.1\r\nX-Apple-Session-ID: 1b-2c\r\n"
                + "Content-Length: 0\r\n\r\n"),
        wire("PUT /photo HTTP/1.1\nX-Apple-AssetKey: k\nContent-Length: 3\n\nabc"),
        wire("OPTIONS * RTSP/1.0\r\nCSeq: 0\r\nContent-Length: 99999999999\r\n\r\n"),
    };

    @Test public void whateverIsWrittenToItARequestIsReadOrRefusedAsTheReaderSays()
            throws Exception {
        RandomInputs.Fed fed = RandomInputs.feed("the reader of requests", 30_000,
                RandomInputs.from(REQUESTS), IOException.class, input -> {
                    // Its own buffer is 64 KiB for each reader: a small one is given.
                    HttpRequestReader reader = new HttpRequestReader(new BufferedInputStream(
                            new ByteArrayInputStream(input), 256), MAX_BODY);
                    for (HttpRequest request = reader.read(); request != null;
                            request = reader.read()) {
                        // What the receiver then does with any request.
                        request.path();
                        request.query();
                        HttpResponse.ok().encode(request, "AirTunes/0");
                    }
                });
        assertTrue("some are read and some refused: " + fed,
                fed.refused > 0 && fed.refused < fed.inputs);
    }
}
