package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.protocol.PairingCodeListener;

/**
 * A fault of the host at a step of the end of a control connection: the steps that follow
 * are taken all the same, and they give back what the others do not.
 */
public final class ConnectionEndFaultsTest {
    private static final byte[] NOTHING = new byte[0];
    private static final String STEP_FAILED = "Control connection close: a step failed on "
            + "thread airplay-control, the others are taken: java.lang.IllegalStateException: "
            + "a fault of the trial";

    @Rule public final Timeout limit = Timeout.seconds(60);

    /**
     * The connection showed a photo and asked for a pairing code. When it closes, the desk
     * of the codes writes a line to the log of the host, two steps before the last: the
     * log fails there. The photo, which goes with its connection at the last step, must
     * not stay on screen for ever.
     */
    @Test public void aFaultWhereTheCodeIsLetGoStillTakesThePhotoOfTheConnectionAway()
            throws Exception {
        try (TestReceiver receiver = new TestReceiver(config -> config.pairingCodes(
                new PairingCodeListener() {
                    @Override public void onCodeShown(String code) {}
                    @Override public void onCodeHidden() {}
                }))) {
            AtomicBoolean once = new AtomicBoolean(true);
            receiver.logHook = line -> {
                if (line.startsWith("Code pairing: the connection that used the code closed")
                        && once.getAndSet(false)) {
                    throw new IllegalStateException("a fault of the trial");
                }
            };
            try (Socket sender = receiver.connect(5_000)) {
                assertEquals(200, TestReceiver.exchange(sender,
                        "PUT /photo HTTP/1.1\r\nX-Apple-Session-ID: s\r\n", new byte[] {1, 2}));
                assertEquals(200, TestReceiver.exchange(sender,
                        "POST /pair-pin-start HTTP/1.1\r\n", NOTHING));
            }

            assertTrue(receiver.log.toString(), logged(receiver, STEP_FAILED));
            assertTrue("the step after the one that failed is taken: " + receiver.calls,
                    told(receiver, "photo cleared"));
            assertEquals(List.of("photo", "photo cleared"), receiver.calls);
            assertTrue("the fault of a step is not one of the thread: " + receiver.log,
                    receiver.log.stream().noneMatch(line -> line.startsWith("Thread ")));
            try (Socket next = receiver.connect(5_000)) {
                assertEquals(200, TestReceiver.exchange(next,
                        "GET /info RTSP/1.0\r\nCSeq: 1\r\n", NOTHING));
            }
        }
    }

    /**
     * The close of the socket fails with an error, as it does when no memory is left to
     * close it with. The end of the connection said the connection closed first, and the
     * error then left it there: the receiver was never told to forget the connection,
     * which nothing closes twice. It was counted for ever, among the connections of
     * which {@link AirPlayReceiver#MAX_CONNECTIONS} may be open, and as a sender that
     * is being served.
     */
    @Test public void aCloseOfTheSocketThatFailsLeavesNoConnectionCounted() throws Exception {
        try (TestReceiver receiver = new TestReceiver();
                FailingListener listener = new FailingListener();
                Socket sender = new Socket(TestReceiver.LOOPBACK, listener.getLocalPort())) {
            sender.setSoTimeout(5_000);
            FailingSocket accepted = listener.accept();
            receiver.receiver.serve(accepted);
            assertEquals(200, TestReceiver.exchange(sender, "GET /info RTSP/1.0\r\nCSeq: 1\r\n",
                    NOTHING));
            assertEquals(1, receiver.receiver.connectedSenders());

            sender.shutdownOutput();

            assertTrue(receiver.log.toString(), logged(receiver, "Control connection close: "
                    + "a step failed on thread airplay-control, the others are taken: "
                    + "java.lang.OutOfMemoryError: a fault of the trial"));
            assertTrue("the connection is counted no more",
                    within(() -> receiver.receiver.connectedSenders() == 0));
            accepted.letGo();
        }
    }

    /**
     * The connection carries a channel, and its sender answers what nobody asked: the log
     * of the host fails at the line that says so, which ends the channel, then at the
     * line of the end of the channel. That end was in a finally around the channel: its
     * fault took the place of the first, the only line of the log named the thread with
     * a fault that was not the cause, and the cause was written nowhere.
     */
    @Test public void aFaultAtTheEndOfAChannelDoesNotHideTheOneThatEndedTheChannel()
            throws Exception {
        try (TestReceiver receiver = new TestReceiver()) {
            receiver.logHook = line -> {
                if (line.startsWith("The sender answered 200 to nothing asked")) {
                    throw new IllegalStateException("the first fault");
                }
                if (line.startsWith("Channel of session (present) (event) closed")) {
                    throw new IllegalArgumentException("the fault of the end");
                }
            };
            try (Socket sender = receiver.connect(5_000)) {
                assertEquals(101, TestReceiver.exchange(sender, "POST /reverse HTTP/1.1\r\n"
                        + "Upgrade: PTTH/1.0\r\nConnection: Upgrade\r\n"
                        + "X-Apple-Purpose: event\r\nX-Apple-Session-ID: s\r\n", NOTHING));
                TestReceiver.send(sender, "HTTP/1.1 200 OK\r\n", NOTHING);

                assertTrue(receiver.log.toString(), logged(receiver, "Thread airplay-control "
                        + "failed: what it served is closed: "
                        + "java.lang.IllegalStateException: the first fault"));
                assertTrue(receiver.log.toString(), logged(receiver, "Control connection "
                        + "close: a step failed on thread airplay-control, the others are "
                        + "taken: java.lang.IllegalArgumentException: the fault of the end"));
            }
            assertTrue("the connection is counted no more",
                    within(() -> receiver.receiver.connectedSenders() == 0));
            try (Socket next = receiver.connect(5_000)) {
                assertEquals(200, TestReceiver.exchange(next,
                        "GET /info RTSP/1.0\r\nCSeq: 1\r\n", NOTHING));
            }
        }
    }

    /** A listener whose connections fail to close, until the trial lets them go. */
    private static final class FailingListener extends ServerSocket {
        FailingListener() throws IOException {
            super(0, 1, TestReceiver.LOOPBACK);
        }

        @Override public FailingSocket accept() throws IOException {
            FailingSocket socket = new FailingSocket();
            implAccept(socket);
            return socket;
        }
    }

    private static final class FailingSocket extends Socket {
        @Override public void close() {
            throw new OutOfMemoryError("a fault of the trial");
        }

        void letGo() throws IOException {
            super.close();
        }
    }

    private static boolean logged(TestReceiver receiver, String line)
            throws InterruptedException {
        return within(() -> receiver.log.contains(line));
    }

    private static boolean told(TestReceiver receiver, String call) throws InterruptedException {
        return within(() -> receiver.calls.contains(call));
    }

    private static boolean within(BooleanSupplier seen) throws InterruptedException {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (System.nanoTime() < deadline) {
            if (seen.getAsBoolean()) return true;
            Thread.sleep(5);
        }
        return false;
    }
}
