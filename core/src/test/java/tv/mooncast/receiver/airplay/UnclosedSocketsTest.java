package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.net.PeerGate;
import tv.mooncast.receiver.net.PeerRule;

/**
 * What was closed serves nothing more, though its socket could not be closed and its thread
 * still reads what the sender sends: see {@link StubbornListener}. The trial without memory
 * of {@link StarvedReceiverTest} meets this by chance, some times out of ten; here the
 * socket stays open every time.
 */
public final class UnclosedSocketsTest {
    private static final byte[] NOTHING = new byte[0];

    @Rule public final Timeout limit = Timeout.seconds(30);

    private StubbornListener listener;

    @Before public void listen() throws IOException {
        listener = new StubbornListener();
    }

    @After public void letGo() throws IOException {
        listener.letGo();
    }

    /**
     * The connection is closed while it waits for a request, as the end of its session
     * closes it, and its sender sends the next all the same: the request was read and
     * served, for a session that was over and into a sink that may be another's.
     */
    @Test public void aControlConnectionThatWasClosedServesNoRequestThatStillComes()
            throws Exception {
        try (TestReceiver receiver = new TestReceiver();
                Socket sender = new Socket(TestReceiver.LOOPBACK, listener.getLocalPort())) {
            sender.setSoTimeout(5_000);
            ControlConnection connection = new ControlConnection(receiver.receiver,
                    listener.accept());
            Set<Thread> others = controlThreads();
            connection.start();
            Set<Thread> its = controlThreads();
            its.removeAll(others);
            assertEquals("the thread of the connection", 1, its.size());
            Thread thread = its.iterator().next();
            assertEquals(200, TestReceiver.exchange(sender, "GET /info RTSP/1.0\r\nCSeq: 1\r\n",
                    NOTHING));
            // Time for the thread to wait for the next request, as it does between two.
            Thread.sleep(100);

            connection.close();
            TestReceiver.send(sender, "PUT /photo HTTP/1.1\r\nX-Apple-Session-ID: s\r\n",
                    new byte[] {1, 2});

            thread.join(5_000);
            assertFalse("the thread of the connection ends", thread.isAlive());
            assertEquals("the sink heard nothing of the request", List.of(), receiver.calls);
        }
    }

    /**
     * The screen stream is closed while it waits for a packet, and its sender sends a
     * format all the same: the listener was told of it, after it was told, or was about to
     * be, that the stream is over.
     */
    @Test public void aScreenStreamThatWasClosedHandsOverNoPacketThatStillComes()
            throws Exception {
        List<String> heard = new CopyOnWriteArrayList<>();
        CountDownLatch first = new CountDownLatch(1);
        CountDownLatch ended = new CountDownLatch(1);
        VideoStreamReceiver stream = new VideoStreamReceiver(listener,
                new PeerGate(PeerRule.ANYONE, line -> { }), null, null,
                new VideoStreamReceiver.Listener() {
                    @Override public void onVideoConfiguration(byte[] record) {
                        heard.add("configuration " + Arrays.toString(record));
                        first.countDown();
                    }
                    @Override public void onVideoPayload(byte[] accessUnit, long senderTimeNs,
                            long arrivalNanoTime) {
                        heard.add("frame");
                    }
                    @Override public void onVideoEnded(IOException failure) {
                        heard.add("ended " + failure);
                        ended.countDown();
                    }
                }, () -> { }, TestThreads.printing());
        stream.start();
        try (Socket sender = new Socket(TestReceiver.LOOPBACK, listener.getLocalPort())) {
            OutputStream out = sender.getOutputStream();
            out.write(configuration(7));
            out.flush();
            assertTrue("the stream has its connection", first.await(5, TimeUnit.SECONDS));

            // Returns once it has waited for the thread as long as it does: the thread
            // waits on a connection that is still open.
            stream.close();
            out.write(configuration(8));
            out.flush();

            assertTrue("the thread of the stream ends", ended.await(5, TimeUnit.SECONDS));
            assertEquals(List.of("configuration [7]", "ended null"), heard);
        }
    }

    /** A packet of the screen stream that carries a format of one byte. */
    private static byte[] configuration(int content) {
        byte[] packet = new byte[VideoStreamReceiver.HEADER_BYTES + 1];
        packet[0] = 1;
        packet[4] = 1;
        packet[VideoStreamReceiver.HEADER_BYTES] = (byte) content;
        return packet;
    }

    private static Set<Thread> controlThreads() {
        Set<Thread> threads = new HashSet<>();
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.getName().equals("airplay-control")) threads.add(thread);
        }
        return threads;
    }
}
