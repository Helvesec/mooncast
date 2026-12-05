package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

/** The connection a sender turned around: the receiver asks on it, the sender answers. */
public final class ReverseChannelTest {
    private static final byte[] OK = "HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n"
            .getBytes(StandardCharsets.ISO_8859_1);

    @Rule public final Timeout limit = Timeout.seconds(20);

    private final List<String> log = new ArrayList<>();
    private final AtomicInteger hangUps = new AtomicInteger();
    /** What the sender writes, read by the channel. */
    private final PipedOutputStream senderOut = new PipedOutputStream();
    /** What the channel writes, read by the sender; the pipe holds 1024 bytes and no more. */
    private final PipedInputStream senderIn = new PipedInputStream();
    private ReverseChannel channel;
    private Thread serving;

    @After public void stop() throws Exception {
        if (channel != null) channel.close();
        senderOut.close();
        if (serving != null) serving.join(5_000);
    }

    private void serve(String session) throws IOException {
        channel = new ReverseChannel(session, "event", new ReceiverLog() {
            @Override public void info(String message) { remember(message); }
            @Override public void warn(String message, Throwable cause) { remember(message); }
        }, hangUps::incrementAndGet);
        PipedInputStream channelIn = new PipedInputStream(senderOut);
        PipedOutputStream channelOut = new PipedOutputStream(senderIn);
        serving = new Thread(() -> channel.serve(channelIn, channelOut), "test-serve");
        serving.start();
    }

    private synchronized void remember(String message) { log.add(message); }

    private synchronized String log() { return String.join("\n", log); }

    @Test public void eventsAreSentInOrderEachAsOneRequest() throws Exception {
        serve("session-7");
        channel.postEvent("<first/>".getBytes(StandardCharsets.UTF_8));
        channel.postEvent("<second-event/>".getBytes(StandardCharsets.UTF_8));
        String first = "POST /event HTTP/1.1\r\nContent-Type: text/x-apple-plist+xml\r\n"
                + "Content-Length: 8\r\nX-Apple-Session-ID: session-7\r\n\r\n<first/>";
        String second = "POST /event HTTP/1.1\r\nContent-Type: text/x-apple-plist+xml\r\n"
                + "Content-Length: 15\r\nX-Apple-Session-ID: session-7\r\n\r\n<second-event/>";
        assertEquals(first, new String(senderIn.readNBytes(first.length()),
                StandardCharsets.ISO_8859_1));
        // A reply with a body, then a refusal: both are read whole and the channel goes on.
        // Each request leaves once the one before it is answered: see ReverseChannelPaceTest.
        senderOut.write("HTTP/1.1 200 OK\r\nContent-Length: 4\r\n\r\nbody".getBytes(
                StandardCharsets.ISO_8859_1));
        senderOut.flush();
        assertEquals(second, new String(senderIn.readNBytes(second.length()),
                StandardCharsets.ISO_8859_1));
        senderOut.write("HTTP/1.1 503 Busy\r\nContent-Length: 0\r\n\r\n".getBytes(
                StandardCharsets.ISO_8859_1));
        senderOut.flush();
        channel.postEvent("<third/>".getBytes(StandardCharsets.UTF_8));
        String third = new String(senderIn.readNBytes(60), StandardCharsets.ISO_8859_1);
        assertTrue(third, third.startsWith("POST /event HTTP/1.1\r\n"));
        awaitLog("The sender answered an event with 503");
        assertTrue(serving.isAlive());
        assertEquals(0, hangUps.get());
    }

    @Test public void aRequestGetsItsOwnReplyAmongTheEvents() throws Exception {
        serve("show");
        List<String> replies = new ArrayList<>();
        channel.postEvent("<e/>".getBytes(StandardCharsets.UTF_8));
        channel.get("/slideshows/1/assets/2", "application/x-apple-binary-plist",
                (status, body) -> {
                    synchronized (replies) {
                        replies.add(status + " " + new String(body, StandardCharsets.US_ASCII));
                        replies.notifyAll();
                    }
                });
        String event = "POST /event HTTP/1.1\r\nContent-Type: text/x-apple-plist+xml\r\n"
                + "Content-Length: 4\r\nX-Apple-Session-ID: show\r\n\r\n<e/>";
        String asked = "GET /slideshows/1/assets/2 HTTP/1.1\r\n"
                + "Accept: application/x-apple-binary-plist\r\nContent-Length: 0\r\n"
                + "X-Apple-Session-ID: show\r\n\r\n";
        assertEquals(event, new String(senderIn.readNBytes(event.length()),
                StandardCharsets.ISO_8859_1));
        // The first reply is the event's and reaches nobody; the second is the request's,
        // which leaves once the first has come.
        senderOut.write("HTTP/1.1 200 OK\r\nContent-Length: 6\r\n\r\nignore".getBytes(
                StandardCharsets.ISO_8859_1));
        senderOut.flush();
        assertEquals(asked, new String(senderIn.readNBytes(asked.length()),
                StandardCharsets.ISO_8859_1));
        senderOut.write("HTTP/1.1 200 OK\r\nContent-Length: 5\r\n\r\nphoto".getBytes(
                StandardCharsets.ISO_8859_1));
        senderOut.flush();
        synchronized (replies) {
            long deadline = System.nanoTime() + 5_000_000_000L;
            while (replies.isEmpty() && System.nanoTime() < deadline) replies.wait(50);
            assertEquals(List.of("200 photo"), replies);
        }

        // A request the sender never answers learns that the channel closed, once.
        channel.get("/slideshows/1/assets/3", "application/x-apple-binary-plist",
                (status, body) -> {
                    synchronized (replies) {
                        replies.add("late " + status);
                        replies.notifyAll();
                    }
                });
        assertEquals(asked.replace("assets/2", "assets/3"), new String(
                senderIn.readNBytes(asked.length()), StandardCharsets.ISO_8859_1));
        channel.close();
        // The writer of the channel may be the one that tells it, after close returns.
        synchronized (replies) {
            long deadline = System.nanoTime() + 5_000_000_000L;
            while (replies.size() < 2 && System.nanoTime() < deadline) replies.wait(50);
        }
        channel.get("/slideshows/1/assets/4", "application/x-apple-binary-plist",
                (status, body) -> {
                    synchronized (replies) {
                        replies.add("after " + status);
                    }
                });
        synchronized (replies) {
            assertEquals(List.of("200 photo", "late -1", "after -1"), replies);
        }
    }

    @Test public void aSessionWithoutANameSendsNoSessionHeader() throws Exception {
        serve("");
        channel.postEvent("<e/>".getBytes(StandardCharsets.UTF_8));
        String expected = "POST /event HTTP/1.1\r\nContent-Type: text/x-apple-plist+xml\r\n"
                + "Content-Length: 4\r\n\r\n<e/>";
        assertEquals(expected, new String(senderIn.readNBytes(expected.length()),
                StandardCharsets.ISO_8859_1));
    }

    @Test public void aSenderThatStopsReadingHoldsNeitherTheReporterNorMemory() throws Exception {
        serve("stuck");
        byte[] event = new byte[2_000];
        long started = System.nanoTime();
        // The first fills the pipe and blocks the writer; 64 wait; the rest is let go.
        for (int i = 0; i < 200; i++) channel.postEvent(event);
        long elapsedMs = (System.nanoTime() - started) / 1_000_000L;
        assertTrue("posting took " + elapsedMs + " ms", elapsedMs < 2_000);
        int dropped = log().split("the event channel is full", -1).length - 1;
        assertTrue("dropped " + dropped, dropped >= 200 - 64 - 2 && dropped <= 200 - 64);
        assertTrue(serving.isAlive());
    }

    @Test public void theSenderClosingEndsTheChannelAndItsWriter() throws Exception {
        serve("leaving");
        channel.postEvent("<e/>".getBytes(StandardCharsets.UTF_8));
        senderOut.write(OK);
        senderOut.close();
        serving.join(5_000);
        assertFalse(serving.isAlive());
        assertNoThread("airplay-reverse");
        channel.postEvent("<late/>".getBytes(StandardCharsets.UTF_8));
        awaitLog("Event not sent: the event channel is closed");
    }

    @Test public void anAnswerThatIsNoReplyEndsTheChannel() throws Exception {
        serve("garbled");
        senderOut.write("GET /what HTTP/1.1\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
        senderOut.flush();
        serving.join(5_000);
        assertFalse(serving.isAlive());
        awaitLog("Event channel ended: Malformed status line on the event channel");
        assertNoThread("airplay-reverse");
    }

    @Test public void aWriteThatFailsHangsUp() throws Exception {
        serve("broken");
        senderIn.close();
        channel.postEvent("<e/>".getBytes(StandardCharsets.UTF_8));
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (hangUps.get() == 0 && System.nanoTime() < deadline) Thread.sleep(5);
        assertEquals(1, hangUps.get());
        awaitLog("Event channel broke");
    }

    @Test public void aSilentChannelLastsAsLongAsItIsWantedAndLosesNothing() throws Exception {
        AtomicInteger asked = new AtomicInteger();
        AtomicBoolean wanted = new AtomicBoolean(true);
        CountDownLatch silences = new CountDownLatch(3);
        channel = new ReverseChannel("quiet", "event", new ReceiverLog() {
            @Override public void info(String message) { remember(message); }
            @Override public void warn(String message, Throwable cause) { remember(message); }
        }, hangUps::incrementAndGet);
        String firstPart = "HTTP/1.1 200 OK\r\nContent-Le";
        try (QuietInput impatient = new QuietInput(firstPart.length());
                PipedOutputStream channelOut = new PipedOutputStream(senderIn)) {
            // Timeouts are network events, not deadlines for the test thread to beat.
            for (int i = 0; i < 3; i++) impatient.silence();
            serving = new Thread(() -> channel.serve(impatient, channelOut, () -> {
                asked.incrementAndGet();
                silences.countDown();
                return wanted.get();
            }), "test-serve");
            serving.start();

            assertTrue("three silences", silences.await(5, TimeUnit.SECONDS));
            assertEquals(3, asked.get());
            assertTrue("silence alone ends nothing", serving.isAlive());

            // A reply after the silences, in two parts, must be read whole. Wait until
            // the reader requests the rest, however long the test thread takes to send it.
            List<String> replies = new ArrayList<>();
            CountDownLatch replied = new CountDownLatch(1);
            channel.get("/slideshows/1/assets/1", "image/jpeg", (status, body) -> {
                replies.add(status + " " + new String(body, StandardCharsets.US_ASCII));
                replied.countDown();
            });
            String request = "GET /slideshows/1/assets/1 HTTP/1.1\r\nAccept: image/jpeg\r\n"
                    + "Content-Length: 0\r\nX-Apple-Session-ID: quiet\r\n\r\n";
            assertEquals(request, new String(senderIn.readNBytes(request.length()),
                    StandardCharsets.ISO_8859_1));
            impatient.send(firstPart);
            assertTrue("the first fragment was read",
                    impatient.awaitingRest.await(5, TimeUnit.SECONDS));
            assertEquals("a partial reply reaches nobody", 1L, replied.getCount());
            assertEquals("no silence was injected inside the reply", 3, asked.get());
            impatient.send("ngth: 5\r\n\r\nphoto");
            assertTrue("the whole reply was handed over", replied.await(5, TimeUnit.SECONDS));
            assertEquals(List.of("200 photo"), replies);

            wanted.set(false);
            impatient.silence();
            serving.join(5_000);
            assertFalse("a channel nobody wants ends at the next silence", serving.isAlive());
            assertEquals(4, asked.get());
            awaitLog("Channel of a sender that shows and asks nothing hung up");
            assertNoThread("airplay-reverse");
        }
    }

    /** Bytes and socket timeouts chosen by the sender, independent of thread scheduling. */
    private static final class QuietInput extends InputStream {
        private static final int SILENCE = -2;
        private final LinkedBlockingQueue<Integer> events = new LinkedBlockingQueue<>();
        private final int firstPartBytes;
        private int readBytes;
        final CountDownLatch awaitingRest = new CountDownLatch(1);

        QuietInput(int firstPartBytes) { this.firstPartBytes = firstPartBytes; }

        void silence() { events.add(SILENCE); }

        void send(String bytes) {
            for (byte value : bytes.getBytes(StandardCharsets.ISO_8859_1)) {
                events.add(value & 0xff);
            }
        }

        @Override public int read() throws IOException {
            if (readBytes == firstPartBytes) awaitingRest.countDown();
            try {
                int event = events.take();
                if (event == SILENCE) throw new SocketTimeoutException("quiet");
                if (event >= 0) readBytes++;
                return event;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException(interrupted);
            }
        }

        @Override public void close() { events.add(-1); }
    }

    @Test public void hangingUpEndsTheChannelAndCutsItsConnection() throws Exception {
        serve("replaced");
        channel.hangUp();
        assertEquals(1, hangUps.get());
        channel.postEvent("<late/>".getBytes(StandardCharsets.UTF_8));
        awaitLog("Event not sent: the event channel is closed");
        assertNoThread("airplay-reverse");
    }

    private void awaitLog(String text) throws InterruptedException {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!log().contains(text)) {
            assertTrue(text + " missing from\n" + log(), System.nanoTime() < deadline);
            Thread.sleep(5);
        }
    }

    private static void assertNoThread(String name) throws InterruptedException {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (true) {
            boolean alive = false;
            for (Thread thread : Thread.getAllStackTraces().keySet()) {
                if (thread.isAlive() && thread.getName().equals(name)) alive = true;
            }
            if (!alive) return;
            assertTrue("thread " + name + " still alive", System.nanoTime() < deadline);
            Thread.sleep(5);
        }
    }

    /**
     * A reply costs its sender a line to announce, whether anything was asked or not, and
     * its array was made at once: 32 MiB for each channel a device had opened. Its room is
     * now taken first, where the bodies of every connection take theirs.
     */
    @Test public void aReplyTakesItsRoomBeforeItIsReadAndGivesItBack() throws Exception {
        int large = tv.mooncast.receiver.net.BodyBudget.UNCOUNTED_BYTES + 1;
        tv.mooncast.receiver.net.BodyBudget bodies = new tv.mooncast.receiver.net.BodyBudget(large);
        channel = new ReverseChannel("s", "event", ReceiverLog.NONE, hangUps::incrementAndGet,
                bodies);
        PipedInputStream channelIn = new PipedInputStream(senderOut, 2 * large);
        PipedOutputStream channelOut = new PipedOutputStream(senderIn);
        serving = new Thread(() -> channel.serve(channelIn, channelOut), "test-serve");
        serving.start();

        AtomicInteger held = new AtomicInteger(-1);
        AtomicInteger answered = new AtomicInteger();
        channel.get("/slideshows/1/assets/1", "x", (status, body) -> {
            held.set((int) bodies.takenBytes());
            answered.set(body.length);
        });
        // A sender answers what it was asked: the request is read first. A reply written
        // before the request left may be read before its handler waits for it, and is then
        // the answer to nothing asked.
        String asked = "GET /slideshows/1/assets/1 HTTP/1.1\r\nAccept: x\r\n"
                + "Content-Length: 0\r\nX-Apple-Session-ID: s\r\n\r\n";
        assertEquals(asked, new String(senderIn.readNBytes(asked.length()),
                StandardCharsets.ISO_8859_1));
        senderOut.write(("HTTP/1.1 200 OK\r\nContent-Length: " + large + "\r\n\r\n").getBytes(
                StandardCharsets.ISO_8859_1));
        senderOut.write(new byte[large]);
        senderOut.flush();
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (answered.get() == 0 && System.nanoTime() < deadline) Thread.sleep(5);
        assertEquals(large, answered.get());
        assertEquals("held while the reply is handed over", large, held.get());
        while (bodies.takenBytes() != 0 && System.nanoTime() < deadline) Thread.sleep(5);
        assertEquals("and given back after", 0, bodies.takenBytes());

        // Someone else holds the room: a reply that comes then ends the channel, and no
        // array is made for it.
        assertTrue(bodies.take(large, large, null) != null);
        senderOut.write(("HTTP/1.1 200 OK\r\nContent-Length: " + large + "\r\n\r\n").getBytes(
                StandardCharsets.ISO_8859_1));
        senderOut.write(new byte[large]);
        senderOut.flush();
        serving.join(5_000);
        assertFalse("the channel ended", serving.isAlive());
        assertEquals(large, bodies.takenBytes());
    }

    /**
     * The thread that writes the requests of a channel is not the one of its connection:
     * a fault there ended it alone, and on Android the receiver with it.
     */
    @Test public void aFaultOnTheThreadThatWritesHangsUpAndIsTold() throws Exception {
        channel = new ReverseChannel("session-7", "event", new ReceiverLog() {
            @Override public void info(String message) {
                remember(message);
                if (message.startsWith("Event channel broke")) {
                    throw new IllegalStateException("a fault of the trial");
                }
            }
            @Override public void warn(String message, Throwable cause) {
                remember(message + ": " + cause);
            }
        }, hangUps::incrementAndGet);
        PipedInputStream channelIn = new PipedInputStream(senderOut);
        OutputStream broken = new OutputStream() {
            @Override public void write(int value) throws IOException {
                throw new IOException("Broken pipe");
            }
        };
        serving = new Thread(() -> channel.serve(channelIn, broken), "test-serve");
        serving.start();

        channel.postEvent("<first/>".getBytes(StandardCharsets.UTF_8));

        awaitLog("Thread airplay-reverse failed: what it served is closed: "
                + "java.lang.IllegalStateException: a fault of the trial");
        assertEquals("the connection is cut, once", 1, hangUps.get());
        assertFalse("nothing more is taken for the sender",
                channel.post("<second/>".getBytes(StandardCharsets.UTF_8), (status, body) -> { }));
    }
    /**
     * A request is taken by the thread that writes as the channel closes, so that the
     * close does not see who waits for its reply; the write then fails with a fault
     * nobody expected, and whoever waited fails in its turn when it is told that no reply
     * will come. It was told in a finally: its fault took the place of the first, and the
     * line that names the thread gave a fault that was not the cause.
     */
    @Test public void aFaultOfWhoWaitedForAReplyDoesNotHideTheOneThatEndedTheWriter()
            throws Exception {
        channel = new ReverseChannel("session-7", "event", new ReceiverLog() {
            @Override public void info(String message) { remember(message); }
            @Override public void warn(String message, Throwable cause) {
                remember(message + ": " + cause);
            }
        }, hangUps::incrementAndGet);
        PipedInputStream channelIn = new PipedInputStream(senderOut);
        OutputStream faulty = new OutputStream() {
            @Override public void write(int value) {
                throw new IllegalStateException("the first fault");
            }
        };
        serving = new Thread(() -> channel.serve(channelIn, faulty), "test-serve");
        serving.start();
        Thread writer = awaitWriter();

        // The thread that writes takes the request and stops before it says who waits
        // for the reply: the channel closes meanwhile, and finds nobody to tell.
        synchronized (field("awaiting")) {
            assertTrue(channel.post("<first/>".getBytes(StandardCharsets.UTF_8),
                    (status, body) -> {
                        throw new IllegalArgumentException("the fault of who waited");
                    }));
            long deadline = System.nanoTime() + 10_000_000_000L;
            while (writer.getState() != Thread.State.BLOCKED) {
                assertTrue("the writer is " + writer.getState(), System.nanoTime() < deadline);
                Thread.sleep(2);
            }
            channel.close();
        }

        awaitLog("Thread airplay-reverse failed: what it served is closed: "
                + "java.lang.IllegalStateException: the first fault");
        awaitLog("Event channel end: a step failed on thread airplay-reverse, the others are "
                + "taken: java.lang.IllegalArgumentException: the fault of who waited");
    }

    /**
     * Two requests wait for their replies. Whoever asked the first fails when its reply
     * comes, which ends the channel; whoever asked the second fails when it is told that
     * no reply will come. The channel closed in a finally: the second fault took the
     * place of the first on the thread of the connection.
     */
    @Test public void aFaultOfWhoIsToldOfTheEndDoesNotHideTheOneThatEndedTheChannel()
            throws Exception {
        ReverseChannelEndTrial.run(ReverseChannelEndTrial.Order.EITHER);
    }

    @Test public void theWriterCanReportTheFaultOfWhoIsToldOfTheEnd() throws Exception {
        ReverseChannelEndTrial.run(ReverseChannelEndTrial.Order.WRITER);
    }

    @Test public void theReaderCanReportTheFaultOfWhoIsToldOfTheEnd() throws Exception {
        ReverseChannelEndTrial.run(ReverseChannelEndTrial.Order.READER);
    }

    /**
     * A request queued as the channel closes: accepted, it is told once that no reply will
     * come; refused, it is told nothing. Accepted after the close emptied the queue, it
     * stayed there with nobody to tell it.
     */
    @Test public void aRequestQueuedAsTheChannelClosesIsToldOnceOrRefused() throws Exception {
        java.util.Random random = new java.util.Random(20261117);
        for (int round = 0; round < 3_000; round++) {
            ReverseChannel closing = new ReverseChannel("s", "event", new ReceiverLog() {
                @Override public void info(String message) { }
                @Override public void warn(String message, Throwable cause) { }
            }, () -> { });
            int asked = 24;
            AtomicInteger[] told = new AtomicInteger[asked];
            boolean[] accepted = new boolean[asked];
            for (int i = 0; i < asked; i++) told[i] = new AtomicInteger();
            boolean byGet = round % 2 == 1;
            java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
            Thread asking = new Thread(() -> {
                try {
                    go.await();
                } catch (InterruptedException stopped) {
                    return;
                }
                for (int i = 0; i < asked; i++) {
                    AtomicInteger mine = told[i];
                    ReverseChannel.ReplyHandler handler = (status, body) -> {
                        mine.incrementAndGet();
                    };
                    if (byGet) {
                        // A get refused is told at once: accepted or not, once.
                        closing.get("/r/" + i, "text/plain", handler);
                        accepted[i] = true;
                    } else {
                        accepted[i] = closing.post(new byte[] {'e'}, handler);
                    }
                }
            }, "test-asking");
            asking.start();
            long delayNs = random.nextInt(40_000);
            go.countDown();
            long until = System.nanoTime() + delayNs;
            while (System.nanoTime() < until) Thread.onSpinWait();
            closing.close();
            asking.join(5_000);
            for (int i = 0; i < asked; i++) {
                assertEquals("round " + round + ", request " + i + " ("
                        + (byGet ? "get" : "post") + "), accepted " + accepted[i],
                        accepted[i] ? 1 : 0, told[i].get());
            }
        }
    }

    /** The thread that writes the requests of {@link #channel}, once it is made. */
    private Thread awaitWriter() throws Exception {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (true) {
            Thread writer = (Thread) field("writer");
            if (writer != null) return writer;
            assertTrue("no thread writes the requests", System.nanoTime() < deadline);
            Thread.sleep(2);
        }
    }

    /** A field of {@link #channel}: a test holds a monitor of its to stop who needs it. */
    private Object field(String name) throws Exception {
        java.lang.reflect.Field field = ReverseChannel.class.getDeclaredField(name);
        field.setAccessible(true);
        synchronized (channel) {
            return field.get(channel);
        }
    }
}
