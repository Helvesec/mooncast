package tv.mooncast.receiver.harness;

import java.io.Closeable;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The sender's timing port: the receiver asks what time it is on the sender's clock, and each
 * answer carries when the question arrived and when the answer left.
 */
final class TimingResponder implements Closeable {
    private static final long TIMING_EPOCH_SECONDS = 2_208_988_800L;
    private static final int COMPACT_BYTES = 32;
    private static final int NTP_BYTES = 48;

    private final DatagramSocket socket;
    private final FakeClock clock;
    private final TimingLayout layout;
    private final Thread thread;
    private final AtomicInteger answers = new AtomicInteger();
    private volatile boolean closed;

    TimingResponder(InetAddress local, FakeClock clock, TimingLayout layout) throws IOException {
        this.socket = new DatagramSocket(new InetSocketAddress(local, 0));
        this.clock = clock;
        this.layout = layout;
        this.thread = new Thread(this::run, "sender-timing");
        this.thread.setDaemon(true);
    }

    void start() { thread.start(); }

    int port() { return socket.getLocalPort(); }

    int answers() { return answers.get(); }

    /**
     * The clock as a real sender puts it in a timing reply: in NTP form, counted from 1900,
     * while the frames carry the same clock counted from 1970.
     */
    private long timingStamp() {
        return Wire.ntpFromNanos(clock.nowNs()) + (TIMING_EPOCH_SECONDS << 32);
    }

    private void run() {
        byte[] buffer = new byte[128];
        try {
            while (!closed) {
                DatagramPacket request = new DatagramPacket(buffer, buffer.length);
                socket.receive(request);
                long received = timingStamp();
                byte[] reply = null;
                if (layout == TimingLayout.COMPACT && request.getLength() == COMPACT_BYTES
                        && (buffer[1] & 0x7f) == 0x52) {
                    reply = new byte[COMPACT_BYTES];
                    reply[0] = (byte) 0x80;
                    reply[1] = (byte) 0xd3;
                    reply[3] = 0x07;
                    // The request's send time comes back so the receiver can match the pair.
                    System.arraycopy(buffer, 24, reply, 8, 8);
                    Wire.putBigEndian64(reply, 16, received);
                    Wire.putBigEndian64(reply, 24, timingStamp());
                } else if (layout == TimingLayout.NTP && request.getLength() == NTP_BYTES
                        && (buffer[0] & 0x07) == 3) {
                    reply = new byte[NTP_BYTES];
                    reply[0] = 0x24;
                    reply[1] = 1;
                    System.arraycopy(buffer, 40, reply, 24, 8);
                    Wire.putBigEndian64(reply, 32, received);
                    Wire.putBigEndian64(reply, 40, timingStamp());
                }
                if (reply != null) {
                    socket.send(new DatagramPacket(reply, reply.length, request.getSocketAddress()));
                    answers.incrementAndGet();
                }
            }
        } catch (IOException ended) {
            // Closing the socket is how the responder is stopped.
        }
    }

    @Override public void close() {
        closed = true;
        socket.close();
    }
}
