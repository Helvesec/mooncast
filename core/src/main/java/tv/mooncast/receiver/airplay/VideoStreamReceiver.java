package tv.mooncast.receiver.airplay;

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ProtocolException;
import java.net.ServerSocket;
import java.net.Socket;
import javax.crypto.Cipher;
import javax.crypto.ShortBufferException;
import tv.mooncast.receiver.net.DeviceAddresses;
import tv.mooncast.receiver.net.PeerGate;
import tv.mooncast.receiver.net.ServingThreads;

/**
 * Reads the screen stream: a TCP connection from the sender carrying packets of a 128-byte
 * header followed by a payload. Frames are handed over one by one, in order, and the reader
 * waits for each to be taken; it never discards one.
 */
final class VideoStreamReceiver implements Closeable {
    interface Listener {
        /** An AVC decoder configuration record, sent before the first frame and on a format change. */
        void onVideoConfiguration(byte[] record);

        /** One access unit of length-prefixed NAL units. */
        void onVideoPayload(byte[] accessUnit, long senderTimeNs, long arrivalNanoTime)
                throws InterruptedException;

        /**
         * The stream is over; {@code failure} is null when the sender or the owner closed it.
         * Called from the stream's own thread, which the owner may be waiting for inside
         * {@link #close()}: it must not wait for a lock the owner holds.
         */
        void onVideoEnded(IOException failure);

        /**
         * A connection of the local network came that is not the sender's, and was closed:
         * told once for a stream, however many come. Called from the stream's own thread.
         */
        default void onVideoConnectionRefused() { }
    }

    static final int HEADER_BYTES = 128;
    private static final int MAX_PAYLOAD_BYTES = 16 * 1024 * 1024;
    private static final int TYPE_FRAME = 0;
    private static final int TYPE_CONFIGURATION = 1;
    private static final long CLOSE_WAIT_MS = 2_000;

    private final ServerSocket listener;
    private final PeerGate gate;
    private final InetAddress peer;
    private final Cipher cipher;
    private final Listener out;
    private final Runnable activity;
    private final ServingThreads threads;
    /** What {@link #close()} waits for: see {@link StreamWork}. */
    private final StreamWork work = new StreamWork(1);
    /** Made with the stream: a thread that failed for want of memory makes nothing. */
    private final Runnable endAfterAFault = () -> end(null);
    private final Thread thread;
    private volatile Socket connection;
    private volatile boolean closed;
    /**
     * Guards {@link #handingOver}. {@link #close()} interrupts the thread only while a frame
     * is with the listener: that is the one place where the thread may wait, and an interrupt
     * sent at any other moment would still be pending when the listener is told of the end,
     * or, on the socket of a channel that a session gives, would close the connection that
     * the thread reads.
     */
    private final Object handover = new Object();
    private boolean handingOver;

    /**
     * {@code cipher} is null for a stream sent in clear. Of the connections that come to
     * {@code listener}, the stream is the first that {@code gate} serves and that comes from
     * {@code peer}, the address of the sender of the session, or from another that may be of
     * the same device ({@link DeviceAddresses}); null takes any address.
     * {@code threads} makes the thread of the stream.
     */
    VideoStreamReceiver(ServerSocket listener, PeerGate gate, InetAddress peer, Cipher cipher,
            Listener out, Runnable activity, ServingThreads threads) {
        this.listener = listener;
        this.gate = gate;
        this.peer = peer;
        this.cipher = cipher;
        this.out = out;
        this.activity = activity;
        this.threads = threads;
        this.thread = threads.daemon("airplay-video", work.counted(this::run));
    }

    void start() {
        work.start(thread);
    }

    int port() { return listener.getLocalPort(); }

    private void run() {
        IOException failure;
        try {
            failure = read();
        } catch (Throwable fault) {
            // The listener hears of the end all the same. A fault of the end thrown from
            // here would take the place of the one that ended the stream, and the log
            // would then name the thread with a fault that is not the cause: it is told
            // apart, and the first goes on.
            threads.step("Screen stream end", endAfterAFault);
            throw fault;
        }
        end(failure);
    }

    /** Reads the stream to its end; what broke it, or null when it was closed. */
    private IOException read() {
        try {
            Socket socket = accept();
            connection = socket;
            socket.setTcpNoDelay(true);
            DataInputStream in = new DataInputStream(
                    new BufferedInputStream(socket.getInputStream(), 256 * 1024));
            byte[] header = new byte[HEADER_BYTES];
            while (!closed) {
                in.readFully(header);
                int length = littleEndian32(header, 0);
                int type = header[4] & 0xff;
                if (length < 0 || length > MAX_PAYLOAD_BYTES) {
                    throw new ProtocolException("Screen packet of " + length + " bytes");
                }
                byte[] payload = new byte[length];
                in.readFully(payload);
                // Closed while the packet was awaited, and still it came: the connection
                // could not be closed, which happens when no memory is left to close it
                // with. The listener was told that the stream is over, or will be, and
                // its sink may be another's: nothing more is handed to it.
                if (closed) break;
                long arrival = System.nanoTime();
                activity.run();
                if (type == TYPE_FRAME) {
                    if (cipher != null) cipher.update(payload, 0, length, payload, 0);
                    handOver(payload, NtpTime.toNanos(littleEndian64(header, 8)), arrival);
                } else if (type == TYPE_CONFIGURATION) {
                    out.onVideoConfiguration(payload);
                }
                // Other packets keep the connection alive or carry sender statistics.
            }
        } catch (EOFException ended) {
            // The sender closed the stream.
        } catch (IOException broken) {
            if (!closed) return broken;
        } catch (ShortBufferException impossible) {
            return new IOException(impossible);
        } catch (InterruptedException stopped) {
            // close() asked the listener to let go of its frame.
        }
        return null;
    }

    private void end(IOException failure) {
        close();
        // An interrupt that reached a listener about to return was not consumed. The
        // listener tells the decoder of the end from this thread and may wait there.
        Thread.interrupted();
        out.onVideoEnded(failure);
    }

    private void handOver(byte[] payload, long senderTimeNs, long arrival)
            throws InterruptedException {
        synchronized (handover) {
            // Past this point close() knows it has a frame to interrupt; before it, a frame
            // read while the stream was being closed is not handed over at all.
            if (closed) return;
            handingOver = true;
        }
        try {
            out.onVideoPayload(payload, senderTimeNs, arrival);
        } finally {
            synchronized (handover) {
                handingOver = false;
            }
        }
    }

    private Socket accept() throws IOException {
        boolean refusalTold = false;
        while (true) {
            Socket socket = listener.accept();
            boolean taken = false;
            try {
                // Before the address of the sender is looked at: the sender was of the local
                // network when its session opened, and the interfaces may have changed since.
                if (!gate.admits(socket, "screen stream port")) continue;
                if (peer == null || DeviceAddresses.mayBeOfOneDevice(peer,
                        socket.getInetAddress())) {
                    listener.close();
                    taken = true;
                    return socket;
                }
                if (!refusalTold) out.onVideoConnectionRefused();
                refusalTold = true;
            } finally {
                // Whatever came of it, a fault at the gate as well: not left open.
                if (!taken) socket.close();
            }
        }
    }

    /**
     * Stops the stream. A frame waiting for the decoder is interrupted, and when this returns
     * no frame is being handed over and none will be, so the owner can tell the decoder that
     * the stream is closed. A listener that neither returns nor heeds the interrupt is waited
     * for {@link #CLOSE_WAIT_MS} at most.
     */
    @Override public void close() {
        closed = true;
        try {
            listener.close();
        } catch (IOException ignored) {
            // Closing is best effort.
        }
        Socket open = connection;
        if (open != null) {
            try {
                open.close();
            } catch (IOException ignored) {
                // Closing is best effort.
            }
        }
        // Closed from inside a frame handed over: this thread ends when the listener returns.
        if (Thread.currentThread() == thread) return;
        synchronized (handover) {
            if (handingOver) thread.interrupt();
        }
        try {
            work.awaitEnd(CLOSE_WAIT_MS);
        } catch (InterruptedException hurried) {
            Thread.currentThread().interrupt();
        }
    }

    private static int littleEndian32(byte[] bytes, int offset) {
        return (bytes[offset] & 0xff) | (bytes[offset + 1] & 0xff) << 8
                | (bytes[offset + 2] & 0xff) << 16 | (bytes[offset + 3] & 0xff) << 24;
    }

    private static long littleEndian64(byte[] bytes, int offset) {
        return (littleEndian32(bytes, offset) & 0xffffffffL)
                | ((long) littleEndian32(bytes, offset + 4)) << 32;
    }
}
