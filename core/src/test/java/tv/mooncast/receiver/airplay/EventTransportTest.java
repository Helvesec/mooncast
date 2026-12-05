package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketOption;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.SocketChannel;
import java.nio.channels.spi.SelectorProvider;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

public final class EventTransportTest {
    @Rule public final Timeout limit = Timeout.seconds(10);

    @Test public void clearRequestPassesWhileTheChannelReaderIsBlocked() throws Exception {
        requestPassesWhileReading();
    }

    private static void requestPassesWhileReading() throws Exception {
        ReceiverInfo info = new ReceiverInfo(ReceiverConfig.builder("fixture",
                ReceiverIdentity.generate()).build());
        CountDownLatch sent = new CountDownLatch(1);
        ReceiverLog journal = new ReceiverLog() {
            @Override public void info(String line) {
                if (line.contains(" event=sent ")) sent.countDown();
            }
            @Override public void warn(String line, Throwable fault) {
                throw new AssertionError("Unexpected probe warning", fault);
            }
        };
        SharedLockSocket socket = new SharedLockSocket();
        EventCommands probe = new EventCommands(info, journal, 5_000);
        FutureTask<Void> reader = new FutureTask<>(() -> { probe.serve(socket); return null; });
        Thread thread = new Thread(reader, "event-transport-reader");
        thread.setDaemon(true);
        thread.start();
        try {
            assertTrue(socket.channel.readEntered.await(2, TimeUnit.SECONDS));
            assertEquals(0, socket.channel.writeCalls.get());
            probe.position(12_345, result -> {});
            assertTrue("request must complete while the peer remains silent",
                    sent.await(2, TimeUnit.SECONDS));
            assertFalse("reader must still be waiting for the peer", reader.isDone());
            assertEquals("input adaptor must not be used", 0, socket.inputRequests.get());
            assertEquals("output adaptor must not be used", 0, socket.outputRequests.get());
            byte[] request = EventCommandMessage.request(1, EventCommandMessage.updateInfo(info));
            ByteArrayOutputStream expected = new ByteArrayOutputStream();
            expected.write(request);
            assertArrayEquals(expected.toByteArray(), socket.channel.written.toByteArray());
            assertTrue("partial channel writes must be completed", socket.channel.writeCalls.get() > 1);
        } finally {
            probe.close();
            socket.close();
            reader.get(2, TimeUnit.SECONDS);
        }
    }

    /** Android's adaptor holds one blocking lock across either stream's blocking call. */
    private static final class SharedLockSocket extends Socket {
        final IndependentChannel channel = new IndependentChannel(this);
        final AtomicInteger inputRequests = new AtomicInteger();
        final AtomicInteger outputRequests = new AtomicInteger();

        @Override public SocketChannel getChannel() { return channel; }
        @Override public boolean isClosed() { return !channel.isOpen(); }
        @Override public void close() throws IOException { channel.close(); }

        @Override public InputStream getInputStream() {
            inputRequests.incrementAndGet();
            return new InputStream() {
                @Override public int read() throws IOException {
                    byte[] one = new byte[1];
                    return read(one, 0, 1) < 0 ? -1 : one[0] & 255;
                }
                @Override public int read(byte[] bytes, int offset, int length) throws IOException {
                    synchronized (channel.blockingLock()) {
                        return channel.read(ByteBuffer.wrap(bytes, offset, length));
                    }
                }
            };
        }

        @Override public OutputStream getOutputStream() {
            outputRequests.incrementAndGet();
            return new OutputStream() {
                @Override public void write(int value) throws IOException {
                    write(new byte[] {(byte) value});
                }
                @Override public void write(byte[] bytes, int offset, int length) throws IOException {
                    synchronized (channel.blockingLock()) {
                        ByteBuffer source = ByteBuffer.wrap(bytes, offset, length);
                        while (source.hasRemaining()) channel.write(source);
                    }
                }
            };
        }
    }

    /** Its read blocks independently of write, as SocketChannelImpl does on Android. */
    private static final class IndependentChannel extends SocketChannel {
        final CountDownLatch readEntered = new CountDownLatch(1);
        final CountDownLatch closed = new CountDownLatch(1);
        final AtomicInteger writeCalls = new AtomicInteger();
        final ByteArrayOutputStream written = new ByteArrayOutputStream();
        final Socket socket;

        IndependentChannel(Socket socket) {
            super(SelectorProvider.provider());
            this.socket = socket;
        }

        @Override public int read(ByteBuffer target) throws IOException {
            if (!target.hasRemaining()) return 0;
            readEntered.countDown();
            try { closed.await(); }
            catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted fixture read", interrupted);
            }
            return -1;
        }

        @Override public int write(ByteBuffer source) throws IOException {
            if (!isOpen()) throw new ClosedChannelException();
            int count = Math.min(7, source.remaining());
            byte[] part = new byte[count];
            source.get(part);
            written.write(part);
            writeCalls.incrementAndGet();
            return count;
        }

        @Override protected void implCloseSelectableChannel() { closed.countDown(); }
        @Override protected void implConfigureBlocking(boolean block) {}
        @Override public Socket socket() { return socket; }
        @Override public boolean isConnected() { return true; }
        @Override public boolean isConnectionPending() { return false; }
        @Override public SocketAddress getRemoteAddress() { return null; }
        @Override public SocketAddress getLocalAddress() { return null; }
        @Override public Set<SocketOption<?>> supportedOptions() { return Set.of(); }
        @Override public <T> T getOption(SocketOption<T> option) { throw new UnsupportedOperationException(); }
        @Override public <T> SocketChannel setOption(SocketOption<T> option, T value) {
            throw new UnsupportedOperationException();
        }
        @Override public SocketChannel bind(SocketAddress address) { throw new UnsupportedOperationException(); }
        @Override public SocketChannel shutdownInput() { throw new UnsupportedOperationException(); }
        @Override public SocketChannel shutdownOutput() { throw new UnsupportedOperationException(); }
        @Override public boolean connect(SocketAddress address) { throw new UnsupportedOperationException(); }
        @Override public boolean finishConnect() { throw new UnsupportedOperationException(); }
        @Override public long read(ByteBuffer[] targets, int offset, int length) {
            throw new UnsupportedOperationException();
        }
        @Override public long write(ByteBuffer[] sources, int offset, int length) {
            throw new UnsupportedOperationException();
        }
    }
}
