package tv.mooncast.receiver.airplay;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.InetAddress;
import tv.mooncast.receiver.net.PeerGate;
import tv.mooncast.receiver.net.ServingThreads;

/**
 * The connection a sender opens next to the control connection for the life of a session.
 * Without commands it drains bytes. It writes only after a music bar position request.
 */
final class EventChannel implements Closeable {
    /** Pause before the listener is asked again after it failed to accept. */
    private static final long ACCEPT_RETRY_MS = 100;
    /** How long a close waits for the thread to leave the listener. */
    private static final long CLOSE_WAIT_MS = 2_000;

    private final ServerSocket listener;
    private final PeerGate gate;
    private final Thread thread;
    private final InetAddress peer;
    private final EventCommands commands;
    private volatile Socket connection;
    private volatile boolean closed;
    /** True while the thread waits in the listener; guarded by this object. */
    private boolean accepting;
    private boolean otherPeerReported;
    private boolean acceptFailureReported;

    /**
     * {@code gate} says which of the connections that come to {@code listener} are served;
     * {@code threads} makes the thread that serves them.
     */
    EventChannel(ServerSocket listener, PeerGate gate, ServingThreads threads) {
        this(listener, gate, threads, null, null);
    }

    EventChannel(ServerSocket listener, PeerGate gate, ServingThreads threads,
            InetAddress peer, EventCommands commands) {
        this.listener = listener;
        this.gate = gate;
        this.peer = peer;
        this.commands = commands;
        this.thread = threads.daemon("airplay-events", this::run);
    }

    void start() { thread.start(); }

    int port() { return listener.getLocalPort(); }

    private void run() {
        byte[] sink = new byte[4096];
        while (!closed) {
            Socket accepted;
            try {
                accepted = accept();
            } catch (IOException failure) {
                if (!closed && !acceptFailureReported && commands != null) {
                    acceptFailureReported = true;
                    commands.acceptFailed();
                }
                // No command connection was accepted. Retry without consuming commands;
                // session closure stops them through close().
                // A closed listener ends the loop. Any other failure, no file descriptor
                // left for instance, is likely to repeat: asking again at once would keep a
                // processor busy for nothing until the session closes.
                if (!pauseUnlessClosed()) return;
                continue;
            }
            boolean commandConnection = false;
            try (Socket socket = accepted) {
                // The port is open on every interface, as the control port is, and for as
                // long as the session: what is not of the local network is not read here
                // either. Asked where the connection is closed whatever comes of it.
                if (!gate.admits(socket, "event port")) continue;
                connection = socket;
                // close() may have looked for the connection before it was there: nobody
                // else would close it, and it would be read for as long as its sender
                // kept it open.
                if (closed) continue;
                if (commands != null && (peer == null || peer.equals(socket.getInetAddress()))) {
                    commandConnection = true;
                    // The gate and listener retain the session's fault policy; only the
                    // event commands are isolated from it, including an exhausted heap.
                    try { commands.serve(socket); }
                    catch (Throwable failed) {
                        commands.stop("channel_fault");
                        if (!socket.isClosed()) drain(socket, sink);
                    }
                    continue;
                }
                if (commands != null && !otherPeerReported) {
                    otherPeerReported = true;
                    commands.ignoredPeer();
                }
                drain(socket, sink);
            } catch (IOException ended) {
                if (commandConnection) commands.stop("connection_error");
            }
        }
    }

    private static void drain(Socket socket, byte[] sink) throws IOException {
        InputStream in = EventTransport.input(socket);
        while (in.read(sink) >= 0) { /* Preserve passive draining after command failure. */ }
    }

    /**
     * Waits for the next connection. A listener closed under the thread that waits on it
     * gives its port back only once that thread has left it, which may be after the close
     * returned: {@link #close()} waits for it, so that on a host whose session ports are
     * fixed the next session finds the event port free.
     */
    private Socket accept() throws IOException {
        synchronized (this) {
            accepting = true;
        }
        try {
            return listener.accept();
        } finally {
            synchronized (this) {
                accepting = false;
                notifyAll();
            }
        }
    }

    /** Waits a moment, or until the channel is closed; false when it is. */
    private synchronized boolean pauseUnlessClosed() {
        long until = System.nanoTime() + ACCEPT_RETRY_MS * 1_000_000L;
        try {
            long leftMs;
            while (!closed && (leftMs = (until - System.nanoTime()) / 1_000_000L) > 0) {
                wait(leftMs);
            }
        } catch (InterruptedException stopping) {
            Thread.currentThread().interrupt();
            return false;
        }
        return !closed;
    }

    @Override public void close() {
        synchronized (this) {
            closed = true;
            notifyAll();
        }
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
        awaitOutOfTheListener();
        // Give back the port even when commands cannot allocate their last log line.
        if (commands != null) commands.close();
    }

    /** Waits until the thread is out of the listener, {@link #CLOSE_WAIT_MS} at most. */
    private synchronized void awaitOutOfTheListener() {
        long until = System.nanoTime() + CLOSE_WAIT_MS * 1_000_000L;
        long leftMs;
        try {
            while (accepting && (leftMs = (until - System.nanoTime()) / 1_000_000L) > 0) {
                wait(leftMs);
            }
        } catch (InterruptedException hurried) {
            Thread.currentThread().interrupt();
        }
    }
}
