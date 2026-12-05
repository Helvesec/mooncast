package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

/** Commands failures must end only its optional exchange, including when a write cannot return. */
public final class EventCommandsSafetyTest {
    @Rule public final Timeout limit = Timeout.seconds(10);

    @Test public void theRealDeadlineRunsWhileTheWriterIsBlocked() throws Exception {
        Journal journal = new Journal();
        try (Rig rig = new Rig(journal, 2_000, true)) {
            assertTrue(journal.connected.await(2, TimeUnit.SECONDS));
            java.util.concurrent.CompletableFuture<MusicCommand.Result> result =
                    new java.util.concurrent.CompletableFuture<>();
            assertTrue(rig.commands.position(12_345, result::complete));
            assertTrue(rig.socket.writeEntered.await(2, TimeUnit.SECONDS));
            assertEquals(MusicCommand.Result.TIMED_OUT, result.get(4, TimeUnit.SECONDS));
            assertTrue(rig.socket.closed.await(2, TimeUnit.SECONDS));
            assertEquals(1, rig.socket.closes.get());
        }
    }

    @Test public void anAbsoluteDeadlineReleasesABlockedWriterAndPreventsFurtherWrites()
            throws Exception {
        Journal journal = new Journal();
        try (Rig rig = new Rig(journal, new ManualEventDeadlines(), true)) {
            assertTrue(journal.connected.await(2, TimeUnit.SECONDS));
            rig.commands.position(12_345, ignored -> {});
            assertTrue(rig.socket.writeEntered.await(2, TimeUnit.SECONDS));
            rig.deadlines.expire(1);
            assertTrue("deadline did not close the blocked socket",
                    rig.socket.closed.await(2, TimeUnit.SECONDS));
            rig.reader.get(2, TimeUnit.SECONDS);
            assertTrue(journal.stopped.await(2, TimeUnit.SECONDS));
            assertTrue(journal.contains("event=stopped", "reason=deadline"));
            assertEquals(1, rig.socket.closes.get());
            assertEquals(1, rig.socket.writes.get());
            assertEquals(0, rig.socket.bytes.get());
            rig.commands.position(22_345, ignored -> {});
            assertTrue(journal.contains("event=skipped", "reason=stopped"));
            assertEquals(1, rig.socket.writes.get());
            assertFalse(journal.lines.toString().contains("private-fixture"));
            assertFalse(Thread.currentThread().isInterrupted());
        }
    }

    @Test public void aRefusalWhileWriteIsHeldKeepsTheSocketAndDrain() throws Exception {
        Journal journal = new Journal();
        try (Rig rig = new Rig(journal, 30_000, true)) {
            assertTrue(journal.connected.await(2, TimeUnit.SECONDS));
            java.util.concurrent.CompletableFuture<MusicCommand.Result> result =
                    new java.util.concurrent.CompletableFuture<>();
            assertTrue(rig.commands.position(12_345, result::complete));
            assertTrue(rig.socket.writeEntered.await(2, TimeUnit.SECONDS));
            rig.socket.input.feed("RTSP/1.0 400 Bad Request\r\nCSeq: 1\r\nContent-Length: 0\r\n\r\n");
            assertEquals(MusicCommand.Result.REJECTED, result.get(2, TimeUnit.SECONDS));
            assertEquals(0, rig.socket.closes.get());
            assertDraining(rig);
            rig.socket.releaseWrite.countDown();
        }
    }

    @Test public void anEarlyAckCannotLetTheNextWriterOccupyItsDeadlineThread() throws Exception {
        Journal journal = new Journal();
        try (Rig rig = new Rig(journal, new ManualEventDeadlines(), true)) {
            assertTrue(journal.connected.await(2, TimeUnit.SECONDS));
            java.util.concurrent.CompletableFuture<MusicCommand.Result> result =
                    new java.util.concurrent.CompletableFuture<>();
            assertTrue(rig.commands.position(12_345, result::complete));
            assertTrue(rig.socket.writeEntered.await(2, TimeUnit.SECONDS));
            // The peer can reply before write/flush returns. The next writer must not
            // occupy the thread that enforces the response deadline.
            Thread.sleep(300);
            rig.socket.input.feed("RTSP/1.0 200 OK\r\nCSeq: 1\r\nContent-Length: 0\r\n\r\n");
            rig.deadlines.expire(2);
            assertTrue(rig.socket.closed.await(2, TimeUnit.SECONDS));
            assertEquals(MusicCommand.Result.TIMED_OUT, result.get(2, TimeUnit.SECONDS));
            assertEquals(1, rig.socket.writes.get());
            assertTrue(journal.contains("event=stopped", "kind=position"));
        }
    }

    @Test public void aDeadlineDuringThePositionWriteReportsAClosedSocketAndUnsentTarget()
            throws Exception {
        Journal journal = new Journal();
        try (Rig rig = new Rig(journal, new ManualEventDeadlines(), false)) {
            rig.socket.blockedWriteNumber = 2;
            assertTrue(journal.connected.await(2, TimeUnit.SECONDS));
            java.util.concurrent.CompletableFuture<MusicCommand.Result> result =
                    new java.util.concurrent.CompletableFuture<>();
            assertTrue(rig.commands.position(12_345, result::complete));
            assertTrue(journal.sent.await(2, TimeUnit.SECONDS));
            rig.socket.input.feed("RTSP/1.0 200 OK\r\nContent-Length: 0\r\n\r\n");
            assertTrue(rig.socket.positionWriteEntered.await(2, TimeUnit.SECONDS));
            rig.deadlines.expire(2);
            assertEquals(MusicCommand.Result.TIMED_OUT, result.get(2, TimeUnit.SECONDS));
            assertEquals(1, rig.socket.closes.get());
            assertTrue(journal.contains("event=stopped reason=deadline kind=position", "event_socket=closed"));
            assertTrue(journal.contains("event=position target_ms=12345 sent=false", "result=TIMED_OUT"));
        }
    }

    @Test public void aWriterErrorStopsImmediatelyInsteadOfWaitingForItsDeadline()
            throws Exception {
        Journal journal = new Journal();
        try (Rig rig = new Rig(journal, 30_000, false)) {
            assertTrue(journal.connected.await(2, TimeUnit.SECONDS));
            rig.socket.failWrite.set(true);
            java.util.concurrent.CompletableFuture<MusicCommand.Result> result =
                    new java.util.concurrent.CompletableFuture<>();
            rig.commands.position(12_345, result::complete);
            assertTrue(rig.socket.writeEntered.await(2, TimeUnit.SECONDS));
            assertTrue("writer Error was swallowed until the deadline",
                    journal.stopped.await(2, TimeUnit.SECONDS));
            assertDraining(rig);
            assertTrue(journal.contains("event=stopped", "reason=write_error"));
            assertEquals(MusicCommand.Result.CLOSED, result.get(2, TimeUnit.SECONDS));
            assertEquals(0, rig.socket.closes.get());
            assertEquals(1, rig.socket.writes.get());
            assertEquals(0, rig.socket.bytes.get());
            rig.commands.position(22_345, ignored -> {});
            assertEquals(1, rig.socket.writes.get());
            assertFalse(journal.lines.toString().contains("private-fixture"));
            assertFalse(Thread.currentThread().isInterrupted());
        }
    }

    @Test public void aDeadlineAfterWritingDoesNotCloseOrInterruptAWorkerStillLogging()
            throws Exception {
        Journal journal = new Journal();
        journal.blockOnSent.set(true);
        try (Rig rig = new Rig(journal, new ManualEventDeadlines(), false)) {
            try {
                assertTrue(journal.connected.await(2, TimeUnit.SECONDS));
                rig.commands.position(12_345, ignored -> {});
                assertTrue("worker must reach the log after its completed write",
                        journal.sentEntered.await(2, TimeUnit.SECONDS));
                assertTrue(rig.socket.bytes.get() > 0);
                rig.deadlines.expire(1);
                assertTrue(journal.stopped.await(2, TimeUnit.SECONDS));
                assertTrue(journal.contains("event=stopped reason=deadline", "event_socket=kept"));
                assertEquals("shutdown must not interrupt a worker outside socket I/O",
                        1, journal.sentReturned.getCount());
                assertFalse(journal.sentInterrupted.get());
                assertFalse(rig.socket.isClosed());
                assertEquals(0, rig.socket.closes.get());
                journal.releaseSent.countDown();
                assertTrue(journal.sentReturned.await(2, TimeUnit.SECONDS));
                assertFalse(journal.sentInterrupted.get());
                assertDraining(rig);
                int writes = rig.socket.writes.get();
                rig.commands.position(22_345, ignored -> {});
                assertTrue(journal.contains("event=skipped", "reason=stopped"));
                assertEquals(writes, rig.socket.writes.get());
            } finally {
                journal.releaseSent.countDown();
            }
        }
    }

    @Test public void malformedInputBeforeAnArrowStopsTheCommandsButPreservesThePassiveConnection()
            throws Exception {
        Journal journal = new Journal();
        try (Rig rig = new Rig(journal, 500, false)) {
            assertTrue(journal.connected.await(2, TimeUnit.SECONDS));
            rig.socket.input.feed("private-fixture\r\n\r\n");
            assertTrue(journal.stopped.await(2, TimeUnit.SECONDS));
            assertTrue(journal.contains("event=stopped", "reason=read_status_line"));
            assertFalse(rig.socket.isClosed());
            assertEquals(0, rig.socket.closes.get());
            int before = rig.socket.input.readBytes.get();
            rig.socket.input.feed("RTSP/1.0 200 OK\r\n\r\n");
            rig.socket.input.awaitReads(before + 19);
            assertFalse(rig.reader.isDone());
            rig.commands.position(10_000, ignored -> {});
            assertTrue(journal.contains("event=skipped", "reason=stopped"));
            assertEquals(0, rig.socket.writes.get());
            assertEquals(0, rig.socket.closes.get());
            assertFalse(journal.lines.toString().contains("private-fixture"));
        }
    }

    @Test public void aNonPlistPositionResponseClosesTheTargetButKeepsDraining() throws Exception {
        Journal journal = new Journal();
        try (Rig rig = new Rig(journal, 5_000, false)) {
            assertTrue(journal.connected.await(2, TimeUnit.SECONDS));
            java.util.concurrent.CompletableFuture<MusicCommand.Result> result =
                    new java.util.concurrent.CompletableFuture<>();
            assertTrue(rig.commands.position(12_345, result::complete));
            assertTrue(journal.sent.await(2, TimeUnit.SECONDS));
            rig.socket.input.feed("RTSP/1.0 200 OK\r\nContent-Length: 0\r\n\r\n");
            assertTrue(rig.socket.positionWriteEntered.await(2, TimeUnit.SECONDS));
            String body = "private-fixture";
            rig.socket.input.feed("RTSP/1.0 200 OK\r\nContent-Length: " + body.length()
                    + "\r\n\r\n" + body);
            assertEquals(MusicCommand.Result.CLOSED, result.get(2, TimeUnit.SECONDS));
            assertTrue(journal.contains("event=stopped reason=read_plist", "event_socket=kept"));
            assertDraining(rig);
            assertFalse(journal.lines.toString().contains(body));
        }
    }

    private static void assertDraining(Rig rig) throws Exception {
        String response = "RTSP/1.0 200 OK\r\nContent-Length: 0\r\n\r\n";
        int before = rig.socket.input.readBytes.get();
        rig.socket.input.feed(response);
        rig.socket.input.awaitReads(before + response.length());
        assertFalse("commands stop must preserve the reader", rig.reader.isDone());
        assertFalse("completed writes do not justify closing the channel", rig.socket.isClosed());
        assertEquals(0, rig.socket.closes.get());
    }

    private static final class Rig implements AutoCloseable {
        final FakeSocket socket;
        final EventCommands commands;
        final FutureTask<Void> reader;
        final ManualEventDeadlines deadlines;

        Rig(Journal journal, int deadlineMs, boolean blockedWrite) {
            this(journal, deadlineMs, null, blockedWrite);
        }

        Rig(Journal journal, ManualEventDeadlines deadlines, boolean blockedWrite) {
            this(journal, EventCommands.DEADLINE_MS, deadlines, blockedWrite);
        }

        Rig(Journal journal, int deadlineMs, ManualEventDeadlines deadlines, boolean blockedWrite) {
            this.deadlines = deadlines;
            socket = new FakeSocket(blockedWrite);
            ReceiverInfo info = new ReceiverInfo(ReceiverConfig.builder("fixture",
                    ReceiverIdentity.generate()).build());
            commands = new EventCommands(info, journal, deadlineMs, deadlines);
            reader = new FutureTask<>(() -> { commands.serve(socket); return null; });
            Thread thread = new Thread(reader, "event-commands-safety-reader");
            thread.setDaemon(true);
            thread.start();
        }

        @Override public void close() throws Exception {
            commands.close();
            socket.close();
            reader.get(2, TimeUnit.SECONDS);
        }
    }

    private static final class Journal implements ReceiverLog {
        final List<String> lines = new CopyOnWriteArrayList<>();
        final CountDownLatch connected = new CountDownLatch(1);
        final CountDownLatch stopped = new CountDownLatch(1);
        final CountDownLatch sent = new CountDownLatch(1);
        final AtomicBoolean blockOnSent = new AtomicBoolean();
        final AtomicBoolean sentInterrupted = new AtomicBoolean();
        final CountDownLatch sentEntered = new CountDownLatch(1);
        final CountDownLatch releaseSent = new CountDownLatch(1);
        final CountDownLatch sentReturned = new CountDownLatch(1);

        @Override public void info(String line) {
            if (line.contains(" event=sent ") && blockOnSent.get()) {
                sentEntered.countDown();
                try { releaseSent.await(); }
                catch (InterruptedException stopped) {
                    sentInterrupted.set(true);
                    Thread.currentThread().interrupt();
                } finally { sentReturned.countDown(); }
            }
            lines.add(line);
            if (line.contains(" event=sent ")) sent.countDown();
            if (line.contains(" event=connected ")) connected.countDown();
            if (line.contains(" event=stopped ")) stopped.countDown();
        }

        @Override public void warn(String line, Throwable failure) {
            throw new AssertionError("A commands must not dump an exception", failure);
        }

        boolean contains(String first, String second) {
            return lines.stream().anyMatch(line -> line.contains(first) && line.contains(second));
        }
    }

    private static final class FakeSocket extends Socket {
        final Feed input = new Feed();
        final CountDownLatch writeEntered = new CountDownLatch(1);
        final CountDownLatch closed = new CountDownLatch(1);
        final CountDownLatch releaseWrite = new CountDownLatch(1);
        final AtomicInteger closes = new AtomicInteger();
        final AtomicInteger writes = new AtomicInteger();
        final AtomicInteger bytes = new AtomicInteger();
        final AtomicInteger outputRequests = new AtomicInteger();
        final AtomicBoolean failWrite = new AtomicBoolean();
        volatile int blockedWriteNumber;
        final CountDownLatch positionWriteEntered = new CountDownLatch(1);

        FakeSocket(boolean blockedWrite) { this.blockedWriteNumber = blockedWrite ? 1 : 0; }

        @Override public InputStream getInputStream() { return input; }

        @Override public OutputStream getOutputStream() {
            outputRequests.incrementAndGet();
            return new OutputStream() {
                @Override public void write(int value) throws IOException {
                    write(new byte[] {(byte) value}, 0, 1);
                }

                @Override public void write(byte[] buffer, int offset, int count) throws IOException {
                    int number = writes.incrementAndGet();
                    writeEntered.countDown();
                    if (number == 2) positionWriteEntered.countDown();
                    if (failWrite.get()) throw new AssertionError("private-fixture");
                    if (number == blockedWriteNumber) {
                        // Socket writes need not react to interruption; the fixture can release them.
                        boolean interrupted = false;
                        while (releaseWrite.getCount() != 0) {
                            try { releaseWrite.await(); }
                            catch (InterruptedException stopped) { interrupted = true; }
                        }
                        if (interrupted) Thread.currentThread().interrupt();
                    }
                    if (isClosed()) throw new SocketException("private-fixture");
                    bytes.addAndGet(count);
                }
            };
        }

        @Override public void close() {
            if (closed.getCount() == 0) return;
            closes.incrementAndGet();
            closed.countDown();
            releaseWrite.countDown();
            input.close();
        }

        @Override public boolean isClosed() { return closed.getCount() == 0; }
    }

    private static final class Feed extends InputStream {
        final ArrayDeque<Integer> queued = new ArrayDeque<>();
        final AtomicInteger readBytes = new AtomicInteger();
        boolean closed;

        synchronized void feed(String text) {
            for (byte value : text.getBytes(StandardCharsets.US_ASCII)) queued.add(value & 255);
            notifyAll();
        }

        @Override public synchronized int read() throws IOException {
            while (queued.isEmpty() && !closed) {
                try { wait(); }
                catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted fixture read");
                }
            }
            if (queued.isEmpty()) return -1;
            readBytes.incrementAndGet();
            notifyAll();
            return queued.removeFirst();
        }

        @Override public synchronized int read(byte[] buffer, int offset, int length) throws IOException {
            if (length == 0) return 0;
            int first = read();
            if (first < 0) return -1;
            buffer[offset] = (byte) first;
            int count = 1;
            while (count < length && !queued.isEmpty()) {
                buffer[offset + count++] = (byte) (int) queued.removeFirst();
                readBytes.incrementAndGet();
            }
            notifyAll();
            return count;
        }

        synchronized void awaitReads(int expected) throws InterruptedException {
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (readBytes.get() < expected) {
                long left = until - System.nanoTime();
                if (left <= 0) break;
                TimeUnit.NANOSECONDS.timedWait(this, left);
            }
            assertTrue("passive drain stopped reading", readBytes.get() >= expected);
        }

        @Override public synchronized void close() { closed = true; notifyAll(); }
    }
}
