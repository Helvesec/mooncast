package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

public final class AirPlayReceiverTest {
    private static final InetAddress LOOPBACK = InetAddress.getLoopbackAddress();
    private static final int ROUNDS = 400;

    @Rule public final Timeout limit = Timeout.seconds(120);

    /** A sink for receivers that never get as far as a session. */
    private static final class NoSink implements MediaSink {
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

    /**
     * A sender connects just as the receiver closes. Whichever comes first, the sender must
     * see its connection end at once: refused, reset or closed. Before the fix, a connection
     * accepted while {@code close()} was closing the others stayed open, with its thread,
     * until it had been idle for 30 s. The race is narrow, hence the many rounds, each closing
     * a little later than the one before.
     */
    @Test public void aConnectionAcceptedWhileTheReceiverClosesIsClosedToo() throws Exception {
        ReceiverIdentity identity = ReceiverIdentity.generate();
        for (int round = 0; round < ROUNDS; round++) {
            AirPlayReceiver receiver = new AirPlayReceiver(
                    ReceiverConfig.builder("Test", identity).bindAddress(LOOPBACK)
                            .controlPort(0).build(), new NoSink());
            receiver.start();
            try (Socket sender = new Socket(LOOPBACK, receiver.port())) {
                long closeAt = System.nanoTime() + round % 40 * 5_000L;
                while (System.nanoTime() < closeAt) Thread.onSpinWait();
                receiver.close();
                sender.setSoTimeout(1_000);
                try {
                    while (sender.getInputStream().read() >= 0) {
                        // Nothing is expected; the end is.
                    }
                } catch (SocketTimeoutException stillOpen) {
                    fail("round " + round + ": the connection was left open by close()");
                } catch (IOException reset) {
                    // Ended, which is all that is asked.
                }
            } finally {
                receiver.close();
            }
        }
    }

    /**
     * A host that lives no longer than it is used counts the senders connected when it
     * looks, and one that came and left between two looks was never among them. It is
     * told of each as it connects, the sender already counted by then.
     */
    @Test public void theHostIsToldOfEverySenderThatConnectsEvenOneThatLeavesAtOnce()
            throws Exception {
        AtomicReference<AirPlayReceiver> told = new AtomicReference<>();
        List<Integer> connectedWhenTold = new CopyOnWriteArrayList<>();
        AirPlayReceiver receiver = new AirPlayReceiver(
                ReceiverConfig.builder("Test", ReceiverIdentity.generate())
                        .bindAddress(LOOPBACK).controlPort(0)
                        .onSenderConnected(
                                () -> connectedWhenTold.add(told.get().connectedSenders()))
                        .build(), new NoSink());
        told.set(receiver);
        receiver.start();
        try {
            new Socket(LOOPBACK, receiver.port()).close();
            waitForSize(connectedWhenTold, 1);
            waitForConnected(receiver, 0);
            try (Socket staying = new Socket(LOOPBACK, receiver.port())) {
                waitForSize(connectedWhenTold, 2);
            }
            assertEquals(List.of(1, 1), connectedWhenTold);
        } finally {
            receiver.close();
        }
    }

    @Test public void aHostThatThrowsWhenToldOfASenderStopsNoAccepting() throws Exception {
        List<String> told = new CopyOnWriteArrayList<>();
        AirPlayReceiver receiver = new AirPlayReceiver(
                ReceiverConfig.builder("Test", ReceiverIdentity.generate())
                        .bindAddress(LOOPBACK).controlPort(0)
                        .onSenderConnected(() -> {
                            told.add("told");
                            throw new IllegalStateException("The host is gone");
                        })
                        .build(), new NoSink());
        receiver.start();
        try (Socket first = new Socket(LOOPBACK, receiver.port());
                Socket second = new Socket(LOOPBACK, receiver.port())) {
            waitForSize(told, 2);
            waitForConnected(receiver, 2);
        } finally {
            receiver.close();
        }
    }

    /** The gate turns a stranger away before it is counted: it is no sender of the host. */
    @Test public void theHostIsNotToldOfAConnectionTheGateRefuses() throws Exception {
        List<String> told = new CopyOnWriteArrayList<>();
        AirPlayReceiver receiver = new AirPlayReceiver(
                ReceiverConfig.builder("Test", ReceiverIdentity.generate())
                        .bindAddress(LOOPBACK).controlPort(0).peerRule(peer -> false)
                        .onSenderConnected(() -> told.add("told"))
                        .build(), new NoSink());
        receiver.start();
        try (Socket stranger = new Socket(LOOPBACK, receiver.port())) {
            stranger.setSoTimeout(5_000);
            assertEquals("refused", -1, stranger.getInputStream().read());
            assertEquals(List.of(), told);
            assertEquals(0, receiver.connectedSenders());
        } finally {
            receiver.close();
        }
    }

    /**
     * What the host throws beyond an exception is a fault of the turn that accepted the
     * connection: the connection it was about is closed and no longer counted, and the
     * next one is served after the pause of the accepting thread.
     */
    @Test public void aHostThatFailsWhenToldOfASenderLeavesThatSenderUncounted()
            throws Exception {
        List<String> told = new CopyOnWriteArrayList<>();
        AirPlayReceiver receiver = new AirPlayReceiver(
                ReceiverConfig.builder("Test", ReceiverIdentity.generate())
                        .bindAddress(LOOPBACK).controlPort(0)
                        .onSenderConnected(() -> {
                            told.add("told");
                            if (told.size() == 1) throw new Error("a fault of the host");
                        })
                        .build(), new NoSink());
        receiver.start();
        try {
            try (Socket unlucky = new Socket(LOOPBACK, receiver.port())) {
                unlucky.setSoTimeout(5_000);
                assertEquals("closed, not left open with nobody to read it", -1,
                        unlucky.getInputStream().read());
            }
            waitForConnected(receiver, 0);
            try (Socket next = new Socket(LOOPBACK, receiver.port())) {
                waitForSize(told, 2);
                waitForConnected(receiver, 1);
            }
        } finally {
            receiver.close();
        }
    }

    private static void waitForSize(List<?> list, int expected) throws InterruptedException {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (list.size() != expected && System.nanoTime() < deadline) Thread.sleep(10);
        assertEquals(expected, list.size());
    }

    private static void waitForConnected(AirPlayReceiver receiver, int expected)
            throws InterruptedException {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (receiver.connectedSenders() != expected && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertEquals(expected, receiver.connectedSenders());
    }
}
