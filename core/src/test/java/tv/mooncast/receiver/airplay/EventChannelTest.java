package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import static org.junit.Assert.assertEquals;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.net.PeerGate;
import tv.mooncast.receiver.net.PeerRule;

public final class EventChannelTest {
    @Rule public final Timeout limit = Timeout.seconds(20);

    /** A gate that serves every address and writes nothing. */
    private static final PeerGate OPEN = new PeerGate(PeerRule.ANYONE, line -> { });

    /** A listener that cannot accept: the process has no file descriptor left, for instance. */
    private static final class FailingListener extends ServerSocket {
        final AtomicInteger attempts = new AtomicInteger();

        FailingListener() throws IOException {}

        @Override public Socket accept() throws IOException {
            attempts.incrementAndGet();
            throw new IOException("Too many open files");
        }
    }

    @Test public void aListenerThatKeepsFailingIsTriedAgainAfterAPauseNotInALoop()
            throws Exception {
        FailingListener listener = new FailingListener();
        EventChannel channel = new EventChannel(listener, OPEN, TestThreads.printing());
        channel.start();
        Thread.sleep(350);
        int attempts = listener.attempts.get();
        channel.close();
        // Tried at once, then every 100 ms; without the pause, tens of thousands of times.
        assertTrue("tried " + attempts + " times in 350 ms", attempts >= 2 && attempts <= 6);
    }

    @Test public void closingEndsAChannelThatIsPausing() throws Exception {
        EventChannel channel = new EventChannel(new FailingListener(), OPEN,
                TestThreads.printing());
        channel.start();
        Thread.sleep(20);
        channel.close();
        long deadline = System.nanoTime() + 2_000_000_000L;
        while (eventThreadAlive() && System.nanoTime() < deadline) Thread.sleep(2);
        assertFalse("the channel's thread is still there", eventThreadAlive());
    }

    /**
     * The event port is open on every interface for the whole of a session, and its
     * channel read whatever any address sent it, for as long as that address liked: the
     * one connection it serves at a time was then not the sender's. A connection that is
     * not of the local network is now closed unread, and the channel waits for the next.
     */
    @Test public void aForeignConnectionIsClosedUnreadAndTheChannelWaitsForTheNext()
            throws Exception {
        AtomicBoolean foreign = new AtomicBoolean(true);
        List<String> log = new CopyOnWriteArrayList<>();
        ServerSocket listener = new ServerSocket(0, 2, InetAddress.getLoopbackAddress());
        EventChannel channel = new EventChannel(listener,
                new PeerGate(peer -> !foreign.get(), log::add), TestThreads.printing());
        channel.start();
        try {
            for (int i = 0; i < 3; i++) {
                try (Socket stranger = new Socket(listener.getInetAddress(), channel.port())) {
                    stranger.setSoTimeout(5_000);
                    assertEquals("connection " + i, -1, stranger.getInputStream().read());
                }
            }
            assertEquals(List.of("Connection refused at the event port: "
                    + "not a device of the local network"), log);

            foreign.set(false);
            try (Socket sender = new Socket(listener.getInetAddress(), channel.port())) {
                sender.getOutputStream().write(new byte[10_000]);
                sender.setSoTimeout(300);
                try {
                    sender.getInputStream().read();
                    throw new AssertionError("the channel closed the connection of a sender");
                } catch (SocketTimeoutException open) {
                    // Kept, and read: that is all a channel does with it.
                }
            }
            assertEquals(1, log.size());
        } finally {
            channel.close();
        }
    }

    /**
     * A channel that closes looks for its connection to close it. One accepted at that
     * moment was not yet there to be found: its thread then read it for as long as the
     * sender kept it open, long after the session was over.
     */
    @Test public void aConnectionAcceptedWhileTheChannelClosesIsClosedWithIt() throws Exception {
        CountDownLatch asked = new CountDownLatch(1);
        CountDownLatch answer = new CountDownLatch(1);
        ServerSocket listener = new ServerSocket(0, 2, InetAddress.getLoopbackAddress());
        // The gate is asked between the accept and the moment the connection is kept.
        EventChannel channel = new EventChannel(listener, new PeerGate(peer -> {
            asked.countDown();
            try {
                answer.await();
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
            return true;
        }, line -> { }), TestThreads.printing());
        channel.start();
        try (Socket sender = new Socket(listener.getInetAddress(), channel.port())) {
            assertTrue(asked.await(5, TimeUnit.SECONDS));
            channel.close();
            answer.countDown();

            sender.setSoTimeout(5_000);
            assertEquals("the sender sees its connection close", -1,
                    sender.getInputStream().read());
            long deadline = System.nanoTime() + 5_000_000_000L;
            while (eventThreadAlive() && System.nanoTime() < deadline) Thread.sleep(2);
            assertFalse("the channel's thread is still there, its sender still connected",
                    eventThreadAlive());
        } finally {
            answer.countDown();
            channel.close();
        }
    }

    /**
     * A listener closed under the thread that waits on it gives its port back only once
     * that thread has left it. The close of the channel returned before, and on a host with
     * fixed session ports the session opened next found the event port bound and was
     * refused, whenever the thread had not yet been given a processor.
     */
    @Test public void aCloseReturnsOnceTheThreadIsOutOfTheListener() throws Exception {
        CountDownLatch waiting = new CountDownLatch(1);
        CountDownLatch closed = new CountDownLatch(1);
        AtomicBoolean out = new AtomicBoolean();
        ServerSocket listener = new ServerSocket() {
            @Override public Socket accept() throws SocketException {
                waiting.countDown();
                // Woken by the close, the thread leaves a moment later, as a thread on a
                // busy processor does.
                try {
                    closed.await();
                    Thread.sleep(100);
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                }
                out.set(true);
                throw new SocketException("Socket closed");
            }

            @Override public void close() {
                closed.countDown();
            }
        };
        EventChannel channel = new EventChannel(listener, OPEN, TestThreads.printing());
        channel.start();
        assertTrue(waiting.await(5, TimeUnit.SECONDS));

        channel.close();
        assertTrue("the close returned while its thread was still in the listener", out.get());
    }

    private static boolean eventThreadAlive() {
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.isAlive() && thread.getName().equals("airplay-events")) return true;
        }
        return false;
    }
}
