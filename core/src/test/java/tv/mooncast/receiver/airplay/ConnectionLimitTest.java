package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.protocol.BplistCodec;

/** How many control connections a receiver keeps, and which go when there are too many. */
public final class ConnectionLimitTest {
    private static final String PLIST = "Content-Type: application/x-apple-binary-plist\r\n";
    private static final int MAX = AirPlayReceiver.MAX_CONNECTIONS;

    @Rule public final Timeout limit = Timeout.seconds(120);

    private static boolean closedByTheReceiver(Socket socket) throws IOException {
        socket.setSoTimeout(50);
        try {
            return socket.getInputStream().read() < 0;
        } catch (SocketTimeoutException open) {
            return false;
        } catch (IOException reset) {
            return true;
        }
    }

    /**
     * Each connection has a thread and a buffer of 64 KiB, and the receiver took every one
     * that came: a device that opened them without end, and said nothing or a byte now and
     * then, had as many threads as it wished, until none could be made. Past the limit the
     * connection that asked nothing for the longest now goes for the newcomer, and one
     * that holds a session or carries a channel never does.
     */
    @Test public void pastTheLimitTheConnectionThatAskedNothingForTheLongestGoes()
            throws Exception {
        List<Socket> idle = new ArrayList<>();
        try (TestReceiver receiver = new TestReceiver();
                Socket mirroring = receiver.connect(5_000);
                Socket turned = receiver.connect(5_000)) {
            // The two oldest connections: a session, and a channel.
            assertEquals(200, TestReceiver.exchange(mirroring,
                    "SETUP rtsp://192.0.2.1/1 RTSP/1.0\r\nCSeq: 1\r\n" + PLIST,
                    BplistCodec.write(new LinkedHashMap<String, Object>())));
            assertEquals(101, TestReceiver.exchange(turned,
                    "POST /reverse HTTP/1.1\r\nX-Apple-Session-ID: s\r\n", new byte[0]));
            try {
                // Three times the limit, of which the first says a byte and stops.
                for (int i = 0; i < 3 * MAX; i++) idle.add(receiver.connect(5_000));
                idle.get(0).getOutputStream().write('G');

                long deadline = System.nanoTime() + 20_000_000_000L;
                int open = idle.size();
                while (System.nanoTime() < deadline && open > MAX - 2) {
                    open = 0;
                    for (Socket socket : idle) if (!closedByTheReceiver(socket)) open++;
                }
                assertEquals("idle connections left open", MAX - 2, open);
                assertEquals(MAX, receiver.receiver.connections());
                // The oldest went, the youngest stay.
                for (int i = 0; i < idle.size(); i++) {
                    assertEquals("idle connection " + i, i < idle.size() - (MAX - 2),
                            closedByTheReceiver(idle.get(i)));
                }

                // The session and the channel are where they were.
                assertEquals(200, TestReceiver.exchange(mirroring,
                        "GET /info RTSP/1.0\r\nCSeq: 2\r\n", new byte[0]));
                assertFalse(closedByTheReceiver(turned));
                assertFalse(receiver.calls.contains("session over"));
                // And a sender that comes now is served, in the place of an idle one.
                try (Socket sender = receiver.connect(5_000)) {
                    assertEquals(200, TestReceiver.exchange(sender,
                            "GET /info RTSP/1.0\r\nCSeq: 1\r\n", new byte[0]));
                    assertEquals(MAX, receiver.receiver.connections());
                }
                long lines = receiver.log.stream()
                        .filter(line -> line.startsWith("Too many control connections")).count();
                assertTrue(lines + " lines for " + (2 * MAX + 3) + " connections closed",
                        lines >= 1 && lines <= 9);
            } finally {
                for (Socket socket : idle) socket.close();
            }
        }
    }
}
