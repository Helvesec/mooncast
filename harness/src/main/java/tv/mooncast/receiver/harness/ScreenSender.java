package tv.mooncast.receiver.harness;

import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

/**
 * Sends the screen stream: packets of a 128-byte header and a payload on one TCP connection.
 * The decoder configuration goes first, then one packet per picture at the chosen rate, and a
 * payload-less packet every second, as a sender does to show it is alive.
 *
 * <p>Writes block when the receiver stops reading; the pictures are then late, never dropped,
 * which is how a slow decoder holds a sender back.
 *
 * <p>A picture is stamped with the instant it is sent at, plus the lead of the sender. With
 * an {@link ArrivalDelay} it is stamped with the instant of its turn instead, and leaves as
 * much later as that delay says: it then arrives late against its own stamp, as the
 * pictures of a sender do that a network holds back.
 */
public final class ScreenSender implements Closeable {
    interface Pacing {
        Pacing REAL_TIME = new Pacing() {
            @Override public long nanoTime() { return System.nanoTime(); }
            @Override public void parkNanos(long waitNs) { LockSupport.parkNanos(waitNs); }
        };

        long nanoTime();
        void parkNanos(long waitNs);
    }

    static final int HEADER_BYTES = 128;
    private static final int TYPE_PICTURE = 0;
    private static final int TYPE_CONFIGURATION = 1;
    private static final int TYPE_HEARTBEAT = 2;
    private static final long HEARTBEAT_PERIOD_NS = 1_000_000_000L;

    private final Socket socket;
    private final OutputStream out;
    private final FakeClock clock;
    private final long leadNs;
    private final ArrivalDelay hold;
    private final AtomicLong framesSent = new AtomicLong();
    private final AtomicLong heartbeatsSent = new AtomicLong();
    private final CountDownLatch finished = new CountDownLatch(1);
    private Thread thread;
    private volatile IOException failure;
    private volatile boolean closed;

    /**
     * @param leadNs how far ahead of the instant it is sent a picture is stamped: the margin
     *        a sender leaves the receiver to decode and show it; negative for a sender that
     *        stamps its pictures behind that instant
     * @param hold how much later than its turn each picture leaves
     */
    ScreenSender(Socket socket, FakeClock clock, long leadNs, ArrivalDelay hold)
            throws IOException {
        this.socket = socket;
        this.out = socket.getOutputStream();
        this.clock = clock;
        this.leadNs = leadNs;
        this.hold = hold;
    }

    /**
     * Starts sending {@code frameCount} pictures, taking the clip again from its first picture
     * (a key frame) whenever it runs out.
     *
     * @param framesPerSecond the rate; zero sends as fast as the receiver takes them
     */
    void start(H264Clip clip, double framesPerSecond, long frameCount) {
        start(clip, framesPerSecond, frameCount, Pacing.REAL_TIME);
    }

    synchronized void start(H264Clip clip, double framesPerSecond, long frameCount, Pacing pacing) {
        if (thread != null) throw new IllegalStateException("Screen stream already started");
        thread = new Thread(() -> run(clip, framesPerSecond, frameCount, pacing), "sender-screen");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Sends a decoder configuration, for a caller that paces the stream itself instead of
     * calling {@link #start}: the first one before any picture, another whenever the format
     * of the pictures changes. A phone that is turned sends one, then a key frame.
     */
    public void sendConfiguration(byte[] record) throws IOException {
        write(TYPE_CONFIGURATION, record, clock.nowNs() + leadNs);
    }

    /**
     * Sends one picture, for a caller that paces the stream itself.
     *
     * @param lengthPrefixed the NAL units of the picture, each behind its four-byte length
     * @param senderTimeNs what the picture is stamped with, on the sender's clock
     */
    public void sendPicture(byte[] lengthPrefixed, long senderTimeNs) throws IOException {
        write(TYPE_PICTURE, lengthPrefixed, senderTimeNs);
        framesSent.incrementAndGet();
    }

    /** Sends the payload-less packet that shows the sender alive, for such a caller. */
    public void sendHeartbeat() throws IOException {
        write(TYPE_HEARTBEAT, new byte[0], clock.nowNs() + leadNs);
        heartbeatsSent.incrementAndGet();
    }

    /** Pictures handed to the connection so far. */
    public long framesSent() { return framesSent.get(); }

    public long heartbeatsSent() { return heartbeatsSent.get(); }

    /** Waits until every picture is sent or the connection broke; false on timeout. */
    public boolean awaitFinished(long timeoutMs) throws InterruptedException {
        return finished.await(timeoutMs, TimeUnit.MILLISECONDS);
    }

    /**
     * Finishes this side of the stream and waits until the receiver has read it to EOF.
     * The receiver closes its side only after every complete packet has been handed over,
     * so this is the acknowledgement needed before a control-channel teardown.
     */
    public boolean finishAndAwaitDrained(long timeoutMs) throws InterruptedException {
        long deadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        if (!awaitFinished(timeoutMs) || failure != null) return false;
        try {
            socket.shutdownOutput();
            long leftMs = TimeUnit.NANOSECONDS.toMillis(deadlineNs - System.nanoTime());
            if (leftMs <= 0) return false;
            socket.setSoTimeout((int) Math.min(Integer.MAX_VALUE, Math.max(1, leftMs)));
            return socket.getInputStream().read() < 0;
        } catch (SocketTimeoutException notDrained) {
            return false;
        } catch (IOException closedEarly) {
            return false;
        }
    }

    /** Why sending stopped early, or null. */
    public IOException failure() { return failure; }

    private void run(H264Clip clip, double framesPerSecond, long frameCount, Pacing pacing) {
        try {
            List<byte[]> pictures = new ArrayList<>();
            for (H264Clip.AccessUnit unit : clip.accessUnits()) pictures.add(unit.lengthPrefixed());
            sendConfiguration(clip.decoderConfiguration());
            long startNs = pacing.nanoTime();
            long lastHeartbeatNs = startNs;
            for (long frame = 0; frame < frameCount && !closed; frame++) {
                long turnNs = Long.MIN_VALUE;
                if (framesPerSecond > 0) {
                    turnNs = startNs + (long) (frame * 1_000_000_000.0 / framesPerSecond);
                    long leavesNs = turnNs + hold.heldNs(frame, turnNs - startNs);
                    long waitNs;
                    while (!closed && (waitNs = leavesNs - pacing.nanoTime()) > 0) {
                        pacing.parkNanos(waitNs);
                    }
                }
                if (pacing.nanoTime() - lastHeartbeatNs >= HEARTBEAT_PERIOD_NS) {
                    sendHeartbeat();
                    lastHeartbeatNs = pacing.nanoTime();
                }
                // Held back, a picture keeps the stamp of its turn; else the stamp is taken
                // as it leaves, which a sender held back by the receiver leaves late too.
                boolean held = turnNs != Long.MIN_VALUE && !hold.none();
                sendPicture(pictures.get((int) (frame % pictures.size())),
                        clock.at(held ? turnNs : pacing.nanoTime()) + leadNs);
            }
        } catch (IOException broken) {
            if (!closed) failure = broken;
        } finally {
            finished.countDown();
        }
    }

    /** One packet: payload size, packet type, and the sender's time, then the payload. */
    private void write(int type, byte[] payload, long senderTimeNs) throws IOException {
        byte[] packet = new byte[HEADER_BYTES + payload.length];
        Wire.putLittleEndian32(packet, 0, payload.length);
        packet[4] = (byte) type;
        Wire.putLittleEndian64(packet, 8, Wire.ntpFromNanos(senderTimeNs));
        System.arraycopy(payload, 0, packet, HEADER_BYTES, payload.length);
        out.write(packet);
        out.flush();
    }

    @Override public void close() {
        closed = true;
        try {
            socket.close();
        } catch (IOException ignored) {
            // Closing is best effort.
        }
        Thread running;
        synchronized (this) {
            running = thread;
        }
        if (running != null) LockSupport.unpark(running);
    }
}
