package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.net.HttpRequest;
import tv.mooncast.receiver.net.HttpRequestReader;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.XmlPlist;

/**
 * The test sender answers a request for a resource as the real sender that was measured
 * does, and gives nothing for any other form: those the real one never answered, and those
 * nothing was measured of. What stands for the receiver here is a socket that writes the
 * events of the test: the forms are those sent to an iPhone 18 (iOS 27.2.1) with the
 * application YouTube on 15 November 2026, and some that were not sent to it, each told
 * apart where it is written.
 */
public final class MeasuredSenderFormTest {
    private static final String MASTER = "mlhls://localhost/master.m3u8";
    private static final byte[] PLAYLIST = "#EXTM3U\n".getBytes(StandardCharsets.UTF_8);

    @Rule public final Timeout limit = Timeout.seconds(30);

    private final ExecutorService accepting = Executors.newSingleThreadExecutor();
    private ServerSocket receiver;
    private PlaybackSender sender;
    private Socket channel;

    @After public void stop() throws Exception {
        accepting.shutdownNow();
        if (sender != null) sender.close();
        if (channel != null) channel.close();
        if (receiver != null) receiver.close();
    }

    /** The sender turns a connection around for its events, as it does with a receiver. */
    private void openChannel() throws Exception {
        receiver = new ServerSocket(0, 8, InetAddress.getLoopbackAddress());
        Future<Socket> turned = accepting.submit(() -> {
            Socket socket = receiver.accept();
            HttpRequest reverse = new HttpRequestReader(socket.getInputStream(), 1 << 16).read();
            assertEquals("/reverse", reverse.path());
            assertEquals("event", reverse.header("X-Apple-Purpose"));
            socket.getOutputStream().write(("HTTP/1.1 101 Switching Protocols\r\n"
                    + "Upgrade: PTTH/1.0\r\nConnection: Upgrade\r\nContent-Length: 0\r\n\r\n")
                    .getBytes(StandardCharsets.ISO_8859_1));
            socket.getOutputStream().flush();
            return socket;
        });
        sender = new PlaybackSender("127.0.0.1", receiver.getLocalPort());
        sender.answerResources(address -> address.equals(MASTER)
                ? PlaybackSender.Resource.given(PLAYLIST) : null);
        sender.openEvents();
        channel = turned.get(10, TimeUnit.SECONDS);
    }

    /** Sends {@code event} on the channel; the status the sender acknowledges it with. */
    private int send(Map<String, Object> event) throws Exception {
        byte[] body = XmlPlist.write(event);
        OutputStream out = channel.getOutputStream();
        out.write(("POST /event HTTP/1.1\r\nContent-Type: text/x-apple-plist+xml\r\n"
                + "Content-Length: " + body.length + "\r\nX-Apple-Session-ID: "
                + sender.sessionId() + "\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
        out.write(body);
        out.flush();
        InputStream in = channel.getInputStream();
        StringBuilder head = new StringBuilder();
        while (!head.toString().endsWith("\r\n\r\n")) {
            int next = in.read();
            if (next < 0) throw new IOException("the channel ended: " + head);
            head.append((char) next);
        }
        assertTrue(head.toString(), head.toString().contains("Content-Length: 0\r\n"));
        return Integer.parseInt(head.substring(9, 12));
    }

    private static Map<String, Object> event(Object... namesAndValues) {
        Map<String, Object> event = new LinkedHashMap<>();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            event.put((String) namesAndValues[i], namesAndValues[i + 1]);
        }
        return event;
    }

    /** The next request the sender makes on the connection of its requests. */
    private static HttpRequest next(Socket control) throws IOException {
        HttpRequest request = new HttpRequestReader(control.getInputStream(), 1 << 20).read();
        assertNotNull("the sender closed its connection", request);
        control.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n"
                .getBytes(StandardCharsets.ISO_8859_1));
        control.getOutputStream().flush();
        return request;
    }

    @Test public void onlyTheFormsARealSenderAnsweredAreAnswered() throws Exception {
        openChannel();

        // The form of before: the number and the address beside the type. The iPhone
        // acknowledged it and never answered, twice, for ten seconds each.
        assertEquals(200, send(event("type", "unhandledURLRequest",
                "FCUP_Response_RequestID", 1L, "FCUP_Response_URL", MASTER)));
        // The same with the number of the video beside them, which was not tried with
        // the iPhone: nothing says it is answered, and nothing is given for it here.
        assertEquals(200, send(event("type", "unhandledURLRequest", "sessionID", 2L,
                "FCUP_Response_RequestID", 2L, "FCUP_Response_URL", MASTER)));
        // What is asked in a dictionary "params" with the number of the video in it:
        // acknowledged by the iPhone, never answered.
        assertEquals(200, send(event("type", "unhandledURLRequest", "sessionID", 2L, "params",
                event("FCUP_Response_RequestID", 3L, "FCUP_Response_URL", MASTER,
                        "sessionID", 2L))));
        // The same without that number in it: the iPhone acknowledged it ten seconds
        // later, its video over already, so that nothing says it is answered. Nothing is
        // given for it here, and it is acknowledged at once: the delay is not done again.
        assertEquals(200, send(event("type", "unhandledURLRequest", "sessionID", 2L, "params",
                event("FCUP_Response_RequestID", 4L, "FCUP_Response_URL", MASTER))));
        // The dictionary "request" without the number of the video beside the type: not
        // tried with the iPhone either.
        assertEquals(200, send(event("type", "unhandledURLRequest", "request",
                event("FCUP_Response_RequestID", 5L, "FCUP_Response_URL", MASTER))));
        // Nor is a request without a number or without an address anything to answer.
        assertEquals(200, send(event("type", "unhandledURLRequest", "sessionID", 2L, "request",
                event("FCUP_Response_URL", MASTER))));
        assertEquals(200, send(event("type", "unhandledURLRequest", "sessionID", 2L, "request",
                event("FCUP_Response_RequestID", 6L))));

        assertTrue(Await.until(() -> sender.resourceRequests().size() == 7, 5_000));
        for (String left : sender.resourceRequests()) {
            assertEquals(PlaybackSender.UNANSWERED, left);
        }
        // Nothing was given: the sender did not even open the connection of its requests.
        receiver.setSoTimeout(400);
        assertThrows(SocketTimeoutException.class, () -> receiver.accept());

        // The two forms the iPhone answered: the number of the video beside the type and
        // what is asked in "request", with the number of the video in it once more or not.
        assertEquals(200, send(event("type", "unhandledURLRequest", "sessionID", 2L, "request",
                event("FCUP_Response_RequestID", 8L, "FCUP_Response_URL", MASTER))));
        receiver.setSoTimeout(10_000);
        try (Socket control = receiver.accept()) {
            // The answer, as the iPhone wrote it: beside the type a dictionary "params"
            // with the resource, the address, a status of 0 and the number, in that
            // order; nothing else, and no headers.
            assertEquals(answer(8L), given(next(control)));
            assertEquals(200, send(event("type", "unhandledURLRequest", "sessionID", 2L,
                    "request", event("FCUP_Response_RequestID", 9L, "FCUP_Response_URL",
                            MASTER, "sessionID", 2L))));
            assertEquals(answer(9L), given(next(control)));
        }
        List<String> asked = sender.resourceRequests();
        assertEquals(List.of(MASTER, MASTER), asked.subList(7, asked.size()));
    }

    /**
     * What {@code action}, a request of the sender that gives a resource, carries, said as
     * {@link #answer} says it.
     */
    private String given(HttpRequest action) throws Exception {
        assertEquals("POST", action.method());
        assertEquals("/action", action.path());
        assertEquals("application/x-apple-binary-plist", action.header("Content-Type"));
        assertEquals(sender.sessionId(), action.header("X-Apple-Session-ID"));
        Map<String, Object> read = BplistCodec.readDictionary(action.body());
        StringBuilder said = new StringBuilder();
        for (Map.Entry<String, Object> field : read.entrySet()) {
            said.append(field.getKey()).append('=');
            if (field.getValue() instanceof Map<?, ?>) {
                said.append('{');
                for (Map.Entry<?, ?> inner : ((Map<?, ?>) field.getValue()).entrySet()) {
                    Object value = inner.getValue();
                    said.append(inner.getKey()).append('=').append(value instanceof byte[]
                            ? new String((byte[]) value, StandardCharsets.UTF_8)
                            : value.getClass().getSimpleName() + " " + value).append(';');
                }
                said.append('}');
            } else {
                said.append(field.getValue());
            }
            said.append(';');
        }
        return said.toString();
    }

    /** The answer to the request {@code number} for the master, as the iPhone wrote one. */
    private static String answer(long number) {
        return "type=unhandledURLResponse;params={FCUP_Response_Data=#EXTM3U\n;"
                + "FCUP_Response_URL=String " + MASTER + ";FCUP_Response_StatusCode=Long 0;"
                + "FCUP_Response_RequestID=Long " + number + ";};";
    }

    @Test public void aRequestThatIsNotAnsweredIsStillKeptAsTheEventItIs() throws Exception {
        openChannel();
        assertEquals(200, send(event("type", "unhandledURLRequest",
                "FCUP_Response_RequestID", 1L, "FCUP_Response_URL", MASTER)));
        Map<String, Object> flat = sender.awaitEvent(PlaybackSender::asksResource, 5_000);
        assertNotNull(flat);
        assertNull(PlaybackSender.resourceAsked(flat));
        // How it came stands beside what it says.
        assertEquals("POST /event", flat.get("request"));
        assertEquals("event", flat.get("channel"));
    }
}
