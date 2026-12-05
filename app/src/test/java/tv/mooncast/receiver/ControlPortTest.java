package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.net.BindException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import tv.mooncast.receiver.airplay.AirPlayReceiver;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.airplay.MediaSink;
import tv.mooncast.receiver.airplay.ReceiverConfig;
import tv.mooncast.receiver.airplay.ReceiverIdentity;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.airplay.VideoFormat;
import tv.mooncast.receiver.airplay.VideoFrame;

public class ControlPortTest {
    @Rule public final TemporaryFolder files = new TemporaryFolder();

    @Test public void theWantedPortIsTakenWhenItIsFree() throws IOException {
        int wanted = aFreePort();
        try (AirPlayReceiver receiver = ControlPort.open(wanted, this::receiverOn)) {
            assertEquals(wanted, receiver.port());
        }
    }

    @Test public void aReceiverStartsOnAnotherPortWhenItsOwnIsHeld() throws IOException {
        try (ServerSocket otherApp = listening()) {
            int held = otherApp.getLocalPort();
            try (AirPlayReceiver receiver = ControlPort.open(held, this::receiverOn)) {
                assertNotEquals(held, receiver.port());
                assertTrue(receiver.port() > 0);
                // It answers there: a sender that connects to the announced port gets in.
                try (Socket sender = new Socket()) {
                    sender.connect(new InetSocketAddress("127.0.0.1", receiver.port()), 2_000);
                    assertTrue(sender.isConnected());
                }
            }
        }
    }

    @Test public void thePortsAreTriedInOrderTheWantedOneFirst() throws IOException {
        List<Integer> tried = new ArrayList<>();
        String opened = ControlPort.open(7000, port -> {
            tried.add(port);
            if (port == 7000) throw new BindException("Address already in use");
            return "opened";
        });
        assertEquals("opened", opened);
        assertEquals(List.of(7000, ControlPort.ANY), tried);
    }

    @Test public void aFailureAnotherPortWouldNotCureIsNotTriedElsewhere() {
        List<Integer> tried = new ArrayList<>();
        IOException disk = new IOException("The identity could not be read");
        try {
            ControlPort.open(7000, port -> {
                tried.add(port);
                throw disk;
            });
            fail("The failure must reach the caller");
        } catch (IOException thrown) {
            assertSame(disk, thrown);
        }
        assertEquals(List.of(7000), tried);
    }

    @Test public void noFreePortAtAllIsAFailureThatNamesBoth() {
        BindException wantedHeld = new BindException("7000 is held");
        BindException noneLeft = new BindException("No port is left");
        try {
            ControlPort.open(7000, port -> {
                throw port == 7000 ? wantedHeld : noneLeft;
            });
            fail("The failure must reach the caller");
        } catch (IOException thrown) {
            assertSame(noneLeft, thrown);
            assertSame(wantedHeld, thrown.getSuppressed()[0]);
        }
    }

    @Test public void aPortTheSystemPicksIsNotTriedTwice() {
        List<Integer> tried = new ArrayList<>();
        try {
            ControlPort.open(ControlPort.ANY, port -> {
                tried.add(port);
                throw new BindException("No port is left");
            });
            fail("The failure must reach the caller");
        } catch (IOException expected) {
            assertEquals(List.of(ControlPort.ANY), tried);
        }
    }

    @Test public void aHeldPortIsSeenFreeOnceItIsLetGo() throws IOException {
        ServerSocket otherApp = listening();
        int port = otherApp.getLocalPort();
        assertFalse(ControlPort.isFree(port));
        otherApp.close();
        assertTrue(ControlPort.isFree(port));
        // The question left the port free: the receiver can move back to it.
        try (AirPlayReceiver receiver = ControlPort.open(port, this::receiverOn)) {
            assertEquals(port, receiver.port());
        }
    }

    @Test public void aSenderThatIsConnectedWithoutASessionHoldsTheMoveBack()
            throws IOException, InterruptedException {
        PairingCodeBoard noCode = new PairingCodeBoard(code -> { }, shows -> { });
        try (AirPlayReceiver receiver = ControlPort.open(ControlPort.ANY, this::receiverOn)) {
            assertFalse(ControlPort.moveWouldCutASender(receiver.connectedSenders(), false,
                    false, noCode));
            // As a sender that is pairing: connected, and no session opened yet.
            try (Socket sender = new Socket()) {
                sender.connect(new InetSocketAddress("127.0.0.1", receiver.port()), 2_000);
                waitForConnectedSenders(receiver, 1);
                assertTrue(ControlPort.moveWouldCutASender(receiver.connectedSenders(), false,
                        false, noCode));
            }
            // It left: the move no longer waits.
            waitForConnectedSenders(receiver, 0);
            assertFalse(ControlPort.moveWouldCutASender(receiver.connectedSenders(), false,
                    false, noCode));
        }
    }

    @Test public void aSessionOrAMediaOnScreenHoldsTheMoveBackToo() {
        PairingCodeBoard noCode = new PairingCodeBoard(code -> { }, shows -> { });
        assertTrue(ControlPort.moveWouldCutASender(0, true, false, noCode));
        assertTrue(ControlPort.moveWouldCutASender(0, false, true, noCode));
        assertTrue(ControlPort.moveWouldCutASender(2, true, true, noCode));
        assertFalse(ControlPort.moveWouldCutASender(0, false, false, noCode));
    }

    /**
     * A sender that asked for a pairing code may leave while its user reads the code, and
     * is then no connected sender: the code stays on screen for it, and it comes back to
     * the port it found the receiver on. Moved meanwhile, the receiver core closes, the
     * code with it, and the sender finds nothing where it was.
     *
     * <p>The question is asked with the board the codes are shown on, as the service asks
     * it: what holds the move is the code on that board, whatever else the caller knows.
     */
    @Test public void aPairingCodeOnScreenHoldsTheMoveBackToo() {
        PairingCodeBoard codes = new PairingCodeBoard(code -> { }, shows -> { });
        assertFalse(ControlPort.moveWouldCutASender(0, false, false, codes));
        codes.show("4071");
        assertTrue("its sender left, the code is still good",
                ControlPort.moveWouldCutASender(0, false, false, codes));
        codes.hide();
        assertFalse(ControlPort.moveWouldCutASender(0, false, false, codes));

        // A code the viewer sent away is good for nobody: nothing waits for its sender.
        PairingCodeBoard.Screen card = new PairingCodeBoard.Screen() {
            @Override public void onCode(String code) { }
            @Override public void onCodeGone() { }
        };
        codes.show("0038");
        codes.attach(card);
        assertTrue(ControlPort.moveWouldCutASender(0, false, false, codes));
        codes.detach(card);
        assertFalse(ControlPort.moveWouldCutASender(0, false, false, codes));
    }

    @Test public void theWaitBeforeAnotherTryDoublesUpToAMinute() {
        assertEquals(2_000, RetryDelay.afterFailures(1));
        assertEquals(4_000, RetryDelay.afterFailures(2));
        assertEquals(8_000, RetryDelay.afterFailures(3));
        assertEquals(16_000, RetryDelay.afterFailures(4));
        assertEquals(32_000, RetryDelay.afterFailures(5));
        assertEquals(60_000, RetryDelay.afterFailures(6));
        assertEquals(60_000, RetryDelay.afterFailures(7));
        assertEquals(60_000, RetryDelay.afterFailures(1_000_000));
        assertEquals(2_000, RetryDelay.afterFailures(0));
    }

    /** As the service opens it: a receiver that could not listen is closed, not left behind. */
    private AirPlayReceiver receiverOn(int port) throws IOException {
        ReceiverConfig config = ReceiverConfig
                .builder("Test", ReceiverIdentity.loadOrCreate(files.getRoot()))
                .controlPort(port)
                .build();
        AirPlayReceiver receiver = new AirPlayReceiver(config, new NoScreen());
        try {
            receiver.start();
            return receiver;
        } catch (IOException | RuntimeException failure) {
            receiver.close();
            throw failure;
        }
    }

    /** The receiver core takes a connection in, and lets it go, on threads of its own. */
    private static void waitForConnectedSenders(AirPlayReceiver receiver, int expected)
            throws InterruptedException {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (receiver.connectedSenders() != expected && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertEquals(expected, receiver.connectedSenders());
    }

    private static ServerSocket listening() throws IOException {
        ServerSocket socket = new ServerSocket();
        socket.setReuseAddress(true);
        socket.bind(new InetSocketAddress(0), 1);
        return socket;
    }

    private static int aFreePort() throws IOException {
        try (ServerSocket socket = listening()) {
            return socket.getLocalPort();
        }
    }

    private static final class NoScreen implements MediaSink {
        @Override public void onSessionOpened(SessionInfo session) {}
        @Override public void onVideoFormat(VideoFormat format) {}
        @Override public void onVideoFrame(VideoFrame frame) {}
        @Override public void onVideoClosed() {}
        @Override public void onAudioFormat(AudioFormat format) {}
        @Override public void onAudioFrame(AudioFrame frame) {}
        @Override public void onAudioFlush() {}
        @Override public void onAudioClosed() {}
        @Override public void onVolume(double decibels) {}
        @Override public void onSessionClosed(SessionInfo session) {}
    }
}
