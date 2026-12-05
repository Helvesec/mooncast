package tv.mooncast.receiver.net;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.channels.ServerSocketChannel;

/**
 * Closes, once in the process, a listener, the listener of a channel and a datagram socket
 * while a thread waits on each, as a session closes its own.
 *
 * <p>The runtime makes something the first time it closes a socket under a thread that
 * waits on it: on HotSpot, the native method that wakes the thread is linked then, and the
 * link is looked up with objects of the heap. The first session that the process closed
 * paid it, and when the thread that closed it had found no memory left the close stopped
 * half made: the socket was said closed and still held its port, its thread waited on,
 * and every sender after it was refused, the memory long since back, until the process
 * was started again. Paid here, as the receiver starts, it is paid with memory.
 */
public final class WaitedCloses {
    /** How long a thread is given to be waiting on its socket, or to end once it is closed. */
    private static final long WAIT_MS = 1_000;
    private static boolean made;

    private WaitedCloses() {}

    /** Makes the closes the first time it is called in the process, and nothing after. */
    public static synchronized void makeOnce() {
        if (made) return;
        made = true;
        InetAddress loopback = InetAddress.getLoopbackAddress();
        try (ServerSocket listener = new ServerSocket(0, 1, loopback);
                ServerSocketChannel channel = ServerSocketChannel.open();
                DatagramSocket datagrams = new DatagramSocket(0, loopback)) {
            channel.bind(new InetSocketAddress(loopback, 0), 1);
            ServerSocket ofTheChannel = channel.socket();
            Thread[] waiting = {
                new Thread(() -> waitOn(listener::accept), "waited-close-accept"),
                new Thread(() -> waitOn(ofTheChannel::accept), "waited-close-channel"),
                new Thread(() -> waitOn(() -> datagrams.receive(new DatagramPacket(new byte[1], 1))),
                        "waited-close-receive"),
            };
            for (Thread thread : waiting) {
                thread.setDaemon(true);
                thread.start();
            }
            for (Thread thread : waiting) awaitWaiting(thread);
            listener.close();
            ofTheChannel.close();
            datagrams.close();
            for (Thread thread : waiting) thread.join(WAIT_MS);
        } catch (IOException | InterruptedException failed) {
            // The receiver serves all the same; a session closed without memory then pays.
            if (failed instanceof InterruptedException) Thread.currentThread().interrupt();
        }
    }

    /**
     * Returns once {@code thread} is seen twice in a native method, which is where it waits
     * on its socket, or after {@link #WAIT_MS}.
     */
    private static void awaitWaiting(Thread thread) throws InterruptedException {
        long deadline = System.nanoTime() + WAIT_MS * 1_000_000L;
        int seen = 0;
        while (seen < 2 && System.nanoTime() - deadline < 0) {
            StackTraceElement[] stack = thread.getStackTrace();
            seen = stack.length > 0 && stack[0].isNativeMethod() ? seen + 1 : 0;
            Thread.sleep(5);
        }
    }

    private interface Wait {
        void run() throws IOException;
    }

    private static void waitOn(Wait wait) {
        try {
            wait.run();
        } catch (IOException closed) {
            // As it should be: the socket was closed under it.
        }
    }
}
