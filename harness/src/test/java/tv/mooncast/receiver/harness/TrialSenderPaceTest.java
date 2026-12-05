package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.protocol.XmlPlist;

/**
 * The sender of the trials with {@link PlaybackSender#fallBehindWhenAskedTwoAtOnce}, before
 * a receiver of the test's own making that writes its events as it likes: a request for a
 * resource written before the answer to a state event makes it fall behind.
 * The same request written after that answer
 * does not.
 */
public final class TrialSenderPaceTest {
    private static final String ADDRESS = "mlhls://localhost/master.m3u8";
    private static final String OK = "HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n";

    @Rule public final Timeout limit = Timeout.seconds(20);

    @Test public void aRequestWrittenBeforeTheAnswerToAStateMakesItFallBehind()
            throws Exception {
        try (ServerSocket listener = listener()) {
            PlaybackSender sender = new PlaybackSender("127.0.0.1", listener.getLocalPort());
            sender.fallBehindWhenAskedTwoAtOnce(true);
            try (Socket channel = turnAround(listener, sender)) {
                InputStream in = channel.getInputStream();
                OutputStream out = channel.getOutputStream();
                // As the receiver did on 17 November: the loading, then the request 2 ms
                // after, the answer to the loading not written yet.
                out.write(event(state("loading")));
                out.flush();
                Thread.sleep(2);
                out.write(event(request()));
                out.flush();

                assertEquals("the loading is answered", OK, read(in, OK.length()));
                assertTrue(Await.until(sender::fellBehind, 5_000));
                Thread.sleep(300);
                assertEquals("the request is neither answered nor dealt with", 0,
                        in.available());
                assertEquals(List.of(), sender.resourceRequests());

                // The next event is what makes it deal with the request.
                out.write(event(state("playing")));
                out.flush();
                assertEquals(OK, read(in, OK.length()));
                assertTrue(Await.until(() -> sender.resourceRequests().equals(
                        List.of(ADDRESS)), 5_000));
            } finally {
                sender.close();
            }
        }
    }

    @Test public void theSameRequestWrittenAfterThatAnswerIsDealtWithAtOnce() throws Exception {
        try (ServerSocket listener = listener()) {
            PlaybackSender sender = new PlaybackSender("127.0.0.1", listener.getLocalPort());
            sender.fallBehindWhenAskedTwoAtOnce(true);
            try (Socket channel = turnAround(listener, sender)) {
                InputStream in = channel.getInputStream();
                OutputStream out = channel.getOutputStream();
                out.write(event(state("loading")));
                out.flush();
                long writtenNs = System.nanoTime();
                assertEquals(OK, read(in, OK.length()));
                long answeredMs = (System.nanoTime() - writtenNs) / 1_000_000L;
                assertTrue("answered after " + answeredMs + " ms",
                        answeredMs >= PlaybackSender.STATE_ANSWER_MS - 1);
                out.write(event(request()));
                out.flush();
                assertEquals(OK, read(in, OK.length()));
                assertTrue(Await.until(() -> sender.resourceRequests().equals(
                        List.of(ADDRESS)), 5_000));
                assertFalse(sender.fellBehind());
            } finally {
                sender.close();
            }
        }
    }

    private static ServerSocket listener() throws IOException {
        return new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
    }

    /** Has {@code sender} open its channel of events on {@code listener}, and accepts it. */
    private static Socket turnAround(ServerSocket listener, PlaybackSender sender)
            throws Exception {
        Throwable[] failed = new Throwable[1];
        Thread opening = new Thread(() -> {
            try {
                sender.openEvents();
            } catch (Throwable failure) {
                failed[0] = failure;
            }
        }, "test-open");
        opening.start();
        Socket channel = listener.accept();
        String head = "";
        InputStream in = channel.getInputStream();
        while (!head.endsWith("\r\n\r\n")) head += (char) in.read();
        assertTrue(head, head.startsWith("POST /reverse HTTP/1.1\r\n"));
        channel.getOutputStream().write(("HTTP/1.1 101 Switching Protocols\r\n"
                + "Upgrade: PTTH/1.0\r\nConnection: Upgrade\r\nContent-Length: 0\r\n\r\n")
                .getBytes(StandardCharsets.ISO_8859_1));
        channel.getOutputStream().flush();
        opening.join(5_000);
        if (failed[0] != null) throw new AssertionError(failed[0]);
        return channel;
    }

    private static Map<String, Object> state(String state) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("category", "video");
        event.put("sessionID", 1L);
        event.put("state", state);
        return event;
    }

    /** A request for a resource in the form the measured sender answers. */
    private static Map<String, Object> request() {
        Map<String, Object> asked = new LinkedHashMap<>();
        asked.put("FCUP_Response_RequestID", 1L);
        asked.put("FCUP_Response_URL", ADDRESS);
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", "unhandledURLRequest");
        event.put("sessionID", 1L);
        event.put("request", asked);
        return event;
    }

    private static byte[] event(Map<String, Object> said) throws Exception {
        byte[] body = XmlPlist.write(said);
        byte[] head = ("POST /event HTTP/1.1\r\nContent-Type: text/x-apple-plist+xml\r\n"
                + "Content-Length: " + body.length + "\r\n\r\n")
                .getBytes(StandardCharsets.ISO_8859_1);
        byte[] whole = new byte[head.length + body.length];
        System.arraycopy(head, 0, whole, 0, head.length);
        System.arraycopy(body, 0, whole, head.length, body.length);
        return whole;
    }

    private static String read(InputStream in, int length) throws IOException {
        return new String(in.readNBytes(length), StandardCharsets.ISO_8859_1);
    }
}
