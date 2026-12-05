package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.net.AddressPrefix;
import tv.mooncast.receiver.net.PeerRule;

/**
 * A receiver serves the devices of the local network and no other. Every sender of the
 * harness comes from the loopback, which the rule of a receiver always serves: a test has
 * a rule of its own say when the loopback is a foreign address.
 */
public final class ForeignSenderTest {
    private static final String REFUSED = "Connection refused";
    private static final String CHANGED = "Whom this receiver serves changed. ";

    @Rule public final Timeout limit = Timeout.seconds(60);

    private ReceiverFixture fixture;
    /** While true, the rule of the fixture refuses every address. */
    private final AtomicBoolean foreign = new AtomicBoolean();
    private final PeerRule rule = peer -> !foreign.get();

    @After public void stop() {
        if (fixture != null) fixture.close();
    }

    /** How many bytes the receiver sent before it closed; -1 when it left the connection open. */
    private static int answeredBeforeClosing(Socket socket, int waitMs) throws IOException {
        socket.setSoTimeout(waitMs);
        int bytes = 0;
        try {
            while (socket.getInputStream().read() >= 0) bytes++;
            return bytes;
        } catch (SocketTimeoutException open) {
            return -1;
        } catch (IOException reset) {
            // Closed on what was written to it and nobody read.
            return bytes;
        }
    }

    private long refusalLines() {
        return fixture.log().lines().filter(line -> line.startsWith(REFUSED)).count();
    }

    /** Waits until the receiver logged {@code text}, 5 s at the most; false if it did not. */
    private boolean awaitLogged(String text) throws InterruptedException {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!fixture.log().contains(text)) {
            if (System.nanoTime() >= deadline) return false;
            Thread.sleep(5);
        }
        return true;
    }

    /**
     * A sender the rule calls foreign gets nothing from the receiver: no answer to the
     * request every sender starts with, a closed connection, and one line in the log for
     * its address however often it comes back. The same receiver then serves, from its
     * first request to its pictures and its sound, a sender the rule lets in.
     */
    @Test public void aSenderJudgedForeignIsClosedWithoutAnAnswerAndToldOnce() throws Exception {
        fixture = new ReceiverFixture(builder -> builder.peerRule(rule));
        foreign.set(true);

        for (int attempt = 0; attempt < 4; attempt++) {
            try (Socket socket = new Socket(fixture.host(), fixture.receiver.port())) {
                try {
                    socket.getOutputStream().write("GET /info RTSP/1.0\r\nCSeq: 1\r\n\r\n"
                            .getBytes(StandardCharsets.ISO_8859_1));
                } catch (IOException alreadyClosed) {
                    // The receiver closed before the request left.
                }
                assertEquals("bytes answered to attempt " + attempt, 0,
                        answeredBeforeClosing(socket, 5_000));
            }
        }
        FakeSender stranger = fixture.sender(new FakeSender.Options());
        stranger.connect();
        try {
            stranger.info();
            throw new AssertionError("a foreign sender was told what the receiver is");
        } catch (IOException closed) {
            // The receiver answered nothing.
        }
        assertEquals(fixture.log(), 1, refusalLines());
        assertTrue(fixture.log(), fixture.log().contains("Connection refused at "
                + "the control port: not a device of the local network"));
        assertEquals(List.of(), fixture.sink.events());
        assertEquals(0, fixture.receiver.connectedSenders());

        foreign.set(false);
        FakeSender sender = fixture.streamingSender(new FakeSender.Options());
        sender.startScreen(TestClip.load(), 120, 20);
        sender.startAudio(20);
        assertTrue(fixture.log(), fixture.sink.await(() -> fixture.sink.videoFrameCount() == 20
                && fixture.sink.audioFrameCount() == 20, 5_000));
        assertEquals(fixture.log(), 1, refusalLines());
    }

    /**
     * The ports a session opens for its events and for its screen stream are as reachable
     * as the control port, and stay open for as long as the session or until its sender
     * connects. A connection the rule calls foreign is closed there as well, unread, and
     * its address still has its one line; the ports then serve the sender they wait for.
     */
    @Test public void thePortsOfASessionCloseAForeignConnectionAsTheControlPortDoes()
            throws Exception {
        int[] ports = ReceiverFixture.freeSessionPorts();
        fixture = new ReceiverFixture(builder -> builder.peerRule(rule)
                .sessionPorts(ports[0], ports[1], ports[2], ports[3], ports[4]));
        FakeSender sender = fixture.sender(new FakeSender.Options());
        sender.connect();
        sender.info();
        sender.pair();
        // From here on every new connection is foreign: the control connection, accepted
        // before, goes on, and opens the session and its screen stream.
        foreign.set(true);
        sender.setupSession();
        // The sender connected to the event port as the session opened, and the thread of
        // that port judges the connection on its own: the screen stream waits for its line,
        // so that the one line of the address names the port that refused it first.
        String eventPortRefused = "Connection refused at the event port: not a "
                + "device of the local network";
        assertTrue(fixture.log(), awaitLogged(eventPortRefused));
        sender.setupScreen();
        assertEquals(List.of("opened Fake Sender"), fixture.sink.events());

        for (int port : new int[] {ports[0], ports[1], ports[0], ports[1]}) {
            try (Socket socket = new Socket(fixture.host(), port)) {
                try {
                    socket.getOutputStream().write(screenPacket());
                } catch (IOException alreadyClosed) {
                    // The receiver closed before the packet left.
                }
                assertEquals("bytes answered on port " + port, 0,
                        answeredBeforeClosing(socket, 5_000));
            }
        }
        assertEquals(fixture.log(), 1, refusalLines());
        assertTrue(fixture.log(), fixture.log().contains(eventPortRefused));
        assertFalse(fixture.log(), fixture.log().contains("Screen format"));
        assertEquals(List.of("opened Fake Sender"), fixture.sink.events());

        foreign.set(false);
        try (Socket events = new Socket(fixture.host(), ports[0]);
                Socket screen = new Socket(fixture.host(), ports[1])) {
            events.getOutputStream().write(new byte[100]);
            screen.getOutputStream().write(screenPacket());
            // The screen stream reads the packet, whose three bytes describe no picture.
            long deadline = System.nanoTime() + 5_000_000_000L;
            while (!fixture.log().contains("Screen format not understood")
                    && System.nanoTime() < deadline) {
                Thread.sleep(5);
            }
            assertTrue(fixture.log(), fixture.log().contains("Screen format not understood"));
            assertEquals("the event port left its sender", -1, answeredBeforeClosing(events, 200));
        }
        assertEquals(fixture.log(), 1, refusalLines());
    }

    /** A packet of the screen stream that says it describes the pictures, in three bytes. */
    private static byte[] screenPacket() {
        byte[] packet = new byte[128 + 3];
        packet[0] = 3;
        packet[4] = 1;
        return packet;
    }

    /**
     * A receiver behind a relay it trusts, as the application is on the bench, takes from
     * the line the relay writes first the address its datagrams go to. The rule does not
     * read that line: it judges the connection, which is the relay's and local. A relay
     * that names a sender from anywhere is served under the rule a receiver has when none
     * is given.
     */
    @Test public void aRelayIsServedForItsOwnAddressWhateverSenderItNames() throws Exception {
        fixture = new ReceiverFixture(builder -> builder.trustProxyHeader(true));
        try (Socket relay = new Socket(fixture.host(), fixture.receiver.port())) {
            relay.setSoTimeout(5_000);
            relay.getOutputStream().write(("PROXY TCP4 203.0.113.7 192.0.2.1 50000 7000\r\n"
                    + "GET /info RTSP/1.0\r\nCSeq: 1\r\n\r\n")
                    .getBytes(StandardCharsets.ISO_8859_1));
            byte[] status = relay.getInputStream().readNBytes(12);
            assertEquals("RTSP/1.0 200", new String(status, StandardCharsets.ISO_8859_1));
        }
        assertFalse(fixture.log(), fixture.log().contains("refused"));
    }

    /** And a connection the rule refuses is not served for the local address it names. */
    @Test public void aForeignConnectionIsNotServedForTheLocalSenderItNames() throws Exception {
        fixture = new ReceiverFixture(builder -> builder.peerRule(rule).trustProxyHeader(true));
        foreign.set(true);
        try (Socket stranger = new Socket(fixture.host(), fixture.receiver.port())) {
            try {
                stranger.getOutputStream().write(("PROXY TCP4 192.168.7.20 192.168.7.2 50000 "
                        + "7000\r\nGET /info RTSP/1.0\r\nCSeq: 1\r\n\r\n")
                        .getBytes(StandardCharsets.ISO_8859_1));
            } catch (IOException alreadyClosed) {
                // The receiver closed before the request left.
            }
            assertEquals(0, answeredBeforeClosing(stranger, 5_000));
        }
        assertEquals(fixture.log(), 1, refusalLines());
        assertFalse(fixture.log(), fixture.log().contains("192.168.7.20"));
    }

    /** No rule is given here: this is the receiver as the application starts it. */
    @Test public void theLoopbackIsServedByTheRuleAReceiverHasWhenNoneIsGiven()
            throws Exception {
        fixture = new ReceiverFixture();
        FakeSender sender = fixture.streamingSender(new FakeSender.Options());
        sender.startScreen(TestClip.load(), 120, 20);
        sender.startAudio(20);
        assertTrue(fixture.log(), fixture.sink.await(() -> fixture.sink.videoFrameCount() == 20
                && fixture.sink.audioFrameCount() == 20, 5_000));
        assertFalse(fixture.log(), fixture.log().contains("refused"));
        // It said once, when it started, whom it serves: the interface links it read.
        assertEquals(fixture.log(), 1, fixture.log().lines()
                .filter(line -> line.startsWith("Serving")).count());
        assertTrue(fixture.log(), fixture.log().lines().anyMatch(line -> line.startsWith(
                "Serving the devices on this device's interface links, plus link-local addresses")));
    }

    /**
     * A receiver on a device whose interfaces cannot be read starts all the same, says so
     * once, and serves a sender that comes from an address local by itself, from its first
     * request to its pictures and its sound.
     */
    @Test public void aReceiverThatCannotReadItsInterfacesSaysSoOnceAndServesALocalSender()
            throws Exception {
        fixture = new ReceiverFixture(builder -> builder.peerRule(PeerRule.localNetwork(() -> {
            throw new IllegalStateException("no list of interfaces");
        })));
        FakeSender sender = fixture.streamingSender(new FakeSender.Options());
        sender.startScreen(TestClip.load(), 120, 20);
        sender.startAudio(20);
        assertTrue(fixture.log(), fixture.sink.await(() -> fixture.sink.videoFrameCount() == 20
                && fixture.sink.audioFrameCount() == 20, 5_000));
        assertFalse(fixture.log(), fixture.log().contains("refused"));
        assertEquals(fixture.log(), List.of("Serving the devices on this device's interface "
                + "links, plus link-local addresses only, the interfaces of this device could not be read "
                + "(java.lang.IllegalStateException)"),
                fixture.log().lines().filter(line -> line.startsWith("Serving")).toList());
        // Nothing changed while it ran, and nothing more was said of whom it serves.
        assertFalse(fixture.log(), fixture.log().contains(CHANGED));
    }

    /**
     * The interfaces of a device may stop being read while its receiver runs. The receiver
     * said so nowhere: its log kept the links of its start. It now says so once, at the
     * first connection that comes, and serves all the same a sender that comes from an
     * address local by itself, from its first request to its pictures and its sound.
     */
    @Test public void aReceiverWhoseInterfacesStopBeingReadSaysSoOnceAndServesALocalSender()
            throws Exception {
        AtomicBoolean unreadable = new AtomicBoolean();
        List<AddressPrefix> links = List.of(
                AddressPrefix.of(InetAddress.getByName("192.168.7.37"), 24),
                AddressPrefix.of(InetAddress.getByName("2001:db8:1:2::37"), 64));
        fixture = new ReceiverFixture(builder -> builder.peerRule(PeerRule.localNetwork(() -> {
            if (unreadable.get()) throw new IllegalStateException("no list of interfaces");
            return links;
        })));
        String local = "Serving the devices on this device's interface links, plus "
                + "link-local addresses";
        assertEquals(fixture.log(), List.of(local + ". Known links: 2"),
                fixture.log().lines().filter(line -> line.contains(local)).toList());

        unreadable.set(true);
        FakeSender sender = fixture.streamingSender(new FakeSender.Options());
        sender.startScreen(TestClip.load(), 120, 20);
        sender.startAudio(20);
        assertTrue(fixture.log(), fixture.sink.await(() -> fixture.sink.videoFrameCount() == 20
                && fixture.sink.audioFrameCount() == 20, 5_000));
        assertFalse(fixture.log(), fixture.log().contains("refused"));
        assertEquals(fixture.log(), List.of(CHANGED + local + " only, the interfaces of this "
                + "device could not be read (java.lang.IllegalStateException)"),
                fixture.log().lines().filter(line -> line.startsWith(CHANGED)).toList());
    }
}
