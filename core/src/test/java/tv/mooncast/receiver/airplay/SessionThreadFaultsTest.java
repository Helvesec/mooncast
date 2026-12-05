package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.protocol.BplistCodec;

/**
 * A fault nobody expected on a thread of a session: the session falls, with its ports and
 * the screen given back as when it ends by itself, the log names the thread, and the
 * receiver serves the next session on the same ports.
 */
public final class SessionThreadFaultsTest {
    private static final byte[] NOTHING = new byte[0];
    private static final String PLIST = "Content-Type: application/x-apple-binary-plist\r\n";

    @Rule public final Timeout limit = Timeout.seconds(60);

    /** Set for the gate to fail the next time it is asked. */
    private final AtomicBoolean gateFails = new AtomicBoolean();
    private TestReceiver receiver;

    @After public void stop() {
        if (receiver != null) receiver.close();
    }

    /** A receiver whose sessions have fixed ports: a session that left one bound keeps the next out. */
    private void start(long idleLimitMs) throws Exception {
        int[] ports = TestReceiver.freeSessionPorts();
        receiver = new TestReceiver(config -> config.idleLimitMs(idleLimitMs)
                .sessionPorts(ports[0], ports[1], ports[2], ports[3], ports[4])
                .peerRule(peer -> {
                    if (gateFails.getAndSet(false)) throw fault();
                    return true;
                }));
    }

    private static IllegalStateException fault() {
        return new IllegalStateException("a fault of the trial");
    }

    /** The log fails, once, on the thread that writes a line that starts with {@code start}. */
    private void theLogFailsAt(String start) {
        AtomicBoolean once = new AtomicBoolean(true);
        receiver.logHook = line -> {
            if (line.startsWith(start) && once.getAndSet(false)) throw fault();
        };
    }

    /** The sink fails, once, on the thread that tells it {@code told}. */
    private void theSinkFailsAt(String told) {
        AtomicBoolean once = new AtomicBoolean(true);
        receiver.sinkHook = name -> {
            if (name.equals(told) && once.getAndSet(false)) throw fault();
        };
    }

    private boolean logged(String line) throws InterruptedException {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (System.nanoTime() < deadline) {
            if (receiver.log.contains(line)) return true;
            Thread.sleep(5);
        }
        return false;
    }

    private void assertTheSessionFellAndTheNextIsServed(TestSession fallen, String thread)
            throws Exception {
        assertTrue("the sender sees its connection close\n" + receiver.log,
                fallen.closedByTheReceiver(5_000));
        assertTrue("the log names the thread\n" + receiver.log, logged("Thread " + thread
                + " failed: what it served is closed: java.lang.IllegalStateException: "
                + "a fault of the trial"));
        assertEquals("the sink heard the session end, once",
                List.of("session", "audio PCM 44100 Hz, 2 ch, 352 samples per frame",
                        "session over"), receiver.calls);
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!TestReceiver.servingThreads().isEmpty() && System.nanoTime() < deadline) {
            Thread.sleep(5);
        }
        assertEquals("no thread of the session is left", new TreeSet<>(),
                TestReceiver.servingThreads());
        // On the same five ports: a port the fallen session left bound refuses this one.
        try (TestSession next = new TestSession(receiver, false)) {
            assertEquals(200, TestReceiver.exchange(next.control,
                    "GET /info RTSP/1.0\r\nCSeq: 3\r\n", NOTHING));
            assertEquals(5, receiver.calls.size());
        }
    }

    @Test public void aFaultWhileARequestIsServedClosesItsConnectionAndItsSession()
            throws Exception {
        start(30_000);
        TestSession session = new TestSession(receiver, false);
        theSinkFailsAt("volume");
        TestReceiver.send(session.control, "SET_PARAMETER rtsp://192.0.2.1/1 RTSP/1.0\r\n"
                + "CSeq: 3\r\nContent-Type: text/parameters\r\n",
                "volume: -11.5\r\n".getBytes(StandardCharsets.US_ASCII));

        assertTheSessionFellAndTheNextIsServed(session, "airplay-control");
    }

    @Test public void aFaultOnTheThreadOfTheScreenStreamClosesItsSession() throws Exception {
        start(30_000);
        TestSession session = new TestSession(receiver, false);
        theLogFailsAt("Screen frame without a format understood");
        try (Socket stream = new Socket(TestReceiver.LOOPBACK, session.videoPort)) {
            // A frame of four bytes before any format: the session has a line for it.
            byte[] packet = new byte[128 + 4];
            packet[0] = 4;
            stream.getOutputStream().write(packet);
            stream.getOutputStream().flush();

            assertTheSessionFellAndTheNextIsServed(session, "airplay-video");
        }
    }

    @Test public void aFaultOfTheOutputOnTheThreadOfTheSoundClosesItsSession() throws Exception {
        start(30_000);
        TestSession session = new TestSession(receiver, false);
        session.synchronise();
        assertTrue(loggedAStartOf("Audio sync"));
        theSinkFailsAt("audio frame");
        session.soundFrame(0);

        assertTheSessionFellAndTheNextIsServed(session, "airplay-audio");
    }

    @Test public void aFaultOnTheThreadOfTheControlOfTheSoundClosesItsSession()
            throws Exception {
        start(30_000);
        TestSession session = new TestSession(receiver, false);
        theLogFailsAt("Audio sync");
        session.synchronise();

        assertTheSessionFellAndTheNextIsServed(session, "airplay-audio-control");
    }

    @Test public void aFaultOnTheThreadOfTheClockClosesItsSession() throws Exception {
        start(30_000);
        theLogFailsAt("Sender clock measured");
        TestSession session = new TestSession(receiver, true);
        assertTrue("the receiver asked for the sender's clock", session.answerClock(5_000));

        assertTheSessionFellAndTheNextIsServed(session, "airplay-timing");
    }

    @Test public void aFaultOnTheThreadOfTheEventChannelClosesItsSession() throws Exception {
        start(30_000);
        TestSession session = new TestSession(receiver, false);
        gateFails.set(true);
        try (Socket events = new Socket(TestReceiver.LOOPBACK, session.eventPort)) {
            assertTheSessionFellAndTheNextIsServed(session, "airplay-events");
            events.setSoTimeout(5_000);
            assertEquals("the connection the gate failed on is closed, not left open", -1,
                    events.getInputStream().read());
        }
    }

    @Test public void aFaultAtTheGateOfTheScreenStreamClosesItsSessionAndThatConnection()
            throws Exception {
        start(30_000);
        TestSession session = new TestSession(receiver, false);
        gateFails.set(true);
        try (Socket stream = new Socket(TestReceiver.LOOPBACK, session.videoPort)) {
            assertTheSessionFellAndTheNextIsServed(session, "airplay-video");
            stream.setSoTimeout(5_000);
            assertEquals("the connection the gate failed on is closed, not left open", -1,
                    stream.getInputStream().read());
        }
    }

    @Test public void aFaultOnTheThreadThatWatchesASilentSessionStillClosesIt() throws Exception {
        start(400);
        theLogFailsAt("Session closed: nothing received from the sender");
        TestSession session = new TestSession(receiver, false);

        assertTheSessionFellAndTheNextIsServed(session, "airplay-session");
    }

    /**
     * A session was closed once: a sink that failed where it heard that the sound closed
     * left the other ports bound and the screen taken, for good.
     */
    @Test public void aSinkThatFailsWhileASessionEndsDoesNotKeepItsPortsNorTheScreen()
            throws Exception {
        start(30_000);
        theSinkFailsAt("audio closed");
        try (TestSession session = new TestSession(receiver, false)) {
            assertEquals("the request that ends the session is answered", 200,
                    TestReceiver.exchange(session.control,
                            "TEARDOWN rtsp://192.0.2.1/1 RTSP/1.0\r\nCSeq: 3\r\n", NOTHING));
            assertTrue(receiver.log.toString(), logged("Session close: a step failed on thread "
                    + "airplay-control, the others are taken: "
                    + "java.lang.IllegalStateException: a fault of the trial"));
            assertEquals(List.of("session", "audio PCM 44100 Hz, 2 ch, 352 samples per frame",
                    "session over"), receiver.calls);
        }
        try (TestSession next = new TestSession(receiver, false)) {
            assertEquals(200, TestReceiver.exchange(next.control,
                    "GET /info RTSP/1.0\r\nCSeq: 3\r\n", NOTHING));
        }
    }

    /**
     * The thread of a stream tells the sink that its stream closed while the thread that
     * closes the session waits for it, the lock of the session held: its fault must not
     * have it wait for that lock in its turn.
     */
    @Test public void aFaultOfAStreamThreadWhileItsSessionClosesHoldsNobodyUp() throws Exception {
        start(30_000);
        theSinkFailsAt("video closed");
        try (TestSession session = new TestSession(receiver, false)) {
            long asked = System.nanoTime();
            assertEquals(200, TestReceiver.exchange(session.control,
                    "TEARDOWN rtsp://192.0.2.1/1 RTSP/1.0\r\nCSeq: 3\r\n", NOTHING));
            long answeredMs = (System.nanoTime() - asked) / 1_000_000L;

            assertTrue(receiver.log.toString(), logged("Thread airplay-video failed: what it "
                    + "served is closed: java.lang.IllegalStateException: a fault of the trial"));
            assertTrue("answered after " + answeredMs + " ms", answeredMs < 1_500);
            assertEquals(List.of("session", "audio PCM 44100 Hz, 2 ch, 352 samples per frame",
                    "session over"), receiver.calls);
        }
        try (TestSession next = new TestSession(receiver, false)) {
            assertEquals(200, TestReceiver.exchange(next.control,
                    "GET /info RTSP/1.0\r\nCSeq: 3\r\n", NOTHING));
        }
    }

    /**
     * The same when the stream alone is closed, which a sender does before it ends its
     * session: whoever closes the stream holds the lock of the session and waits for the
     * thread of the stream, whose fault had it wait for that lock, two seconds.
     */
    @Test public void aFaultOfAStreamThreadWhileItsStreamAloneClosesHoldsNobodyUp()
            throws Exception {
        start(30_000);
        theSinkFailsAt("video closed");
        TestSession session = new TestSession(receiver, false);
        long answeredMs = answeredMs(session,
                "TEARDOWN rtsp://192.0.2.1/1 RTSP/1.0\r\nCSeq: 3\r\n" + PLIST,
                BplistCodec.write(Map.of("streams", List.of(Map.of("type", 110L)))));

        assertTrue("answered after " + answeredMs + " ms", answeredMs < 1_500);
        assertTheSessionFellAndTheNextIsServed(session, "airplay-video");
    }

    /** And when a SETUP opens the stream again: the stream before it is closed first. */
    @Test public void aFaultOfAStreamThreadWhileItsStreamIsReplacedHoldsNobodyUp()
            throws Exception {
        start(30_000);
        theSinkFailsAt("video closed");
        TestSession session = new TestSession(receiver, false);
        long answeredMs = answeredMs(session,
                "SETUP rtsp://192.0.2.1/1 RTSP/1.0\r\nCSeq: 3\r\n" + PLIST,
                BplistCodec.write(Map.of("streams", List.of(Map.of("type", 110L)))));

        assertTrue("answered after " + answeredMs + " ms", answeredMs < 1_500);
        assertTheSessionFellAndTheNextIsServed(session, "airplay-video");
    }

    /**
     * The output keeps a frame of sound and fails when the stream that closes interrupts
     * it: the thread of the sound is then waited for as the one of the screen stream is.
     */
    @Test public void aFaultOfAThreadOfTheSoundWhileItsStreamAloneClosesHoldsNobodyUp()
            throws Exception {
        start(30_000);
        TestSession session = new TestSession(receiver, false);
        session.synchronise();
        assertTrue(loggedAStartOf("Audio sync"));
        CountDownLatch kept = new CountDownLatch(1);
        receiver.sinkHook = name -> {
            if (!name.equals("audio frame")) return;
            kept.countDown();
            try {
                Thread.sleep(30_000);
            } catch (InterruptedException closing) {
                throw fault();
            }
        };
        session.soundFrame(0);
        assertTrue("the output has a frame", kept.await(5, TimeUnit.SECONDS));
        long answeredMs = answeredMs(session,
                "TEARDOWN rtsp://192.0.2.1/1 RTSP/1.0\r\nCSeq: 3\r\n" + PLIST,
                BplistCodec.write(Map.of("streams", List.of(Map.of("type", 96L)))));

        assertTrue("answered after " + answeredMs + " ms", answeredMs < 1_500);
        assertTheSessionFellAndTheNextIsServed(session, "airplay-audio");
    }

    /**
     * The thread of the screen stream fails, and the sink fails in its turn where it hears
     * that the stream is over: the log had the second fault under the name of the thread,
     * and the first, which ended the stream, nowhere.
     */
    @Test public void aFaultWhereAStreamEndsDoesNotTakeThePlaceOfTheOneThatEndedIt()
            throws Exception {
        start(30_000);
        TestSession session = new TestSession(receiver, false);
        theLogFailsAt("Screen frame without a format understood");
        AtomicBoolean once = new AtomicBoolean(true);
        receiver.sinkHook = name -> {
            if (name.equals("video closed") && once.getAndSet(false)) {
                throw new IllegalArgumentException("another fault, at the end");
            }
        };
        try (Socket stream = new Socket(TestReceiver.LOOPBACK, session.videoPort)) {
            byte[] packet = new byte[128 + 4];
            packet[0] = 4;
            stream.getOutputStream().write(packet);
            stream.getOutputStream().flush();

            assertTheSessionFellAndTheNextIsServed(session, "airplay-video");
            assertTrue("the fault of the end has its own line\n" + receiver.log,
                    logged("Screen stream end: a step failed on thread airplay-video, the "
                            + "others are taken: java.lang.IllegalArgumentException: "
                            + "another fault, at the end"));
        }
    }

    /**
     * Sends a request that closes a stream on the control connection of {@code session}, and
     * returns how long the receiver took to answer it, in ms. The thread of the stream fails
     * as the stream ends, and closes the session once the request lets go of it: the session
     * may then close the connection before the answer is written, and that close is the
     * answer the sender gets.
     */
    private long answeredMs(TestSession session, String head, byte[] body)
            throws IOException, InterruptedException {
        long asked = System.nanoTime();
        TestReceiver.send(session.control, head, body);
        long answeredMs;
        try {
            assertEquals(200, TestReceiver.answer(session.control));
            answeredMs = (System.nanoTime() - asked) / 1_000_000L;
        } catch (SocketTimeoutException unanswered) {
            throw unanswered;
        } catch (IOException closed) {
            answeredMs = (System.nanoTime() - asked) / 1_000_000L;
            // The session fell before its answer was written. The request itself did not
            // fail: a request that fails cuts the connection too. A thread that fails tells
            // of it once the connection is cut and before it ends: the log is read once the
            // thread of the connection is gone.
            long deadline = System.nanoTime() + 5_000_000_000L;
            while (TestReceiver.servingThreads().contains("airplay-control")
                    && System.nanoTime() < deadline) {
                Thread.sleep(5);
            }
            assertTrue("the thread of the connection ended\n" + receiver.log,
                    !TestReceiver.servingThreads().contains("airplay-control"));
            for (String line : receiver.log) {
                assertTrue("the request failed\n" + receiver.log,
                        !line.startsWith("Control connection ended")
                                && !line.startsWith("Request refused")
                                && !line.startsWith("Thread airplay-control failed"));
            }
        }
        return answeredMs;
    }

    /** True once a line of the log starts with {@code start}. */
    private boolean loggedAStartOf(String start) throws InterruptedException {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (System.nanoTime() < deadline) {
            for (String line : receiver.log) {
                if (line.startsWith(start)) return true;
            }
            Thread.sleep(5);
        }
        return false;
    }
}
