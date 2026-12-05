package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.net.BodyBudget;

/**
 * One exchange at a time on a channel: a request leaves once the sender began to answer
 * the one before it. A sender that got the event of a
 * loading and a request for a resource written 2 ms apart gave the resource only when the
 * next event reached it, ten seconds later.
 */
public final class ReverseChannelPaceTest {
    private static final String OK = "HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n";
    private static final String SESSION_ID = "session-marker";
    private static final String PURPOSE = "purpose-marker";

    @Rule public final Timeout limit = Timeout.seconds(20);

    private final List<String> log = new ArrayList<>();
    /** What the sender writes, read by the channel. */
    private final PipedOutputStream senderOut = new PipedOutputStream();
    /** What the channel writes, read by the sender. */
    private final PipedInputStream senderIn = new PipedInputStream(64 * 1024);
    private ReverseChannel channel;
    private Thread serving;

    @After public void stop() throws Exception {
        if (channel != null) channel.close();
        senderOut.close();
        if (serving != null) serving.join(5_000);
    }

    private void serve() throws IOException {
        serve(ReplyPace.ANSWER_BEGUN_WITHIN_MS);
    }

    private void serve(long answerWithinMs) throws IOException {
        channel = new ReverseChannel(SESSION_ID, PURPOSE, new ReceiverLog() {
            @Override public void info(String message) { remember(message); }
            @Override public void warn(String message, Throwable cause) { remember(message); }
        }, () -> { }, new BodyBudget(ReverseChannel.MAX_REPLY_BODY_BYTES), answerWithinMs);
        PipedInputStream channelIn = new PipedInputStream(senderOut, 64 * 1024);
        PipedOutputStream channelOut = new PipedOutputStream(senderIn);
        serving = new Thread(() -> channel.serve(channelIn, channelOut), "test-serve");
        serving.start();
    }

    private synchronized void remember(String message) { log.add(message); }

    private synchronized String log() { return String.join("\n", log); }

    private static String event(String body) {
        return "POST /event HTTP/1.1\r\nContent-Type: text/x-apple-plist+xml\r\n"
                + "Content-Length: " + body.length() + "\r\nX-Apple-Session-ID: "
                + SESSION_ID + "\r\n\r\n"
                + body;
    }

    private String read(int length) throws IOException {
        return new String(senderIn.readNBytes(length), StandardCharsets.ISO_8859_1);
    }

    private void answer(String reply) throws IOException {
        senderOut.write(reply.getBytes(StandardCharsets.ISO_8859_1));
        senderOut.flush();
    }

    /** True when the channel wrote nothing more within {@code ms}. */
    private boolean nothingMoreWithin(long ms) throws Exception {
        long deadline = System.nanoTime() + ms * 1_000_000L;
        while (System.nanoTime() < deadline) {
            if (senderIn.available() > 0) return false;
            Thread.sleep(2);
        }
        return senderIn.available() == 0;
    }

    @Test public void theNextRequestLeavesOnlyOnceTheSenderBeganToAnswerTheOneBefore()
            throws Exception {
        serve();
        // The event of a loading, then the request of a resource, queued together.
        channel.postEvent("<loading/>".getBytes(StandardCharsets.UTF_8));
        List<Integer> acknowledged = new ArrayList<>();
        assertTrue(channel.post("<asks/>".getBytes(StandardCharsets.UTF_8),
                (status, body) -> {
                    synchronized (acknowledged) {
                        acknowledged.add(status);
                    }
                }));
        assertEquals(event("<loading/>"), read(event("<loading/>").length()));
        assertTrue("the request left beside the event, before its answer",
                nothingMoreWithin(300));

        answer(OK);
        assertEquals(event("<asks/>"), read(event("<asks/>").length()));
        answer(OK);
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (System.nanoTime() < deadline) {
            synchronized (acknowledged) {
                if (!acknowledged.isEmpty()) break;
            }
            Thread.sleep(2);
        }
        synchronized (acknowledged) {
            assertEquals("each answer reaches whoever asked what it answers", List.of(200),
                    acknowledged);
        }
        // The request held behind the answer is told, and nothing else.
        assertEquals(log(), 1, log().split("\n", -1).length);
        assertTrue(log(), log().contains("of them waiting for the answer to the one before"));
    }

    @Test public void aRequestHeldBehindAnAnswerIsToldAsItLeavesAndOneNotHeldIsNot()
            throws Exception {
        serve();
        channel.postEvent("<e0/>".getBytes(StandardCharsets.UTF_8));
        assertEquals(event("<e0/>"), read(event("<e0/>").length()));
        // Two behind an answer not begun: the second waits in the queue for the first to
        // leave, then for the answer to the first.
        channel.postEvent("<e1/>".getBytes(StandardCharsets.UTF_8));
        channel.postEvent("<e2/>".getBytes(StandardCharsets.UTF_8));
        Thread.sleep(100);
        answer(OK);
        assertEquals(event("<e1/>"), read(event("<e1/>").length()));
        Thread.sleep(100);
        answer(OK);
        assertEquals(event("<e2/>"), read(event("<e2/>").length()));
        answer(OK);
        await(() -> fieldAnswered() == 3);
        // All answered: the next leaves without a wait, and says nothing.
        channel.postEvent("<e3/>".getBytes(StandardCharsets.UTF_8));
        assertEquals(event("<e3/>"), read(event("<e3/>").length()));
        answer(OK);
        await(() -> fieldAnswered() == 4);
        channel.close();
        assertFalse("a held request must not log the session ID", log().contains(SESSION_ID));
        String[] lines = log().split("\n", -1);
        assertEquals(log(), 2, lines.length);
        long[] first = told(lines[0]);
        assertTrue(lines[0], first[1] >= 90 && first[1] < ReplyPace.ANSWER_BEGUN_WITHIN_MS);
        assertTrue(lines[0], first[0] >= first[1]);
        long[] second = told(lines[1]);
        assertTrue(lines[1], second[1] >= 90 && second[1] < ReplyPace.ANSWER_BEGUN_WITHIN_MS);
        assertTrue("the wait in the queue behind <e1/> is not a wait for an answer: "
                + lines[1], second[0] - second[1] >= 90);
    }

    /** The two times of a line that tells a request held: since it was queued, and waiting. */
    private static long[] told(String line) {
        java.util.regex.Matcher told = java.util.regex.Pattern.compile("Reverse channel: "
                + "a request left (\\d+) ms after it was queued, (\\d+) ms of them "
                + "waiting for the answer to the one before").matcher(line);
        assertTrue(line, told.matches());
        return new long[] {Long.parseLong(told.group(1)), Long.parseLong(told.group(2))};
    }

    @Test public void aSenderThatNeverAnswersHasTheNextRequestAtTheBoundToldOnce()
            throws Exception {
        serve(400);
        for (String body : new String[] {"<one/>", "<two/>", "<three/>", "<four/>"}) {
            channel.postEvent(body.getBytes(StandardCharsets.UTF_8));
        }
        assertEquals(event("<one/>"), read(event("<one/>").length()));
        long readNs = System.nanoTime();
        assertEquals(event("<two/>"), read(event("<two/>").length()));
        long waitedMs = (System.nanoTime() - readNs) / 1_000_000L;
        assertTrue("left after " + waitedMs + " ms", waitedMs >= 300);
        // The sender answers none of them: it is not waited for again, and said once.
        long nextNs = System.nanoTime();
        assertEquals(event("<three/>") + event("<four/>"),
                read(event("<three/>").length() + event("<four/>").length()));
        long lateMs = (System.nanoTime() - nextNs) / 1_000_000L;
        assertTrue("left after " + lateMs + " ms more", lateMs < 300);
        assertFalse("a late answer must not log the channel purpose", log().contains(PURPOSE));
        assertEquals(log(), 1, log().split("began no answer within 400 ms", -1).length - 1);
        assertTrue(log(), log().contains("Reverse channel: the sender began no "
                + "answer within 400 ms; what waits behind leaves without it, until it answers"));

        // Once it answers what it owed, it is waited for again, with the journal silent.
        answer(OK + OK + OK + OK);
        await(() -> fieldAnswered() == 4);
        channel.postEvent("<five/>".getBytes(StandardCharsets.UTF_8));
        channel.postEvent("<six/>".getBytes(StandardCharsets.UTF_8));
        assertEquals(event("<five/>"), read(event("<five/>").length()));
        readNs = System.nanoTime();
        assertEquals(event("<six/>"), read(event("<six/>").length()));
        waitedMs = (System.nanoTime() - readNs) / 1_000_000L;
        assertTrue("left after " + waitedMs + " ms", waitedMs >= 300);
        assertEquals(log(), 1, log().split("began no answer within", -1).length - 1);
        channel.close();
        assertTrue(log(), log().endsWith("Reverse channel: 2 times in all, a "
                + "request left without the answer to the one before"));
    }

    /**
     * A sender fallen one request behind answers each when
     * the next reaches it. Once the bound was reached, what comes next leaves at once, as
     * it did before the channel waited for answers, until the sender has caught up.
     */
    @Test public void aSenderOneRequestBehindHoldsBackOneRequestByTheBoundAndNoMore()
            throws Exception {
        serve(400);
        channel.postEvent("<e0/>".getBytes(StandardCharsets.UTF_8));
        assertEquals(event("<e0/>"), read(event("<e0/>").length()));
        long postedNs = System.nanoTime();
        channel.postEvent("<e1/>".getBytes(StandardCharsets.UTF_8));
        assertEquals(event("<e1/>"), read(event("<e1/>").length()));
        long waitedMs = (System.nanoTime() - postedNs) / 1_000_000L;
        assertTrue("left after " + waitedMs + " ms", waitedMs >= 300);
        answer(OK);
        for (String body : new String[] {"<e2/>", "<e3/>", "<e4/>"}) {
            postedNs = System.nanoTime();
            channel.postEvent(body.getBytes(StandardCharsets.UTF_8));
            assertEquals(event(body), read(event(body).length()));
            waitedMs = (System.nanoTime() - postedNs) / 1_000_000L;
            assertTrue(body + " left after " + waitedMs + " ms", waitedMs < 200);
            // Answers the one before: still one behind.
            answer(OK);
        }
        channel.close();
        assertEquals(log(), 1, log().split("began no answer within 400 ms", -1).length - 1);
        assertFalse(log(), log().contains("times in all"));
    }

    @Test public void closingTheChannelEndsTheWaitForAnAnswer() throws Exception {
        serve(15_000);
        channel.postEvent("<loading/>".getBytes(StandardCharsets.UTF_8));
        List<Integer> told = new ArrayList<>();
        assertTrue(channel.post("<asks/>".getBytes(StandardCharsets.UTF_8),
                (status, body) -> {
                    synchronized (told) {
                        told.add(status);
                    }
                }));
        assertEquals(event("<loading/>"), read(event("<loading/>").length()));
        assertTrue(nothingMoreWithin(100));
        long closingNs = System.nanoTime();
        channel.close();
        // Told by the close itself, before it returns: the request waits for its turn
        // where the close sees it, not on the thread that writes alone.
        synchronized (told) {
            assertEquals("whoever waits behind learns that no reply will come", List.of(-1),
                    told);
        }
        await(() -> !writerAlive());
        long endedMs = (System.nanoTime() - closingNs) / 1_000_000L;
        assertTrue("ended " + endedMs + " ms after the close", endedMs < 5_000);
        assertTrue("nothing left after the close", nothingMoreWithin(100));
    }

    @Test public void aLongAnswerToAPhotoLosesAndDisordersNothing() throws Exception {
        serve(15_000);
        List<String> handed = new ArrayList<>();
        byte[] photo = new byte[40_000];
        for (int i = 0; i < photo.length; i++) photo[i] = (byte) i;
        byte[][] received = new byte[1][];
        channel.get("/slideshows/1/assets/1", "image/jpeg", (status, body) -> {
            synchronized (handed) {
                handed.add("photo " + status + " " + body.length);
                received[0] = body;
            }
        });
        assertTrue(channel.post("<asks/>".getBytes(StandardCharsets.UTF_8),
                (status, body) -> {
                    synchronized (handed) {
                        handed.add("event " + status);
                    }
                }));
        channel.get("/slideshows/1/assets/2", "image/jpeg", (status, body) -> {
            synchronized (handed) {
                handed.add("second " + status + " "
                        + new String(body, StandardCharsets.US_ASCII));
            }
        });
        String asked = "GET /slideshows/1/assets/1 HTTP/1.1\r\nAccept: image/jpeg\r\n"
                + "Content-Length: 0\r\nX-Apple-Session-ID: " + SESSION_ID + "\r\n\r\n";
        assertEquals(asked, read(asked.length()));
        assertTrue(nothingMoreWithin(100));

        // The photo begins: the sender read its request, and the next one leaves while
        // the rest of the photo comes.
        answer("HTTP/1.1 200 OK\r\nContent-Length: " + photo.length + "\r\n\r\n");
        senderOut.write(photo, 0, 1_000);
        senderOut.flush();
        assertEquals(event("<asks/>"), read(event("<asks/>").length()));
        assertTrue("the third waits for the answer to the second", nothingMoreWithin(100));
        senderOut.write(photo, 1_000, photo.length - 1_000);
        answer(OK);
        assertEquals(asked.replace("assets/1", "assets/2"), read(asked.length()));
        answer("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok");
        await(() -> {
            synchronized (handed) {
                return handed.size() == 3;
            }
        });
        synchronized (handed) {
            assertEquals(List.of("photo 200 " + photo.length, "event 200", "second 200 ok"),
                    handed);
            assertArrayEquals(photo, received[0]);
        }
        assertFalse(log(), log().contains("began no answer"));
    }

    /** How many answers the channel read the first byte of. */
    private long fieldAnswered() throws Exception {
        java.lang.reflect.Field pace = ReverseChannel.class.getDeclaredField("pace");
        pace.setAccessible(true);
        Object of = pace.get(channel);
        java.lang.reflect.Field begun = ReplyPace.class.getDeclaredField("begun");
        begun.setAccessible(true);
        synchronized (of) {
            return begun.getLong(of);
        }
    }

    private boolean writerAlive() {
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.isAlive() && thread.getName().equals("airplay-reverse")) return true;
        }
        return false;
    }

    private static void await(BooleanSupplierWithFault condition) throws Exception {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!condition.getAsBoolean()) {
            assertTrue("not within 5 s", System.nanoTime() < deadline);
            Thread.sleep(2);
        }
    }

    private interface BooleanSupplierWithFault {
        boolean getAsBoolean() throws Exception;
    }
}
