package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import tv.mooncast.receiver.net.ServingThreads;

/** The two legal owners of an unanswered callback, with neither fault hidden. */
final class ReverseChannelEndTrial {
    enum Order { EITHER, READER, WRITER }

    static void run(Order order) throws Exception {
        List<String> log = new CopyOnWriteArrayList<>();
        List<Throwable> reported = new CopyOnWriteArrayList<>();
        AtomicReference<Throwable> escaped = new AtomicReference<>();
        AtomicReference<String> secondThread = new AtomicReference<>();
        AtomicInteger secondCalls = new AtomicInteger();
        IllegalStateException first = new IllegalStateException("the first fault");
        IllegalArgumentException second = new IllegalArgumentException("the fault of who waited");
        CountDownLatch firstEntered = new CountDownLatch(1);
        CountDownLatch throwFirst = new CountDownLatch(order == Order.EITHER ? 0 : 1);
        CountDownLatch secondFlushEntered = new CountDownLatch(1);
        CountDownLatch finishSecondFlush = new CountDownLatch(1);
        CountDownLatch secondReported = new CountDownLatch(1);
        ReceiverLog journal = new ReceiverLog() {
            @Override public void info(String message) { }
            @Override public void warn(String message, Throwable cause) {
                log.add(message + ": " + cause);
                reported.add(cause);
                if (cause == second) secondReported.countDown();
            }
        };
        ReverseChannel channel = new ReverseChannel("session-7", "event", journal, () -> { });
        try (PipedOutputStream senderOut = new PipedOutputStream();
                PipedInputStream channelIn = new PipedInputStream(senderOut);
                PipedInputStream senderIn = new PipedInputStream();
                PipedOutputStream pipeOut = new PipedOutputStream(senderIn)) {
            OutputStream channelOut = new OutputStream() {
                private int flushed;
                @Override public void write(int value) throws IOException { pipeOut.write(value); }
                @Override public void write(byte[] bytes, int offset, int count) throws IOException {
                    pipeOut.write(bytes, offset, count);
                }
                @Override public void flush() throws IOException {
                    pipeOut.flush();
                    if (++flushed == 2 && order == Order.READER) {
                        secondFlushEntered.countDown();
                        // A flush need not respond to interruption. Keep the writer here
                        // until the reader has claimed the unanswered callback.
                        awaitUninterruptibly(finishSecondFlush);
                    }
                }
            };
            // The connection uses ServingThreads too: the original fault must both leave
            // serve() intact and reach its journal, whoever reports the second fault.
            Thread serving = new ServingThreads(journal::warn, channel::close)
                    .daemon("test-serve", () -> {
                        try {
                            channel.serve(channelIn, channelOut);
                        } catch (Throwable fault) {
                            escaped.set(fault);
                            throw fault;
                        }
                    });
            Thread writer = null;
            try {
                serving.start();
                channel.get("/first", "text/plain", (status, body) -> {
                    assertEquals(200, status);
                    firstEntered.countDown();
                    await(throwFirst, "release of the first callback");
                    throw first;
                });
                channel.get("/second", "text/plain", (status, body) -> {
                    secondCalls.incrementAndGet();
                    secondThread.set(Thread.currentThread().getName());
                    assertEquals(-1, status);
                    throw second;
                });
                readRequest(senderIn, "/first");
                writer = (Thread) field(channel, "writer");
                senderOut.write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n"
                        .getBytes(StandardCharsets.ISO_8859_1));
                senderOut.flush();
                if (order != Order.EITHER) {
                    await(firstEntered, "the first reply");
                    // The next request can leave as soon as the first reply begins,
                    // even while its callback has not returned.
                    readRequest(senderIn, "/second");
                    if (order == Order.WRITER) {
                        synchronized (field(channel, "pace")) {
                            throwFirst.countDown();
                            // close() interrupts the writer before taking this monitor.
                            // The reader cannot claim the callback until we release it.
                            await(secondReported, "the writer reports the second fault");
                            join(writer);
                        }
                    } else {
                        await(secondFlushEntered, "the writer is held in flush");
                        throwFirst.countDown();
                        join(serving);
                        finishSecondFlush.countDown();
                    }
                }
                join(serving);
                join(writer);
                assertSame("the fault that ended the channel escapes intact", first, escaped.get());
                assertEquals("the unanswered callback is called once", 1, secondCalls.get());
                String owner = secondThread.get();
                assertTrue(owner, "test-serve".equals(owner) || "airplay-reverse".equals(owner));
                if (order != Order.EITHER) {
                    assertEquals(order == Order.WRITER ? "airplay-reverse" : "test-serve", owner);
                }
                String secondLine = "airplay-reverse".equals(owner)
                        ? "Thread airplay-reverse failed: what it served is closed"
                        : "Event channel end: a step failed on thread test-serve, the others are taken";
                assertTrue(log.toString(), log.contains(secondLine + ": " + second));
                assertTrue(log.toString(), log.contains(
                        "Thread test-serve failed: what it served is closed: " + first));
                assertEquals("both faults are reported once", 2, reported.size());
                assertTrue(reported.contains(first));
                assertTrue(reported.contains(second));
            } finally {
                throwFirst.countDown();
                finishSecondFlush.countDown();
                channel.close();
                senderOut.close();
                join(serving);
                if (writer != null) join(writer);
            }
        }
    }

    private static void readRequest(PipedInputStream in, String path) throws IOException {
        String expected = "GET " + path + " HTTP/1.1\r\nAccept: text/plain\r\n"
                + "Content-Length: 0\r\nX-Apple-Session-ID: session-7\r\n\r\n";
        assertEquals(expected, new String(in.readNBytes(expected.length()),
                StandardCharsets.ISO_8859_1));
    }

    private static Object field(ReverseChannel channel, String name) throws Exception {
        Field field = ReverseChannel.class.getDeclaredField(name);
        field.setAccessible(true);
        synchronized (channel) { return field.get(channel); }
    }

    private static void await(CountDownLatch latch, String step) {
        try {
            assertTrue(step, latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(step, interrupted);
        }
    }

    private static void awaitUninterruptibly(CountDownLatch latch) {
        boolean interrupted = false;
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        try {
            while (true) {
                try {
                    assertTrue("release of second flush", latch.await(
                            Math.max(0, until - System.nanoTime()), TimeUnit.NANOSECONDS));
                    return;
                } catch (InterruptedException stopped) {
                    interrupted = true;
                }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    private static void join(Thread thread) throws InterruptedException {
        thread.join(5_000);
        assertFalse(thread.getName() + " must finish", thread.isAlive());
    }
}
