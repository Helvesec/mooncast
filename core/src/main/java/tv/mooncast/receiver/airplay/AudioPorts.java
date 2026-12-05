package tv.mooncast.receiver.airplay;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.SocketAddress;
import java.net.SocketTimeoutException;
import tv.mooncast.receiver.net.ServingThreads;

/**
 * The two ports of one audio stream and the thread that reads each: what a datagram is, by its
 * type and its length, and whose, by {@link SenderDatagrams}. A frame of sound comes on the data
 * port; the control port carries the synchronisation packets, and the frames sent again. What is none of these is
 * not read, which the log is told once for each type ({@link UnreadDatagrams}).
 */
final class AudioPorts {
    /** What the datagrams of the two ports are, told on the thread of the port each came to. */
    interface Reader {
        /** The frame that starts at {@code offset} of {@code packet}, RTP header included. */
        void onFrame(byte[] packet, int offset, int length, long arrival, boolean resent);
        void onSync(byte[] packet, SocketAddress source, long arrival);
        /** No datagram came to the data port for a while. */
        void onDataIdle(long now);
    }

    static final int RTP_HEADER_BYTES = 12;
    private static final int PAYLOAD_TYPE_AUDIO = 0x60;
    private static final int PAYLOAD_TYPE_SYNC = 0x54;
    private static final int PAYLOAD_TYPE_RESENT = 0x56;

    private final DatagramSocket data;
    private final DatagramSocket control;
    private final SenderDatagrams fromSender;
    private final Reader reader;
    private final Runnable activity;
    private final ReceiverLog log;
    /** What {@link #close} waits for: see {@link StreamWork}. */
    private final StreamWork work = new StreamWork(2);
    private final Thread dataThread;
    private final Thread controlThread;
    private volatile boolean closed;

    AudioPorts(DatagramSocket data, DatagramSocket control, SenderDatagrams fromSender,
            Reader reader, Runnable activity, ReceiverLog log, ServingThreads threads) {
        this.data = data;
        this.control = control;
        this.fromSender = fromSender;
        this.reader = reader;
        this.activity = activity;
        this.log = log;
        this.dataThread = threads.daemon("airplay-audio", work.counted(this::receiveData));
        this.controlThread = threads.daemon("airplay-audio-control",
                work.counted(this::receiveControl));
    }

    void start() {
        work.start(dataThread, controlThread);
    }

    int dataPort() { return data.getLocalPort(); }
    int controlPort() { return control.getLocalPort(); }

    /** Set before anything else of the closing: whatever still runs then ends by itself. */
    boolean closed() { return closed; }

    private void receiveData() {
        UnreadDatagrams unread = new UnreadDatagrams("Audio data port", log);
        byte[] buffer = new byte[4096];
        try {
            data.setSoTimeout(20);
            while (!closed) {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                try {
                    data.receive(packet);
                } catch (SocketTimeoutException idle) {
                    reader.onDataIdle(System.nanoTime());
                    continue;
                }
                if (!fromSender.takes(packet.getAddress())) continue;
                if (packet.getLength() < RTP_HEADER_BYTES
                        || (buffer[1] & 0x7f) != PAYLOAD_TYPE_AUDIO) {
                    unread.came(buffer, packet.getLength());
                    continue;
                }
                activity.run();
                reader.onFrame(buffer, 0, packet.getLength(), System.nanoTime(), false);
            }
        } catch (IOException failure) {
            if (!closed) log.warn("Audio stream stopped", failure);
        }
    }

    private void receiveControl() {
        UnreadDatagrams unread = new UnreadDatagrams("Audio control port", log);
        byte[] buffer = new byte[4096];
        try {
            while (!closed) {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                control.receive(packet);
                if (!fromSender.takes(packet.getAddress())) continue;
                int length = packet.getLength();
                int type = length < 4 ? -1 : buffer[1] & 0x7f;
                if (type == PAYLOAD_TYPE_SYNC && length >= 20) {
                    reader.onSync(buffer, packet.getSocketAddress(), System.nanoTime());
                } else if (type == PAYLOAD_TYPE_RESENT && length >= 4 + RTP_HEADER_BYTES) {
                    reader.onFrame(buffer, 4, length - 4, System.nanoTime(), true);
                } else {
                    unread.came(buffer, length);
                }
            }
        } catch (IOException failure) {
            if (!closed) log.warn("Audio control stopped", failure);
        }
    }

    /**
     * Closes both ports and waits {@code waitMs} at most for their threads to end. A thread
     * inside a frame it hands over is interrupted.
     */
    void close(long waitMs) {
        closed = true;
        data.close();
        control.close();
        Thread current = Thread.currentThread();
        // Closed from inside a frame handed over: that thread ends when the listener returns.
        if (current == dataThread || current == controlThread) return;
        // Both threads end now and tell the listener nothing more: an interrupt left pending
        // on them reaches nobody. It frees the one inside the listener, and the other if it
        // waits for the state behind it.
        dataThread.interrupt();
        controlThread.interrupt();
        try {
            work.awaitEnd(waitMs);
        } catch (InterruptedException hurried) {
            current.interrupt();
        }
    }
}
