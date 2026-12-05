package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.net.AddressPrefix;
import tv.mooncast.receiver.net.PeerRule;

/**
 * The control port serves the devices of the local network and no other. The senders of a
 * test all come from the loopback, so a test has its own rule say which of them is foreign.
 */
public final class ForeignConnectionsTest {
    private static final String REFUSED = "Connection refused at the control port";
    private static final String SERVING = "Serving";

    @Rule public final Timeout limit = Timeout.seconds(60);

    @Test public void startupKeepsTheReceiverNameOutOfTheJournal() throws Exception {
        try (TestReceiver receiver = new TestReceiver()) {
            String line = receiver.log.stream().filter(message -> message.contains("listening"))
                    .findFirst().orElseThrow();
            assertFalse("The advertised name reached the startup journal",
                    line.contains(receiver.receiver.info().airPlayInstanceName()));
        }
    }

    /** How many bytes the receiver sent before it closed; -1 when it left the connection open. */
    private static int answeredBeforeClosing(Socket socket) throws IOException {
        socket.setSoTimeout(5_000);
        int bytes = 0;
        try {
            while (socket.getInputStream().read() >= 0) bytes++;
            return bytes;
        } catch (SocketTimeoutException open) {
            return -1;
        } catch (IOException reset) {
            // Closed on what the sender had written and nobody read.
            return bytes;
        }
    }

    private static long lines(TestReceiver receiver, String start) {
        return receiver.log.stream().filter(line -> line.startsWith(start)).count();
    }

    /**
     * The receiver took every connection that reached its port, on every interface of its
     * device, and answered it: the far end of a virtual private network or of the network
     * of an operator had the screen as the telephone in the room has. A connection the rule
     * does not serve is now closed where it is accepted: nothing of it is read, it has no
     * answer and no thread, and its address has one line in the log however often it comes.
     */
    @Test public void aForeignConnectionIsClosedUnreadAndToldOnce() throws Exception {
        try (TestReceiver receiver = new TestReceiver(30_000, peer -> false)) {
            for (int i = 0; i < 5; i++) {
                try (Socket socket = receiver.connect(5_000)) {
                    try {
                        socket.getOutputStream().write("GET /info RTSP/1.0\r\nCSeq: 1\r\n\r\n"
                                .getBytes(StandardCharsets.ISO_8859_1));
                    } catch (IOException alreadyClosed) {
                        // The receiver closed before the request left.
                    }
                    assertEquals("bytes answered to connection " + i, 0,
                            answeredBeforeClosing(socket));
                }
            }
            assertEquals(0, receiver.receiver.connections());
            assertEquals(String.valueOf(receiver.log), 1, lines(receiver, REFUSED));
            assertEquals(List.of(), receiver.calls);
        }
    }

    @Test public void theLoopbackIsServedByTheRuleAReceiverHasWhenNoneIsGiven()
            throws Exception {
        try (TestReceiver receiver = new TestReceiver();
                Socket sender = receiver.connect(5_000)) {
            assertEquals(200, TestReceiver.exchange(sender,
                    "GET /info RTSP/1.0\r\nCSeq: 1\r\n", new byte[0]));
            assertEquals(0, lines(receiver, "Connection refused"));
        }
    }

    /**
     * Whom a receiver serves is said once in its log when it starts, with the links it
     * read of its device: a refusal can then be laid beside what the receiver held for its
     * network. A receiver whose rule was replaced for a trial does not write the line of
     * the local network.
     */
    @Test public void aReceiverSaysAtItsStartWhomItServes() throws Exception {
        try (TestReceiver receiver = new TestReceiver()) {
            assertEquals(String.valueOf(receiver.log), 1, lines(receiver, SERVING));
            assertEquals(String.valueOf(receiver.log), 1,
                    lines(receiver, SERVING + " the devices on this device's interface links"));
        }
        try (TestReceiver receiver = new TestReceiver(30_000, peer -> false)) {
            assertEquals(String.valueOf(receiver.log),
                    List.of("Serving the addresses that a rule given for a trial names"),
                    receiver.log.stream().filter(line -> line.startsWith(SERVING)).toList());
        }
    }

    /**
     * The line of the start was all a receiver said of the links of its device, whatever
     * became of them: a television started before its network kept "on no link" in its
     * log. The first connection that comes once the links changed now has the line
     * written again, once.
     */
    @Test public void aReceiverSaysAgainWhomItServesWhenTheLinksOfItsDeviceChanged()
            throws Exception {
        List<AddressPrefix> links = new CopyOnWriteArrayList<>();
        try (TestReceiver receiver = new TestReceiver(30_000, PeerRule.localNetwork(() -> links))) {
            links.add(AddressPrefix.of(InetAddress.getByName("192.168.7.37"), 24));
            for (int i = 0; i < 3; i++) {
                try (Socket sender = receiver.connect(5_000)) {
                    assertEquals(200, TestReceiver.exchange(sender,
                            "GET /info RTSP/1.0\r\nCSeq: 1\r\n", new byte[0]));
                }
            }
            String local = "Serving the devices on this device's interface links, plus "
                    + "link-local addresses";
            assertEquals(String.valueOf(receiver.log),
                    List.of(local + " only, the interfaces of this device are on no link",
                            "Whom this receiver serves changed. " + local
                                    + ". Known links: 1"),
                    receiver.log.stream().filter(line -> line.contains(local)).toList());
        }
    }

    /**
     * Refused only after room had been made for them, foreign connections would have had
     * the idle connections of senders closed one by one, and then filled the log with the
     * lines of a receiver that has too many.
     */
    @Test public void foreignConnectionsWithoutEndCloseNoConnectionOfASender() throws Exception {
        AtomicBoolean foreign = new AtomicBoolean();
        PeerRule rule = peer -> !foreign.get();
        List<Socket> senders = new ArrayList<>();
        try (TestReceiver receiver = new TestReceiver(30_000, rule)) {
            try {
                for (int i = 0; i < AirPlayReceiver.MAX_CONNECTIONS; i++) {
                    senders.add(receiver.connect(5_000));
                }
                long deadline = System.nanoTime() + 10_000_000_000L;
                while (receiver.receiver.connections() < AirPlayReceiver.MAX_CONNECTIONS
                        && System.nanoTime() < deadline) {
                    Thread.sleep(2);
                }
                assertEquals(AirPlayReceiver.MAX_CONNECTIONS, receiver.receiver.connections());

                foreign.set(true);
                for (int i = 0; i < 2 * AirPlayReceiver.MAX_CONNECTIONS; i++) {
                    try (Socket stranger = receiver.connect(5_000)) {
                        assertEquals(0, answeredBeforeClosing(stranger));
                    }
                }

                assertEquals(AirPlayReceiver.MAX_CONNECTIONS, receiver.receiver.connections());
                for (Socket sender : senders) {
                    assertEquals(200, TestReceiver.exchange(sender,
                            "GET /info RTSP/1.0\r\nCSeq: 1\r\n", new byte[0]));
                }
                assertEquals(0, lines(receiver, "Too many control connections"));
                assertEquals(1, lines(receiver, REFUSED));
                assertTrue(receiver.log.toString(), receiver.log.contains(REFUSED
                        + ": not a device of the local network"));
                assertFalse(receiver.calls.contains("session"));
            } finally {
                for (Socket socket : senders) socket.close();
            }
        }
    }
}
