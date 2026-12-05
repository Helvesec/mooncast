package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.net.PeerGate;
import tv.mooncast.receiver.net.PeerRule;

public final class EventChannelPeerTest {
    @Rule public final Timeout limit = Timeout.seconds(12);
    private static final PeerGate OPEN = new PeerGate(PeerRule.ANYONE, line -> {});

    @Test public void anotherAddressInTheSamePrefixIsDrainedWithoutConsumingTheProbe()
            throws Exception {
        Journal journal = new Journal();
        EventCommands probe = probe(journal);
        QueuedListener listener = new QueuedListener();
        EventChannel channel = new EventChannel(listener, OPEN, TestThreads.printing(),
                address(1), probe);
        FakeSocket first = new FakeSocket(address(2));
        FakeSocket second = new FakeSocket(address(2));
        FakeSocket exact = new FakeSocket(address(1));
        channel.start();
        try {
            listener.offer(first);
            first.input.offer(4096);
            assertTrue("another address must be drained", first.input.awaitConsumed(4096));
            assertFalse(first.isClosed());
            first.input.offer(37);
            assertTrue("drain must continue after the first buffer", first.input.awaitConsumed(4133));
            assertFalse(first.isClosed());
            assertEquals(0, first.outputRequests.get());
            first.input.end(false);
            assertTrue(first.closed.await(2, TimeUnit.SECONDS));

            listener.offer(second);
            second.input.offer(19);
            assertTrue(second.input.awaitConsumed(19));
            assertFalse(second.isClosed());
            assertEquals(0, second.outputRequests.get());
            second.input.end(true);
            assertTrue(second.closed.await(2, TimeUnit.SECONDS));

            listener.offer(exact);
            assertTrue(exact.input.readEntered.await(2, TimeUnit.SECONDS));
            probe.position(12_345, result -> {});
            assertTrue("other peers' EOF and read failure must leave the probe available",
                    journal.sent.await(2, TimeUnit.SECONDS));
            assertFalse(exact.isClosed());
            assertTrue(exact.outputRequests.get() > 0);
            assertEquals(1, journal.lines.stream().filter(line ->
                    line.contains("event=connection_ignored") && line.contains("reason=other_peer")).count());
            assertFalse(journal.lines.stream().anyMatch(line -> line.contains("event=stopped")));
            assertFalse(journal.lines.stream().anyMatch(line -> line.contains("2001:")));
        } finally {
            channel.close();
            first.close();
            second.close();
            exact.close();
        }
    }

    @Test public void closingTheSessionReleasesAnActivePassiveDrain() throws Exception {
        QueuedListener listener = new QueuedListener();
        EventChannel channel = new EventChannel(listener, OPEN, TestThreads.printing(),
                address(1), probe(new Journal()));
        FakeSocket other = new FakeSocket(address(2));
        channel.start();
        try {
            listener.offer(other);
            other.input.offer(9);
            assertTrue(other.input.awaitConsumed(9));
            assertFalse(other.isClosed());
            channel.close();
            assertTrue("session close must release the passive connection",
                    other.closed.await(2, TimeUnit.SECONDS));
        } finally {
            channel.close();
            other.close();
        }
    }

    @Test public void anErrorBeforeAnArrowKeepsTheEventConnectionDraining() throws Exception {
        Journal journal = new Journal();
        EventCommands probe = probe(journal);
        QueuedListener listener = new QueuedListener();
        EventChannel channel = new EventChannel(listener, OPEN, TestThreads.printing(),
                address(1), probe);
        FakeSocket exact = new FakeSocket(address(1));
        exact.errorOnInput.set(true);
        channel.start();
        try {
            listener.offer(exact);
            exact.input.offer(4096);
            assertTrue(journal.stopped.await(2, TimeUnit.SECONDS));
            assertTrue(journal.lines.stream().anyMatch(line ->
                    line.contains("event=stopped") && line.contains("reason=channel_fault")));
            assertTrue("a serve Error must fall back to passive draining",
                    exact.input.awaitConsumed(4096));
            assertTrue(exact.inputRequests.get() >= 2);
            assertFalse(exact.isClosed());
            exact.input.offer(37);
            assertTrue("fallback drain must keep reading", exact.input.awaitConsumed(4133));
            assertFalse(exact.isClosed());
            probe.position(12_345, result -> {});
            assertEquals(0, exact.outputRequests.get());
            assertTrue(journal.lines.stream().anyMatch(line ->
                    line.contains("event=skipped") && line.contains("reason=stopped")));
            assertFalse(journal.lines.stream().anyMatch(line -> line.contains("private-fixture")));
        } finally {
            channel.close();
            exact.close();
        }
    }

    private static EventCommands probe(ReceiverLog log) {
        ReceiverInfo info = new ReceiverInfo(ReceiverConfig.builder("fixture",
                ReceiverIdentity.generate()).build());
        return new EventCommands(info, log, 5_000);
    }

    private static InetAddress address(int suffix) throws Exception {
        byte[] address = {0x20, 1, 0x0d, (byte) 0xb8, 0, 0, 0, 1,
                0, 0, 0, 0, 0, 0, 0, (byte) suffix};
        return InetAddress.getByAddress(address);
    }

    private static final class Journal implements ReceiverLog {
        final List<String> lines = new CopyOnWriteArrayList<>();
        final CountDownLatch sent = new CountDownLatch(1);
        final CountDownLatch stopped = new CountDownLatch(1);
        @Override public void info(String line) {
            lines.add(line);
            if (line.contains(" event=sent ")) sent.countDown();
            if (line.contains(" event=stopped ")) stopped.countDown();
        }
        @Override public void warn(String line, Throwable failure) {
            throw new AssertionError("Unexpected probe warning", failure);
        }
    }

    private static final class QueuedListener extends ServerSocket {
        private final ArrayDeque<Socket> waiting = new ArrayDeque<>();
        private boolean ended;
        QueuedListener() throws IOException {}
        synchronized void offer(Socket socket) { waiting.addLast(socket); notifyAll(); }
        @Override public synchronized Socket accept() throws IOException {
            while (waiting.isEmpty() && !ended) {
                try { wait(); }
                catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted fixture listener", stopped);
                }
            }
            if (ended) throw new SocketException("Fixture listener closed");
            return waiting.removeFirst();
        }
        @Override public synchronized void close() { ended = true; notifyAll(); }
    }

    private static final class FakeSocket extends Socket {
        final Feed input = new Feed();
        final CountDownLatch closed = new CountDownLatch(1);
        final AtomicBoolean ended = new AtomicBoolean();
        final AtomicInteger outputRequests = new AtomicInteger();
        final AtomicInteger inputRequests = new AtomicInteger();
        final AtomicBoolean errorOnInput = new AtomicBoolean();
        final InetAddress address;
        FakeSocket(InetAddress address) { this.address = address; }
        @Override public InetAddress getInetAddress() { return address; }
        @Override public InputStream getInputStream() {
            inputRequests.incrementAndGet();
            if (errorOnInput.getAndSet(false)) throw new AssertionError("private-fixture");
            return input;
        }
        @Override public OutputStream getOutputStream() {
            outputRequests.incrementAndGet();
            return new ByteArrayOutputStream();
        }
        @Override public boolean isClosed() { return ended.get(); }
        @Override public void close() {
            ended.set(true);
            input.end(false);
            closed.countDown();
        }
    }

    private static final class Feed extends InputStream {
        final CountDownLatch readEntered = new CountDownLatch(1);
        private int available;
        private int consumed;
        private boolean ended;
        private boolean fail;
        synchronized void offer(int count) { available += count; notifyAll(); }
        synchronized void end(boolean failure) { ended = true; fail = failure; notifyAll(); }
        synchronized boolean awaitConsumed(int count) throws InterruptedException {
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (consumed < count) {
                long remaining = until - System.nanoTime();
                if (remaining <= 0) return false;
                TimeUnit.NANOSECONDS.timedWait(this, remaining);
            }
            return true;
        }
        @Override public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 255;
        }
        @Override public synchronized int read(byte[] bytes, int offset, int length) throws IOException {
            readEntered.countDown();
            while (available == 0 && !ended) {
                try { wait(); }
                catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted fixture input", stopped);
                }
            }
            if (available == 0) {
                if (fail) throw new IOException("Fixture read failed");
                return -1;
            }
            int count = Math.min(available, length);
            java.util.Arrays.fill(bytes, offset, offset + count, (byte) 0);
            available -= count;
            consumed += count;
            notifyAll();
            return count;
        }
    }
}
