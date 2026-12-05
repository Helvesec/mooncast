package tv.mooncast.receiver.airplay;

import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A receiver in a JVM of its own, with a small heap, whose threads find no memory left:
 * what {@link StarvedReceiverTest} starts and reads. Not a test by itself: the memory it
 * takes away is that of every thread of its JVM, the ones of a test runner included.
 *
 * <p>A thread of the receiver fills the heap itself, down to the blocks of sixteen bytes,
 * where the host is called on it, and fails there for want of memory. Everything the
 * receiver then does to contain the fault, it does with nothing left to make the smallest
 * object of. Once the thread has ended the memory is given back, and the trial tells
 * whether the next sender is served on the same fixed ports, whether the room that the
 * body of a request took among the bodies in flight was given back, whether the sender
 * of the session that fell, which goes on as one that saw nothing, is still served, and
 * whether a connection is still counted, or the thread that writes for a channel still
 * there, when every sender has left.
 */
public final class StarvedReceiver {
    private static final byte[] NOTHING = new byte[0];
    private static final String VOLUME = "SET_PARAMETER rtsp://192.0.2.1/1 RTSP/1.0\r\n"
            + "CSeq: 3\r\nContent-Type: text/parameters\r\n";
    private static final byte[] LEVEL = "volume: -11.5\r\n".getBytes(StandardCharsets.US_ASCII);
    private static final String PHOTO = "PUT /photo HTTP/1.1\r\nX-Apple-Session-ID: s\r\n";
    private static final String REVERSE = "POST /reverse HTTP/1.1\r\nUpgrade: PTTH/1.0\r\n"
            + "Connection: Upgrade\r\nX-Apple-Purpose: event\r\nX-Apple-Session-ID: s\r\n";
    /** What the thread of a channel writes of a reply to nothing it asked. */
    private static final String UNASKED = "The sender answered 200 to nothing asked";
    /** More than a body may be without a room among the bodies in flight. */
    private static final int PHOTO_BYTES = 100 * 1024;
    /** The codec configuration an iPhone sends when it mirrors: see AvcDecoderConfigTest. */
    private static final String SCREEN_FORMAT = "01640020ffe1001227640020ac13145020022788966e"
            + "021a020401000428ee3cb002000000";
    /**
     * Where the thread that fails is: the screen stream of a session, the connection of a
     * session, a connection that has no session and sends a photo, one that has none and
     * carries a channel, or the connection of a session whose screen stream has not come,
     * while a thread of the session still waits for it on the port of the stream.
     */
    private static final int SCREEN = 0;
    private static final int CONNECTION = 1;
    private static final int PHOTO_SENDER = 2;
    private static final int CHANNEL = 3;
    private static final int CONNECTION_BEFORE_SCREEN = 4;
    /** The JVM ends by itself after this long, whatever became of the trial. */
    private static final long LIMIT_MS = 120_000;

    /** Holds the heap once it is filled; made before, as nothing can be made after. */
    private static final Object[] HELD = new Object[1 << 18];
    private static int held;
    /** True for the thread that is to fail to find no memory; false for an ordinary fault. */
    private static volatile boolean starves;
    /** True until a thread of the receiver has failed where the host is called on it. */
    private static volatile boolean armed;
    private static volatile Thread failed;
    /** What the sink is told while {@link #listening}: while the next session holds it. */
    private static final List<String> TOLD = new CopyOnWriteArrayList<>();
    private static volatile boolean listening;

    private StarvedReceiver() {}

    public static void main(String[] arguments) throws Exception {
        Thread limit = new Thread(() -> {
            try {
                Thread.sleep(LIMIT_MS);
            } catch (InterruptedException stopped) {
                // The JVM ends all the same.
            }
            Runtime.getRuntime().halt(2);
        }, "trial-limit");
        limit.setDaemon(true);
        limit.start();

        int[] ports = TestReceiver.freeSessionPorts();
        boolean served = true;
        try (TestReceiver receiver = new TestReceiver(config -> config
                .sessionPorts(ports[0], ports[1], ports[2], ports[3], ports[4]))) {
            receiver.logHook = line -> {
                if (line.startsWith("Screen frame without a format understood")) fail();
                if (line.startsWith(UNASKED)) fail();
            };
            receiver.sinkHook = told -> {
                if (listening) TOLD.add(told);
                if (told.equals("volume") || told.equals("photo")) fail();
            };
            // First without memory, the first connection or, when asked, the first session
            // that the process sees end: the text of a literal is made the first time it is
            // read, and so is what the runtime makes to close a socket that a thread waits
            // on; their end must not wait for one that an end with memory made before.
            // Each trial ends a session and a connection with memory: one first per JVM.
            starves = true;
            if (arguments.length > 0 && arguments[0].equals("session")) {
                served &= trial(receiver, "no memory left on the thread of the connection "
                        + "of the first session to end", CONNECTION);
            } else {
                served &= trial(receiver, "no memory left on the thread of the first "
                        + "connection to end, which carries a channel", CHANNEL);
            }
            // Then with memory, an ordinary fault on each thread: what the receiver does
            // with a fault has then run once, and the trial is of memory and not of the
            // first run of a piece of code, which makes more than the code itself does.
            starves = false;
            String fault = "an ordinary fault on the thread of ";
            served &= trial(receiver, fault + "the screen stream", SCREEN);
            served &= trial(receiver, fault + "the connection of a session", CONNECTION);
            served &= trial(receiver, fault + "a connection that sends a photo", PHOTO_SENDER);
            served &= trial(receiver, fault + "the connection of a session whose screen stream "
                    + "has not come", CONNECTION_BEFORE_SCREEN);
            // A channel only ends before, as its sender leaves: the end of a channel after a
            // fault is then first run without memory, as it is when no channel failed before.
            leaveAChannel(receiver);
            starves = true;
            fault = "no memory left on the thread of ";
            served &= trial(receiver, fault + "the screen stream", SCREEN);
            served &= trial(receiver, fault + "the connection of a session", CONNECTION);
            served &= trial(receiver, fault + "a connection that sends a photo", PHOTO_SENDER);
            served &= trial(receiver, fault + "a connection that carries a channel", CHANNEL);
            served &= trial(receiver, fault + "the connection of a session whose screen stream "
                    + "has not come", CONNECTION_BEFORE_SCREEN);
        }
        System.out.println(served ? "EVERY TRIAL ENDED WELL" : "A TRIAL ENDED BADLY");
        System.exit(served ? 0 : 1);
    }

    /** Called on a thread of the receiver, where the host is: the thread fails here. */
    private static void fail() {
        if (!armed) return;
        armed = false;
        failed = Thread.currentThread();
        if (!starves) throw new IllegalStateException("a fault of the trial");
        for (int size = 1 << 18; size >= 16; size >>= 2) {
            try {
                while (true) HELD[held++] = new byte[size];
            } catch (OutOfMemoryError full) {
                held--;
            }
        }
        // Nothing is left, and the error the thread fails with says so by itself.
        while (true) HELD[held++] = new byte[16];
    }

    /**
     * Has a thread of the receiver fail, of a session or of a connection that has none,
     * and tells whether the next session is served on the same ports, and no room of a
     * body still taken, once the thread has ended and the memory is back.
     */
    private static boolean trial(TestReceiver receiver, String name, int where)
            throws Exception {
        boolean alone = where == PHOTO_SENDER || where == CHANNEL;
        TestSession session = alone ? null : new TestSession(receiver, false);
        Socket other = alone ? receiver.connect(5_000)
                : where == CONNECTION_BEFORE_SCREEN ? null
                : new Socket(TestReceiver.LOOPBACK, session.videoPort);
        if (where == CHANNEL) TestReceiver.exchange(other, REVERSE, NOTHING);
        byte[] photo = new byte[PHOTO_BYTES];
        failed = null;
        armed = true;
        long startedNs = System.nanoTime();
        if (where == SCREEN) {
            // A frame of four bytes before any format: the session has a line for it.
            byte[] packet = new byte[128 + 4];
            packet[0] = 4;
            other.getOutputStream().write(packet);
            other.getOutputStream().flush();
        } else if (where == CONNECTION || where == CONNECTION_BEFORE_SCREEN) {
            TestReceiver.send(session.control, VOLUME, LEVEL);
        } else if (where == PHOTO_SENDER) {
            TestReceiver.send(other, PHOTO, photo);
        } else {
            // A reply to nothing the channel asked: the channel has a line for it.
            TestReceiver.send(other, "HTTP/1.1 200 OK\r\n", NOTHING);
        }
        // From here on this thread makes nothing until the memory is given back.
        Thread ended = null;
        while (ended == null || ended.isAlive()) {
            try {
                ended = failed;
                if (ended == null) Thread.sleep(1);
                else ended.join(LIMIT_MS);
            } catch (OutOfMemoryError mine) {
                // The wait goes on.
            }
        }
        int blocks = held;
        for (int i = 0; i < blocks; i++) HELD[i] = null;
        held = 0;
        System.gc();
        long tookMs = (System.nanoTime() - startedNs) / 1_000_000L;
        Thread.sleep(300);

        List<String> lines = new CopyOnWriteArrayList<>(receiver.log);
        receiver.log.clear();
        long taken = receiver.receiver.bodies().takenBytes();
        String next;
        boolean served = false;
        TOLD.clear();
        try (TestSession after = new TestSession(receiver, false)) {
            int status = TestReceiver.exchange(after.control,
                    "GET /info RTSP/1.0\r\nCSeq: 3\r\n", NOTHING);
            served = status == 200;
            next = "served";
            // The sender of the session that fell goes on, as one that has not seen its
            // session end: nothing of it may reach the sink, which the next session holds.
            listening = true;
            if (session != null) {
                try {
                    TestReceiver.send(session.control, VOLUME, LEVEL);
                } catch (IOException closed) {
                    // As it should be: the connection of a session that fell is closed.
                }
                if (other != null) {
                    try {
                        other.getOutputStream().write(screenFormat());
                        other.getOutputStream().flush();
                    } catch (IOException closed) {
                        // The same of the connection of its screen stream.
                    }
                }
                Thread.sleep(200);
                // And leaves at last.
                if (other != null) other.close();
                session.close();
                Thread.sleep(200);
            }
            listening = false;
            TestReceiver.exchange(after.control,
                    "TEARDOWN rtsp://192.0.2.1/1 RTSP/1.0\r\nCSeq: 4\r\n", NOTHING);
        } catch (IOException refused) {
            next = "REFUSED (" + refused.getMessage() + "; " + receiver.log + ")";
        }
        if (other != null) other.close();
        if (session != null) session.close();
        // Every sender has left: the receiver counts no connection, once their threads
        // have seen them leave, and the thread that wrote for a channel has ended.
        long deadline = System.nanoTime() + 5_000_000_000L;
        while ((receiver.receiver.connections() > 0 || writesForAChannel())
                && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        Thread.sleep(200);
        int counted = receiver.receiver.connections();
        boolean writes = writesForAChannel();
        System.out.println(name + ": " + blocks + " blocks held, the thread ended after "
                + tookMs + " ms; the next session is " + next + "; " + taken
                + " bytes of bodies still have their room; the sink of the next session was "
                + "told " + TOLD + " for the sender of the one that fell; " + counted
                + " connections are still counted");
        System.out.println("    the receiver wrote: " + lines);
        System.out.println("    threads left: " + TestReceiver.servingThreads());
        receiver.log.clear();
        return served && taken == 0 && TOLD.isEmpty() && counted == 0 && !writes;
    }

    /** A connection that carries a channel, which its sender closes. */
    private static void leaveAChannel(TestReceiver receiver) throws Exception {
        try (Socket channel = receiver.connect(5_000)) {
            TestReceiver.exchange(channel, REVERSE, NOTHING);
            Thread.sleep(200);
        }
        Thread.sleep(500);
        receiver.log.clear();
    }

    /** Whether a thread that writes the requests of a channel is still there. */
    private static boolean writesForAChannel() {
        return TestReceiver.servingThreads().contains("airplay-reverse");
    }

    /** A packet of the screen stream that carries a format the receiver understands. */
    private static byte[] screenFormat() {
        byte[] packet = new byte[128 + SCREEN_FORMAT.length() / 2];
        packet[0] = (byte) (SCREEN_FORMAT.length() / 2);
        packet[4] = 1;
        for (int i = 0; i < SCREEN_FORMAT.length() / 2; i++) {
            packet[128 + i] = (byte) Integer.parseInt(SCREEN_FORMAT.substring(2 * i, 2 * i + 2), 16);
        }
        return packet;
    }
}
