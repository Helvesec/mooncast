package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.net.HttpRequest;
import tv.mooncast.receiver.net.HttpRequestReader;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.XmlPlist;

/**
 * A video whose address only its sender can read: the host asks the sender for what is
 * there, the sender gives it in a request of its own, and every wait ends.
 */
public final class SenderResourcesTest {
    private static final String MASTER = "mlhls://localhost/a1/master.m3u8?token=secret";
    private static final byte[] OK = "HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n"
            .getBytes(StandardCharsets.ISO_8859_1);

    @Rule public final Timeout limit = Timeout.seconds(30);

    private final List<String> log = new ArrayList<>();
    private final ReceiverLog remembering = new ReceiverLog() {
        @Override public void info(String message) { remember(message); }
        @Override public void warn(String message, Throwable cause) { remember(message); }
    };
    private final Host host = new Host();
    private final AirPlayReceiver receiver = new AirPlayReceiver(ReceiverConfig
            .builder("Test", ReceiverIdentity.generate()).mediaPlayback(true)
            .log(remembering).build(), new NoMirror(), host);
    private final PlaybackRequests control = new PlaybackRequests(receiver.playback(),
            receiver.info(), remembering, () -> { });
    private final ExecutorService asking = Executors.newCachedThreadPool();
    /** What the receiver writes on the channel, read by the sender. */
    private final PipedInputStream senderIn = new PipedInputStream(1 << 16);
    private HttpRequestReader events;
    private ReverseChannel channel;
    private Thread serving;
    /** The other channels the sender opened, and every stream a test can break. */
    private final List<SenderEnd> others = new ArrayList<>();
    private final List<BreakableStream> breakable = new ArrayList<>();
    /** What the sender writes on its channel, read by the receiver. */
    private final BreakableStream fromSender = new BreakableStream();
    /** The connections a sender gave a resource on and keeps open. */
    private final List<GatedSocket> gated = new ArrayList<>();

    @After public void stop() throws Exception {
        asking.shutdownNow();
        if (channel != null) channel.close();
        for (SenderEnd other : others) other.channel.close();
        // Nothing cuts the connection of a channel here: its thread ends with its stream.
        for (BreakableStream stream : breakable) stream.breakNow();
        for (GatedSocket socket : gated) socket.close();
        if (serving != null) serving.join(5_000);
        for (SenderEnd other : others) other.serving.join(5_000);
    }

    private synchronized void remember(String message) { log.add(message); }

    private synchronized String log() { return String.join("\n", log); }

    /**
     * The sender of session {@code s} turns a connection around for its events; the end of
     * the channel is told as the connection of a receiver tells it.
     */
    private void openChannel() throws Exception {
        assertEquals(101, control.handle(request("POST /reverse HTTP/1.1\r\n"
                + "X-Apple-Session-ID: s\r\nX-Apple-Purpose: event\r\n", new byte[0])).status());
        ReverseChannel opened = control.takeUpgrade();
        channel = opened;
        PipedOutputStream channelOut = new PipedOutputStream(senderIn);
        serving = new Thread(() -> {
            try {
                opened.serve(fromSender, channelOut);
            } finally {
                receiver.playback().channelClosed(opened);
            }
        }, "test-serve");
        serving.start();
        events = new HttpRequestReader(senderIn, 1 << 20);
    }

    /**
     * What a sender writes on its channel, which a test can end, or break without ending
     * it, and which tells when the receiver has read all of it.
     */
    private final class BreakableStream extends java.io.InputStream {
        private final byte[] broken = new byte[0];
        private final byte[] ended = new byte[0];
        private final java.util.ArrayDeque<byte[]> written = new java.util.ArrayDeque<>();
        private byte[] current = new byte[0];
        private int at;
        /** True while the receiver waits for more than was written. */
        private boolean readToTheEnd;

        BreakableStream() { breakable.add(this); }

        synchronized void write(byte[] bytes) {
            written.add(bytes.clone());
            readToTheEnd = false;
            notifyAll();
        }

        /** The next read fails as the read of a connection that was cut does. */
        synchronized void breakNow() {
            written.add(broken);
            readToTheEnd = false;
            notifyAll();
        }

        /** The sender closes: the next read, and every one after it, finds the end. */
        synchronized void end() {
            written.add(ended);
            readToTheEnd = false;
            notifyAll();
        }

        /**
         * Returns once the receiver has read all that was written and waits for more. The
         * replies of a channel are read and dealt with one after the other by one thread:
         * when it comes back for more, it has dealt with every reply written so far.
         */
        synchronized void awaitRead() throws InterruptedException {
            while (!readToTheEnd) wait();
        }

        @Override public synchronized int read() throws java.io.IOException {
            while (at == current.length) {
                if (current == ended) return -1;
                while (written.isEmpty()) {
                    readToTheEnd = true;
                    notifyAll();
                    try {
                        wait();
                    } catch (InterruptedException over) {
                        throw new java.io.InterruptedIOException();
                    }
                }
                current = written.poll();
                at = 0;
                if (current == broken) throw new java.io.IOException("Connection reset");
            }
            return current[at++] & 0xff;
        }
    }

    /**
     * The sender of session {@code s} turns one more connection around for {@code purpose}.
     * The channel is among those of the session from here on; its connection has not come
     * to serve it yet, so that nothing queued on it leaves.
     */
    private ReverseChannel reverse(String purpose) throws Exception {
        assertEquals(101, control.handle(request("POST /reverse HTTP/1.1\r\n"
                + "X-Apple-Session-ID: s\r\nX-Apple-Purpose: " + purpose + "\r\n",
                new byte[0])).status());
        return control.takeUpgrade();
    }

    /** One more channel that is served, as its sender has it. */
    private final class SenderEnd {
        final ReverseChannel channel;
        /** What the sender writes on the channel. */
        final BreakableStream out = new BreakableStream();
        /** What the receiver writes on the channel, read as the sender reads it. */
        final HttpRequestReader events;
        final Thread serving;

        /** The connection of {@code channel} comes to serve it. */
        SenderEnd(ReverseChannel channel) throws Exception {
            this.channel = channel;
            PipedInputStream in = new PipedInputStream(1 << 16);
            PipedOutputStream channelOut = new PipedOutputStream(in);
            serving = new Thread(() -> {
                try {
                    channel.serve(out, channelOut);
                } finally {
                    receiver.playback().channelClosed(channel);
                }
            }, "test-serve-other");
            serving.setDaemon(true);
            events = new HttpRequestReader(in, 1 << 20);
            others.add(this);
            serving.start();
        }

        Map<String, Object> nextEvent() throws Exception { return read(events); }

        /** Acknowledges an event, and returns once the receiver has dealt with that. */
        void acknowledge() throws Exception {
            out.write(OK);
            out.awaitRead();
        }
    }

    private SenderResources play(String address) throws Exception {
        assertEquals(200, control.handle(request("POST /play HTTP/1.1\r\n"
                + "X-Apple-Session-ID: s\r\n", BplistCodec.write(Map.of(
                        "Content-Location", address)))).status());
        return host.senders.get(host.senders.size() - 1);
    }

    private Future<SenderResource> ask(SenderResources sender, String address, long waitMs) {
        Callable<SenderResource> call = () -> sender.fetch(address, waitMs);
        return asking.submit(call);
    }

    /** The next event the receiver sent on the channel, read as the sender reads it. */
    private Map<String, Object> nextEvent() throws Exception { return read(events); }

    private static Map<String, Object> read(HttpRequestReader events) throws Exception {
        HttpRequest event = events.read();
        assertEquals("POST", event.method());
        assertEquals("/event", event.path());
        assertEquals("text/x-apple-plist+xml", event.header("Content-Type"));
        assertEquals("s", event.header("X-Apple-Session-ID"));
        return XmlPlist.readDictionary(event.body());
    }

    /** What {@code event}, a request for a resource, asks for: its number and its address. */
    private static Map<?, ?> asked(Map<String, Object> event) {
        return (Map<?, ?>) event.get("request");
    }

    /**
     * The sender answers an event with 200, and the receiver has read that answer when
     * this returns. A test that went on as soon as the answer was written did not know
     * what it tested: the receiver had read it, or was still to.
     */
    private void acknowledge() throws Exception {
        fromSender.write(OK);
        fromSender.awaitRead();
    }

    /** The sender gives a resource: {@code POST /action} on a connection of its own. */
    private int give(Map<String, Object> action) throws Exception {
        return giveAs("s", action);
    }

    /**
     * The same from a device that names {@code session}, or no session when null. The
     * answer to its request is written when this returns, as its connection tells it.
     */
    private int giveAs(String session, Map<String, Object> action) throws Exception {
        PlaybackRequests other = new PlaybackRequests(receiver.playback(), receiver.info(),
                remembering, () -> { });
        try {
            return other.handle(request("POST /action HTTP/1.1\r\n" + (session == null ? ""
                    : "X-Apple-Session-ID: " + session + "\r\n"),
                    BplistCodec.write(action, 8 << 20))).status();
        } finally {
            other.answerWritten();
        }
    }

    /**
     * An answer as the real sender that was measured writes one: the resource, the
     * address, the status and the number in a dictionary "params", and no headers.
     */
    private static Map<String, Object> answer(Object number, String address, long status,
            byte[] data) {
        Map<String, Object> given = new LinkedHashMap<>();
        given.put("FCUP_Response_Data", data);
        given.put("FCUP_Response_URL", address);
        given.put("FCUP_Response_StatusCode", status);
        given.put("FCUP_Response_RequestID", number);
        return answerOf(given);
    }

    private static Map<String, Object> answerOf(Map<String, Object> given) {
        Map<String, Object> action = new LinkedHashMap<>();
        action.put("type", "unhandledURLResponse");
        action.put("params", given);
        return action;
    }

    /** What {@code action}, an answer, gives: the dictionary its fields are in. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> given(Map<String, Object> action) {
        return (Map<String, Object>) action.get("params");
    }

    private static SenderRefusalException.Reason refusal(Future<SenderResource> asked)
            throws Exception {
        try {
            asked.get(10, TimeUnit.SECONDS);
        } catch (ExecutionException failed) {
            return ((SenderRefusalException) failed.getCause()).reason();
        }
        throw new AssertionError("the resource was given");
    }

    @Test public void aResourceIsAskedOnTheChannelOfEventsAndGivenInAnAction() throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        assertEquals(MASTER, host.requests.get(0).location);
        assertTrue(host.requests.get(0).readBySender());

        // The host says the video loads: its sender is told under the number of the video.
        host.listeners.get(0).onPlaybackStatus(PlaybackStatus.LOADING);
        Map<String, Object> loading = nextEvent();
        assertEquals("video", loading.get("category"));
        acknowledge();

        Future<SenderResource> asked = ask(sender, MASTER, 10_000);
        Map<String, Object> event = nextEvent();
        // The type and the number of the video, the one its other events carry, beside
        // each other; the number of the request and the address in "request"; nothing else.
        assertEquals("unhandledURLRequest", event.get("type"));
        assertEquals(loading.get("sessionID"), event.get("sessionID"));
        assertEquals(1L, event.get("sessionID"));
        assertEquals(1L, asked(event).get("FCUP_Response_RequestID"));
        assertEquals(MASTER, asked(event).get("FCUP_Response_URL"));
        assertEquals(2, asked(event).size());
        assertEquals(3, event.size());
        acknowledge();
        assertFalse("the answer to the event is not the resource", asked.isDone());

        // The status 0 a real sender writes is not one of HTTP and says nothing: the
        // resource came, it is there. It comes without headers.
        byte[] playlist = "#EXTM3U\n".getBytes(StandardCharsets.UTF_8);
        assertEquals(200, give(answer(1L, MASTER, 0, playlist)));
        SenderResource resource = asked.get(10, TimeUnit.SECONDS);
        assertEquals(200, resource.status);
        assertTrue(resource.isThere());
        assertEquals(MASTER, resource.address);
        assertArrayEquals(playlist, resource.data);
        assertEquals(Map.of(), resource.headers);

        // The next one has the next number; a segment is larger than a control message
        // may be, and comes whole.
        String segment = "mlhls://localhost/a1/seg-1.ts";
        asked = ask(sender, segment, 10_000);
        assertEquals(2L, asked(nextEvent()).get("FCUP_Response_RequestID"));
        acknowledge();
        byte[] large = new byte[3 << 20];
        large[large.length - 1] = 7;
        assertEquals(200, give(answer(2L, segment, 200, large)));
        assertArrayEquals(large, asked.get(10, TimeUnit.SECONDS).data);

        assertEquals(0, receiver.playback().requestsWaiting());
        // The journal records the sizes and recognized protocol fields.
        assertTrue(log(), log().contains(
                "Resource 1 asked from session (present): an address of 45 characters"));
        assertTrue(log(), log().contains("Resource answer 1: it says the status 0, "
                + "taken as 200"));
        assertTrue(log(), log().contains("Resource answer, its names and types: {type: text "
                + "of 20 characters, params: {FCUP_Response_Data: data of 8 bytes, "
                + "FCUP_Response_URL: text of 45 characters, FCUP_Response_StatusCode: whole "
                + "number, FCUP_Response_RequestID: whole number}}"));
        assertTrue(log(), log().contains("Resource 1 given: status 200, 8 bytes, headers: 0"));
        assertFalse(log(), log().contains("secret"));
    }

    @Test public void anAnswerThatSaysNoIsHandedOverAsSuch() throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        Future<SenderResource> asked = ask(sender, MASTER, 10_000);
        nextEvent();
        acknowledge();
        // Nothing but the number and a status, without a resource. No real sender was
        // seen to say no: this is what is done of one that does.
        Map<String, Object> given = new LinkedHashMap<>();
        given.put("FCUP_Response_RequestID", 1L);
        given.put("FCUP_Response_StatusCode", 404L);
        assertEquals(200, give(answerOf(given)));
        SenderResource resource = asked.get(10, TimeUnit.SECONDS);
        assertEquals(404, resource.status);
        assertFalse(resource.isThere());
        assertEquals(0, resource.data.length);
        assertTrue(resource.headers.isEmpty());
    }

    @Test public void whereASenderSaysAResourceIsReachesTheHostAndStaysOutOfTheLog()
            throws Exception {
        // For a video segment the sender answers, in 3 ms, with status 302, no data and
        // one header, Location, an https address of 1198 to 1256 characters. The address
        // of this test is made up to the length of one of them.
        openChannel();
        SenderResources sender = play(MASTER);
        String piece = "mlhls://localhost/itag/234/s/0/6006/slices%3D0-163158/0";
        String web = "https://rr4---sn-test.cdn.example/videoplayback/id/"
                + "tokenInThePath".repeat(40) + "?sig=tokenInTheQuery" + "x".repeat(601);
        assertEquals(1232, web.length());
        Future<SenderResource> asked = ask(sender, piece, 10_000);
        nextEvent();
        acknowledge();
        Map<String, Object> given = new LinkedHashMap<>();
        given.put("FCUP_Response_URL", piece);
        given.put("FCUP_Response_RequestID", 1L);
        given.put("FCUP_Response_StatusCode", 302L);
        given.put("FCUP_Response_Headers", Map.of("Location", web));
        assertEquals(200, give(answerOf(given)));
        SenderResource resource = asked.get(10, TimeUnit.SECONDS);
        assertEquals(302, resource.status);
        assertFalse(resource.isThere());
        assertEquals(0, resource.data.length);
        assertEquals(web, resource.header("LOCATION"));
        // The line of the trial, to the letter.
        assertTrue(log(), log().contains("Resource answer, its names and types: {type: text "
                + "of 20 characters, params: {FCUP_Response_URL: text of 55 characters, "
                + "FCUP_Response_RequestID: whole number, FCUP_Response_StatusCode: whole "
                + "number, FCUP_Response_Headers: {Location: text of 1232 characters}}}"));
        assertTrue(log(), log().contains("Resource answer 1: it says the status 302, taken "
                + "as 302"));
        assertTrue(log(), log().contains("Resource 1 given: status 302, 0 bytes, headers: 1"));

        // A redirected resource follows the same path. The journal gives its URL length.
        String sent = "mlhls://localhost/moved/tokenInThePath/0?sig=tokenInTheQuery";
        Callable<SenderResource> call = () -> sender.fetchWhereSent(sent, 10_000);
        asked = asking.submit(call);
        Map<?, ?> second = asked(nextEvent());
        assertEquals(sent, second.get("FCUP_Response_URL"));
        acknowledge();
        assertEquals(200, give(answer(2L, sent, 0, new byte[] {1, 2, 3})));
        assertArrayEquals(new byte[] {1, 2, 3}, asked.get(10, TimeUnit.SECONDS).data);
        assertTrue(log(), log().contains("Resource 2 asked from session (present): an address of 60 "
                + "characters"));
        assertFalse(log(), log().contains("oken"));
    }

    @Test public void theHeadersASenderGivesWithAResourceReachTheHost() throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        Future<SenderResource> asked = ask(sender, MASTER, 10_000);
        nextEvent();
        acknowledge();
        // The answer that was measured has no headers, and no real sender was seen to give
        // any: this is what is done of them if one does, in "params" beside the resource.
        // A host names the type of what it serves by them, so they must come through.
        byte[] playlist = "#EXTM3U\n".getBytes(StandardCharsets.UTF_8);
        Map<String, Object> action = answer(1L, MASTER, 0, playlist);
        Map<String, Object> said = new LinkedHashMap<>();
        said.put("Content-Type", "application/x-mpegURL");
        said.put("Content-Length", 8L);
        given(action).put("FCUP_Response_Headers", said);
        assertEquals(200, give(action));
        SenderResource resource = asked.get(10, TimeUnit.SECONDS);
        assertArrayEquals(playlist, resource.data);
        // By their names, whatever the case a host asks them in.
        assertEquals("application/x-mpegURL", resource.header("content-TYPE"));
        assertEquals("8", resource.header("Content-Length"));
        assertEquals(Map.of("content-type", "application/x-mpegURL", "content-length", "8"),
                resource.headers);
        assertTrue(log(), log().contains("Resource 1 given: status 200, 8 bytes, headers: 2"));
    }

    @Test public void whatASenderAnswersWithIsLoggedByItsNamesAndTypesAndNothingElse()
            throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        Future<SenderResource> asked = ask(sender, MASTER, 10_000);
        nextEvent();
        acknowledge();
        // The shape reports types while masking names outside the known fields.
        Map<String, Object> given = new LinkedHashMap<>();
        given.put("private-key-of-" + "x".repeat(60), "private-value");
        given.put("FCUP_Response_RequestID", 1L);
        given.put("FCUP_Response_URL", MASTER);
        given.put("FCUP_Response_StatusCode", 200L);
        given.put("FCUP_Response_Headers", Map.of("Set-Cookie", "session=private-cookie"));
        given.put("FCUP_Response_Data", "#EXTM3U\nprivate-line\n".getBytes(
                StandardCharsets.UTF_8));
        given.put("unknownReal", 1.5);
        given.put("unknownFlag", true);
        given.put("unknownList", List.of("private-item", 7L));
        given.put("unknownFields", Map.of("Some-Name", "private-text"));
        Map<String, Object> action = answerOf(given);
        action.put("besideTheType", "private-text");
        assertEquals(200, give(action));
        asked.get(10, TimeUnit.SECONDS);

        // What is in "params" is shown as what stands beside the type is.
        assertTrue(log(), log().contains("Resource answer, its names and types: "
                + "{type: text of 20 characters, params: {?: text of "
                + "13 characters, FCUP_Response_RequestID: whole number, "
                + "FCUP_Response_URL: text of 45 characters, "
                + "FCUP_Response_StatusCode: whole number, "
                + "FCUP_Response_Headers: {Set-Cookie: text of 22 characters}, "
                + "FCUP_Response_Data: data of 21 bytes, ?: real number, "
                + "?: boolean, ?: [text of 12 characters, whole number], "
                + "?: {?: text of 12 characters}}, "
                + "?: text of 12 characters}"));
        assertFalse(log(), log().contains("private"));
        assertFalse(log(), log().contains("secret"));

        // An answer nobody can read is shown as well.
        assertEquals(200, give(Map.of("type", "unhandledURLResponse", "body",
                new byte[] {1, 2, 3})));
        assertTrue(log(), log().contains("Resource answer, its names and types: "));
        assertTrue(log(), log().contains("?: data of 3 bytes"));
    }

    @Test public void anAnswerWithoutAStatusOfHttpIsJudgedByWhatItCarries() throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        byte[] playlist = "#EXTM3U\n".getBytes(StandardCharsets.UTF_8);

        // No status at all, and the resource: it is there.
        Future<SenderResource> asked = ask(sender, MASTER, 10_000);
        nextEvent();
        acknowledge();
        Map<String, Object> silent = answer(1L, MASTER, 0, playlist);
        given(silent).remove("FCUP_Response_StatusCode");
        assertEquals(200, give(silent));
        SenderResource resource = asked.get(10, TimeUnit.SECONDS);
        assertEquals(200, resource.status);
        assertArrayEquals(playlist, resource.data);
        assertTrue(log(), log().contains("Resource answer 1: it says no status, "
                + "taken as 200"));

        // A status of 0, or one that is no number of HTTP, and nothing with it: nothing
        // says the resource is there, and the host is not told that it is.
        long number = 2;
        for (long status : new long[] {0, 1_000, -1}) {
            asked = ask(sender, MASTER, 10_000);
            nextEvent();
            acknowledge();
            assertEquals(200, give(answer(number++, MASTER, status, new byte[0])));
            resource = asked.get(10, TimeUnit.SECONDS);
            assertEquals(0, resource.status);
            assertFalse(resource.isThere());
        }

        // A status of HTTP is the status of the resource, whatever comes with it.
        asked = ask(sender, MASTER, 10_000);
        nextEvent();
        acknowledge();
        assertEquals(200, give(answer(number, MASTER, 403, playlist)));
        assertEquals(403, asked.get(10, TimeUnit.SECONDS).status);
    }

    @Test public void theFieldsOfAnAnswerAreReadInItsParamsAndNowhereElse()
            throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        byte[] playlist = "#EXTM3U\n".getBytes(StandardCharsets.UTF_8);
        Future<SenderResource> asked = ask(sender, MASTER, 10_000);
        nextEvent();
        acknowledge();

        // The real sender that was measured has its fields in a dictionary "params". An
        // answer that has them beside its type, which is where they were supposed to be
        // before, or in a dictionary of another name, or deeper, is not read: it is
        // accepted, the log says what it is made of, so that the form can be learnt and
        // written, and the resource is still waited for.
        Map<String, Object> fields = given(answer(1L, MASTER, 200, playlist));
        Map<String, Object> action = new LinkedHashMap<>(fields);
        action.put("type", "unhandledURLResponse");
        assertEquals(200, give(action));
        action = new LinkedHashMap<>();
        action.put("type", "unhandledURLResponse");
        action.put("wherever", fields);
        assertEquals(200, give(action));
        assertEquals(200, give(answerOf(Map.of("inner", fields))));
        try {
            asked.get(300, TimeUnit.MILLISECONDS);
            throw new AssertionError("fields that are not in the params were read");
        } catch (java.util.concurrent.TimeoutException stillWaiting) {
            // As it should.
        }
        assertEquals(1, receiver.playback().requestsWaiting());
        assertTrue(log(), log().contains("Resource answer, its names and types: "
                + "{FCUP_Response_Data: data of 8 bytes, FCUP_Response_URL: "));
        assertTrue(log(), log().contains("Resource answer, its names and types: {type: text "
                + "of 20 characters, ?: {FCUP_Response_Data: data of 8 bytes, "));
        assertTrue(log(), log().contains("params: {?: {FCUP_Response_Data: "));
        assertEquals(log(), 3, count(log(), "Resource answer with none of the names an "
                + "answer is known by in its \"params\": left aside"));

        // In the params they are read, whatever else the answer holds: what stands
        // beside the type, another status and no resource here, counts for nothing.
        action = answer(1L, MASTER, 0, playlist);
        action.putAll(given(answer(1L, MASTER, 404, new byte[0])));
        action.put("deeper", answer(1L, MASTER, 404, new byte[0]));
        assertEquals(200, give(action));
        SenderResource resource = asked.get(10, TimeUnit.SECONDS);
        assertEquals(200, resource.status);
        assertArrayEquals(playlist, resource.data);

        // The resource as text is taken as well.
        asked = ask(sender, MASTER, 10_000);
        nextEvent();
        acknowledge();
        Map<String, Object> text = new LinkedHashMap<>();
        text.put("FCUP_Response_RequestID", 2L);
        text.put("FCUP_Response_Data", "#EXTM3U\n");
        assertEquals(200, give(answerOf(text)));
        assertArrayEquals(playlist, asked.get(10, TimeUnit.SECONDS).data);

        // An answer with none of the names is accepted and gives nothing to anybody.
        asked = ask(sender, MASTER, 300);
        nextEvent();
        acknowledge();
        assertEquals(200, give(answerOf(Map.of("number", 3L, "data", playlist))));
        assertEquals(200, give(Map.of("type", "unhandledURLResponse")));
        assertEquals(SenderRefusalException.Reason.TIMED_OUT, refusal(asked));
        assertEquals(log(), 5, count(log(), "Resource answer with none of the names an "
                + "answer is known by in its \"params\": left aside"));
    }

    @Test public void theAnswerMeasuredFromARealSenderGivesItsResource() throws Exception {
        // 15 November 2026, an iPhone 18 (iOS 27.2.1) and YouTube: the answer to the
        // request for the master playlist, as it was written.
        // The channel of events is open before the play request, which says this (the
        // name of the video and where it starts are made up).
        openChannel();
        String master = "mlhls://localhost/master.m3u8";
        Map<String, Object> said = new LinkedHashMap<>();
        said.put("Content-Location", master);
        said.put("mediaType", "streaming");
        said.put("streamType", 1L);
        said.put("Start-Position-Seconds", 5.14);
        said.put("Start-Position", 0.0);
        said.put("uuid", "00000000-0000-4000-8000-000000000001");
        said.put("rate", 1.0);
        said.put("volume", 1.0);
        said.put("referenceRestrictions", 2L);
        said.put("playbackRestrictions", 0L);
        said.put("mightSupportStorePastisKeyRequests", true);
        said.put("clientProcName", "YouTube");
        said.put("clientBundleID", "com.google.ios.youtube");
        assertEquals(200, control.handle(request("POST /play HTTP/1.1\r\n"
                + "X-Apple-Session-ID: s\r\n", BplistCodec.write(said))).status());
        assertEquals(master, host.requests.get(0).location);
        assertTrue(host.requests.get(0).readBySender());
        assertEquals(5.14, host.requests.get(0).startSeconds, 0);
        SenderResources sender = host.senders.get(0);
        Future<SenderResource> asked = ask(sender, master, 10_000);
        long number = (Long) asked(nextEvent()).get("FCUP_Response_RequestID");
        acknowledge();

        byte[] playlist = new byte[11_163];
        java.util.Arrays.fill(playlist, (byte) '#');
        Map<String, Object> given = new LinkedHashMap<>();
        given.put("FCUP_Response_Data", playlist);
        given.put("FCUP_Response_URL", master);
        given.put("FCUP_Response_StatusCode", 0L);
        given.put("FCUP_Response_RequestID", number);
        assertEquals(200, give(answerOf(given)));
        SenderResource resource = asked.get(10, TimeUnit.SECONDS);
        assertEquals(200, resource.status);
        assertTrue(resource.isThere());
        assertArrayEquals(playlist, resource.data);
        assertTrue(resource.headers.isEmpty());
        // The three lines of the log of that trial, but for the number.
        assertTrue(log(), log().contains("Resource answer, its names and types: {type: text "
                + "of 20 characters, params: {FCUP_Response_Data: data of 11163 bytes, "
                + "FCUP_Response_URL: text of 29 characters, FCUP_Response_StatusCode: whole "
                + "number, FCUP_Response_RequestID: whole number}}"));
        assertTrue(log(), log().contains("Resource answer " + number
                + ": it says the status 0, taken as 200"));
        assertTrue(log(), log().contains("Resource " + number
                + " given: status 200, 11163 bytes, headers: 0"));
    }

    private static int count(String text, String part) {
        int found = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) found++;
        return found;
    }

    @Test public void aSenderThatGivesNothingIsWaitedForNoLongerThanAllowed() throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        long before = System.nanoTime();
        Future<SenderResource> asked = ask(sender, MASTER, 200);
        nextEvent();
        acknowledge();
        assertEquals(SenderRefusalException.Reason.TIMED_OUT, refusal(asked));
        long waitedMs = (System.nanoTime() - before) / 1_000_000;
        assertTrue("waited " + waitedMs + " ms", waitedMs >= 200 && waitedMs < 5_000);
        assertEquals(0, receiver.playback().requestsWaiting());

        // The resource that comes after all is accepted and finds nobody.
        assertEquals(200, give(answer(1L, MASTER, 200, new byte[1])));
        assertTrue(log(), log().contains("Resource answer 1 finds nobody waiting"));
        // And so does an answer to nothing asked, or one without a number.
        assertEquals(200, give(answer(77L, MASTER, 200, new byte[1])));
        assertEquals(200, give(answer("x", MASTER, 200, new byte[1])));
        assertTrue(log(), log().contains("Resource answer without a number finds nobody "
                + "waiting"));
    }

    @Test public void aResourceIsTakenFromTheSessionThatWasAskedAndFromNoOther()
            throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        Future<SenderResource> asked = ask(sender, MASTER, 10_000);
        nextEvent();
        acknowledge();

        // Another device of the network guesses the number, which is a small one, and
        // gives a playlist of its choice: under a session of its own, then under none,
        // with and without the address.
        byte[] forged = "#EXTM3U\nforged\n".getBytes(StandardCharsets.UTF_8);
        assertEquals(200, giveAs("another", answer(1L, MASTER, 200, forged)));
        assertEquals(200, giveAs(null, answer(1L, MASTER, 200, forged)));
        Map<String, Object> bare = answer(1L, MASTER, 200, forged);
        given(bare).remove("FCUP_Response_URL");
        assertEquals(200, giveAs("another", bare));
        try {
            asked.get(300, TimeUnit.MILLISECONDS);
            throw new AssertionError("the resource of another device was taken");
        } catch (java.util.concurrent.TimeoutException stillWaiting) {
            // The sender that was asked has given nothing yet.
        }
        assertEquals(1, receiver.playback().requestsWaiting());
        assertTrue(log(), log().contains("Resource answer 1 comes from a different session "
                + "(present): left aside"));
        assertTrue(log(), log().contains("Resource answer 1 comes from a different session "
                + "(unnamed): left aside"));

        // The sender itself is still heard, on any of its connections.
        byte[] playlist = "#EXTM3U\n".getBytes(StandardCharsets.UTF_8);
        assertEquals(200, give(answer(1L, MASTER, 200, playlist)));
        assertArrayEquals(playlist, asked.get(10, TimeUnit.SECONDS).data);
    }

    @Test public void aSenderThatRefusesTheRequestItselfIsNotWaitedFor() throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        Future<SenderResource> asked = ask(sender, MASTER, 20_000);
        nextEvent();
        fromSender.write("HTTP/1.1 503 Busy\r\nContent-Length: 0\r\n\r\n"
                .getBytes(StandardCharsets.ISO_8859_1));
        assertEquals(SenderRefusalException.Reason.REFUSED, refusal(asked));
        assertEquals(0, receiver.playback().requestsWaiting());
    }

    @Test public void theEndOfTheVideoEndsEveryWait() throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        Future<SenderResource> first = ask(sender, MASTER, 20_000);
        nextEvent();
        acknowledge();
        // The second and the third wait for their turns behind the first, and have not
        // left.
        Future<SenderResource> second = ask(sender, MEDIA, 20_000);
        awaitInLine(1);
        Future<SenderResource> third = ask(sender, SOUND, 20_000);
        awaitInLine(2);

        // The sender stops its video while the host still reads its playlists: the one
        // that waits for its resource ends, and those that wait for their turns end as
        // their turns come, without being asked.
        assertEquals(200, control.handle(request("POST /stop HTTP/1.1\r\n"
                + "X-Apple-Session-ID: s\r\n", new byte[0])).status());
        assertEquals(SenderRefusalException.Reason.VIDEO_OVER, refusal(first));
        assertEquals(SenderRefusalException.Reason.VIDEO_OVER, refusal(second));
        assertEquals(SenderRefusalException.Reason.VIDEO_OVER, refusal(third));
        assertEquals(SenderRefusalException.Reason.VIDEO_OVER,
                refusal(ask(sender, MASTER, 20_000)));
        assertEquals(0, receiver.playback().requestsInLine());
        assertFalse(log(), log().contains("Resource 2 asked"));

        // A video the host gives up: the same, and the one that replaces it is asked anew,
        // at once: the line of its sender is free.
        SenderResources next = play(MASTER);
        Future<SenderResource> waiting = ask(next, MASTER, 20_000);
        assertEquals(2L, asked(nextEvent()).get("FCUP_Response_RequestID"));
        acknowledge();
        Future<SenderResource> inLine = ask(next, MEDIA, 20_000);
        awaitInLine(1);
        host.listeners.get(1).onPlaybackStatus(PlaybackStatus.FAILED);
        assertEquals(SenderRefusalException.Reason.VIDEO_OVER, refusal(waiting));
        assertEquals(SenderRefusalException.Reason.VIDEO_OVER, refusal(inLine));
        SenderResources thirdVideo = play(MASTER);
        Future<SenderResource> replaced = ask(thirdVideo, MASTER, 20_000);
        // The numbers of the requests that left follow each other whatever the video; the
        // request names the video it is for, the third of this receiver.
        Map<String, Object> thirdAsked = nextEventOfType("unhandledURLRequest");
        assertEquals(3L, asked(thirdAsked).get("FCUP_Response_RequestID"));
        assertEquals(3L, thirdAsked.get("sessionID"));
        acknowledge();
        play("mlhls://localhost/b2/master.m3u8");
        assertEquals(SenderRefusalException.Reason.VIDEO_OVER, refusal(replaced));
        assertEquals(0, receiver.playback().requestsWaiting());
        assertEquals(0, receiver.playback().requestsInLine());
    }

    private static final String MEDIA = "mlhls://localhost/a1/media.m3u8";
    private static final String SOUND = "mlhls://localhost/a1/sound.m3u8";
    private static final byte[] PLAYLIST = "#EXTM3U\n".getBytes(StandardCharsets.UTF_8);

    /** Returns once {@code count} requests wait behind another for their turn. */
    private void awaitInLine(int count) throws InterruptedException {
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (receiver.playback().requestsInLine() != count) {
            assertTrue(receiver.playback().requestsInLine() + " in line, not " + count + "\n"
                    + log(), System.nanoTime() < deadline);
            Thread.sleep(2);
        }
    }

    /** The line of the log that starts with {@code start}; one is expected. */
    private synchronized String logLine(String start) {
        List<String> found = new ArrayList<>();
        for (String line : log) {
            if (line.startsWith(start)) found.add(line);
        }
        assertEquals(String.join("\n", log), 1, found.size());
        return found.get(0);
    }

    @Test public void ofTwoRequestsMadeTogetherTheSecondLeavesOnceTheFirstIsAnswered()
            throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        // A player reads the playlist of the picture and that of the sound at once.
        // When the two events leave within a millisecond, the sender can answer each
        // resource request one request late.
        Future<SenderResource> picture = ask(sender, MEDIA, 10_000);
        Future<SenderResource> sound = ask(sender, SOUND, 10_000);
        Map<String, Object> first = nextEvent();
        assertEquals(1L, asked(first).get("FCUP_Response_RequestID"));
        String firstAddress = (String) asked(first).get("FCUP_Response_URL");
        assertTrue(firstAddress, firstAddress.equals(MEDIA) || firstAddress.equals(SOUND));
        String secondAddress = firstAddress.equals(MEDIA) ? SOUND : MEDIA;
        acknowledge();

        // The sender owes the first: nothing of the second is written, however long.
        awaitInLine(1);
        Thread.sleep(250);
        assertEquals(log(), 0, senderIn.available());
        assertEquals(1, receiver.playback().requestsWaiting());
        assertEquals(1, receiver.playback().requestsInLine());
        assertFalse(log(), log().contains("Resource 2 asked"));
        assertFalse(picture.isDone() || sound.isDone());

        // The first is given: the second leaves, with the next number.
        assertEquals(200, give(answer(1L, firstAddress, 0, PLAYLIST)));
        Map<String, Object> second = nextEvent();
        assertEquals(2L, asked(second).get("FCUP_Response_RequestID"));
        assertEquals(secondAddress, asked(second).get("FCUP_Response_URL"));
        acknowledge();
        assertEquals(200, give(answer(2L, secondAddress, 0, PLAYLIST)));
        assertArrayEquals(PLAYLIST, picture.get(10, TimeUnit.SECONDS).data);
        assertArrayEquals(PLAYLIST, sound.get(10, TimeUnit.SECONDS).data);
        assertEquals(0, receiver.playback().requestsWaiting());
        assertEquals(0, receiver.playback().requestsInLine());

        // The log tells the wait of the one that waited, and of that one alone.
        assertEquals("Resource 1 asked from session (present): "
                + MediaAddress.start(firstAddress), logLine("Resource 1 asked"));
        String line = logLine("Resource 2 asked");
        String start = "Resource 2 asked from session (present): "
                + MediaAddress.start(secondAddress) + ", after ";
        assertTrue(line, line.startsWith(start) && line.endsWith(" ms in line"));
        long inLineMs = Long.parseLong(line.substring(start.length(),
                line.length() - " ms in line".length()));
        assertTrue(line, inLineMs >= 250 && inLineMs < 10_000);
    }

    @Test public void theRequestsThatWaitLeaveInTheOrderTheyCame() throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        String[] addresses = new String[5];
        List<Future<SenderResource>> asked = new ArrayList<>();
        for (int i = 0; i < addresses.length; i++) {
            addresses[i] = "mlhls://localhost/a1/" + i + ".m3u8";
            asked.add(ask(sender, addresses[i], 10_000));
            // Each has its place in the line before the next comes. The first has the turn
            // and none waits behind it, so the line counts none before it joins as after:
            // it has its place once its request has left.
            if (i == 0) {
                awaitLog("Resource 1 asked from session (present)");
            } else {
                awaitInLine(i);
            }
        }
        for (int i = 0; i < addresses.length; i++) {
            Map<String, Object> event = nextEvent();
            assertEquals((long) i + 1, asked(event).get("FCUP_Response_RequestID"));
            assertEquals(addresses[i], asked(event).get("FCUP_Response_URL"));
            acknowledge();
            assertEquals(addresses.length - 1 - i, receiver.playback().requestsInLine());
            byte[] data = addresses[i].getBytes(StandardCharsets.UTF_8);
            assertEquals(200, give(answer((long) i + 1, addresses[i], 0, data)));
            assertArrayEquals(data, asked.get(i).get(10, TimeUnit.SECONDS).data);
        }
    }

    @Test public void theWaitForAResourceIsCountedFromTheMomentItsRequestLeaves()
            throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        Future<SenderResource> first = ask(sender, MASTER, 20_000);
        nextEvent();
        acknowledge();
        // The second allows its sender a second and a half. It waits one second for its
        // turn, and its resource comes one second after its request left: two seconds
        // after the host asked, which is none of the sender's doing.
        long before = System.nanoTime();
        Future<SenderResource> second = ask(sender, MEDIA, 1_500);
        awaitInLine(1);
        sleepUntil(before, 1_000);
        assertEquals(200, give(answer(1L, MASTER, 0, PLAYLIST)));
        assertArrayEquals(PLAYLIST, first.get(10, TimeUnit.SECONDS).data);
        assertEquals(2L, asked(nextEvent()).get("FCUP_Response_RequestID"));
        acknowledge();
        sleepUntil(before, 2_000);
        assertFalse(log(), second.isDone());
        assertEquals(200, give(answer(2L, MEDIA, 0, PLAYLIST)));
        assertArrayEquals(PLAYLIST, second.get(10, TimeUnit.SECONDS).data);
        assertFalse(log(), log().contains("not given"));
    }

    private static void sleepUntil(long sinceNs, long afterMs) throws InterruptedException {
        long leftMs = afterMs - (System.nanoTime() - sinceNs) / 1_000_000L;
        if (leftMs > 0) Thread.sleep(leftMs);
    }

    @Test public void aRequestWhoseTurnDoesNotComeInTimeIsRefusedAsForASenderThatGivesNothing()
            throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        Future<SenderResource> first = ask(sender, MASTER, 20_000);
        nextEvent();
        acknowledge();
        long before = System.nanoTime();
        assertEquals(SenderRefusalException.Reason.TIMED_OUT,
                refusal(ask(sender, MEDIA, 300)));
        long waitedMs = (System.nanoTime() - before) / 1_000_000;
        assertTrue("waited " + waitedMs + " ms", waitedMs >= 300 && waitedMs < 5_000);
        assertTrue(log(), log().contains("Resource not asked from session (present): its sender gave "
                + "nothing of what was asked before it within 300 ms"));
        // It never left, and the first is still waited for.
        assertEquals(log(), 0, senderIn.available());
        assertEquals(0, receiver.playback().requestsInLine());
        assertEquals(1, receiver.playback().requestsWaiting());
        assertEquals(200, give(answer(1L, MASTER, 0, PLAYLIST)));
        assertArrayEquals(PLAYLIST, first.get(10, TimeUnit.SECONDS).data);
        // The number it would have had goes to the next that leaves.
        Future<SenderResource> next = ask(sender, SOUND, 10_000);
        assertEquals(2L, asked(nextEvent()).get("FCUP_Response_RequestID"));
        acknowledge();
        assertEquals(200, give(answer(2L, SOUND, 0, PLAYLIST)));
        assertArrayEquals(PLAYLIST, next.get(10, TimeUnit.SECONDS).data);
        assertEquals("Resource 2 asked from session (present): " + MediaAddress.start(SOUND),
                logLine("Resource 2 asked"));
    }

    @Test public void whateverEndsARequestGivesTheTurnToTheNext() throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        // The limit of its wait: the sender gave nothing for the first.
        Future<SenderResource> first = ask(sender, MASTER, 300);
        nextEvent();
        acknowledge();
        Future<SenderResource> second = ask(sender, MEDIA, 20_000);
        awaitInLine(1);
        assertEquals(2L, asked(nextEvent()).get("FCUP_Response_RequestID"));
        assertEquals(SenderRefusalException.Reason.TIMED_OUT, refusal(first));

        // A refusal: the sender answers the event of the second with an error.
        Future<SenderResource> third = ask(sender, SOUND, 20_000);
        awaitInLine(1);
        fromSender.write("HTTP/1.1 503 Busy\r\nContent-Length: 0\r\n\r\n"
                .getBytes(StandardCharsets.ISO_8859_1));
        assertEquals(3L, asked(nextEvent()).get("FCUP_Response_RequestID"));
        assertEquals(SenderRefusalException.Reason.REFUSED, refusal(second));
        acknowledge();

        // The loss of its channel: the connection is cut, the sender has no other. The
        // one that waited has its turn and finds nobody to ask.
        Future<SenderResource> fourth = ask(sender, MASTER, 20_000);
        awaitInLine(1);
        fromSender.breakNow();
        assertEquals(SenderRefusalException.Reason.CHANNEL_CLOSED, refusal(third));
        assertEquals(SenderRefusalException.Reason.NO_CHANNEL, refusal(fourth));
        assertEquals(0, receiver.playback().requestsWaiting());
        assertEquals(0, receiver.playback().requestsInLine());
        assertFalse(log(), log().contains("Resource 4 asked"));
    }

    /**
     * The connection a sender gives a resource on, as the receiver has it: what the sender
     * wrote is there to be read, and what the receiver writes stops at a gate until the
     * test lets it through, or breaks the connection there. The sender keeps it open and
     * says nothing more on it, as a real one does between two requests.
     */
    private final class GatedSocket extends Socket {
        private final InputStream fromSender;
        private final CountDownLatch closed = new CountDownLatch(1);
        /** Counted down when the receiver comes to write. */
        final CountDownLatch writing = new CountDownLatch(1);
        private final CountDownLatch gate = new CountDownLatch(1);
        private volatile boolean broken;
        private final ByteArrayOutputStream written = new ByteArrayOutputStream();
        private final OutputStream toSender = new OutputStream() {
            @Override public void write(int value) throws IOException {
                write(new byte[] {(byte) value}, 0, 1);
            }

            @Override public void write(byte[] bytes, int from, int count) throws IOException {
                writing.countDown();
                try {
                    gate.await();
                } catch (InterruptedException over) {
                    throw new java.io.InterruptedIOException();
                }
                if (broken) throw new IOException("Broken pipe");
                synchronized (written) {
                    written.write(bytes, from, count);
                }
            }
        };

        /** The sender wrote {@code action} in a {@code POST /action} of session {@code s}. */
        GatedSocket(Map<String, Object> action) throws Exception {
            byte[] body = BplistCodec.write(action, 8 << 20);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            bytes.write(("POST /action HTTP/1.1\r\nX-Apple-Session-ID: s\r\nContent-Type: "
                    + "application/x-apple-binary-plist\r\nContent-Length: " + body.length
                    + "\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
            bytes.write(body);
            ByteArrayInputStream request = new ByteArrayInputStream(bytes.toByteArray());
            fromSender = new InputStream() {
                @Override public int read() throws IOException {
                    byte[] one = new byte[1];
                    return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
                }

                @Override public int read(byte[] into, int from, int count)
                        throws IOException {
                    if (request.available() > 0) return request.read(into, from, count);
                    try {
                        closed.await();
                    } catch (InterruptedException over) {
                        throw new java.io.InterruptedIOException();
                    }
                    return -1;
                }
            };
            gated.add(this);
        }

        @Override public void close() throws IOException {
            closed.countDown();
            gate.countDown();
            super.close();
        }

        void letThrough() { gate.countDown(); }

        void breakAtTheGate() {
            broken = true;
            gate.countDown();
        }

        /** What reached the sender so far. */
        String written() {
            synchronized (written) {
                return new String(written.toByteArray(), StandardCharsets.ISO_8859_1);
            }
        }

        @Override public InputStream getInputStream() { return fromSender; }
        @Override public OutputStream getOutputStream() { return toSender; }
        @Override public InetAddress getInetAddress() { return InetAddress.getLoopbackAddress(); }
        @Override public void setTcpNoDelay(boolean on) {}
        @Override public void setKeepAlive(boolean on) {}
        @Override public void setSoTimeout(int timeout) {}
    }

    @Test public void theNextRequestLeavesOnlyOnceTheAnswerToWhatTheSenderGaveIsWritten()
            throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        Future<SenderResource> first = ask(sender, MEDIA, 10_000);
        assertEquals(1L, asked(nextEvent()).get("FCUP_Response_RequestID"));
        acknowledge();
        Future<SenderResource> second = ask(sender, SOUND, 10_000);
        awaitInLine(1);

        // The sender gives the first on a connection of its own, and the answer to that
        // request is slow to leave. The resource does not wait for it: its host has it.
        GatedSocket giving = new GatedSocket(answer(1L, MEDIA, 0, PLAYLIST));
        new ControlConnection(receiver, giving).start();
        assertArrayEquals(PLAYLIST, first.get(10, TimeUnit.SECONDS).data);
        assertTrue(giving.writing.await(10, TimeUnit.SECONDS));
        // A player that asks for the next only when it has the first: it finds nobody in
        // the line, and waits behind the answer all the same.
        Future<SenderResource> third = ask(sender, MASTER, 10_000);
        awaitInLine(1);

        // The sender still waits for its answer: nothing more is asked of it, however long.
        Thread.sleep(250);
        assertEquals(log(), 0, senderIn.available());
        assertEquals("", giving.written());
        assertFalse(log(), log().contains("Resource 2 asked"));
        assertEquals(0, receiver.playback().requestsWaiting());
        assertFalse(second.isDone() || third.isDone());

        // The answer is written: the next request leaves behind it.
        giving.letThrough();
        Map<String, Object> next = nextEvent();
        assertTrue(giving.written(), giving.written().startsWith("HTTP/1.1 200 OK\r\n"));
        assertEquals(2L, asked(next).get("FCUP_Response_RequestID"));
        assertEquals(SOUND, asked(next).get("FCUP_Response_URL"));
        acknowledge();
        assertEquals(200, give(answer(2L, SOUND, 0, PLAYLIST)));
        assertArrayEquals(PLAYLIST, second.get(10, TimeUnit.SECONDS).data);
        assertEquals(3L, asked(nextEvent()).get("FCUP_Response_RequestID"));
        acknowledge();
        assertEquals(200, give(answer(3L, MASTER, 0, PLAYLIST)));
        assertArrayEquals(PLAYLIST, third.get(10, TimeUnit.SECONDS).data);

        // The log tells that wait with the request, as any other for a turn.
        String line = logLine("Resource 2 asked");
        String start = "Resource 2 asked from session (present): "
                + MediaAddress.start(SOUND) + ", after ";
        assertTrue(line, line.startsWith(start) && line.endsWith(" ms in line"));
        long inLineMs = Long.parseLong(line.substring(start.length(),
                line.length() - " ms in line".length()));
        assertTrue(line, inLineMs >= 250 && inLineMs < 10_000);
        assertFalse(log(), log().contains("was not written within"));
    }

    @Test public void anAnswerThatWillNeverBeWrittenKeepsNoRequestBack() throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        Future<SenderResource> first = ask(sender, MEDIA, 10_000);
        nextEvent();
        acknowledge();
        Future<SenderResource> second = ask(sender, SOUND, 10_000);
        awaitInLine(1);
        GatedSocket giving = new GatedSocket(answer(1L, MEDIA, 0, PLAYLIST));
        new ControlConnection(receiver, giving).start();
        assertArrayEquals(PLAYLIST, first.get(10, TimeUnit.SECONDS).data);
        assertTrue(giving.writing.await(10, TimeUnit.SECONDS));

        // The connection the resource came on is cut before its answer left: the sender
        // is on its channel still, and is asked for the next without the wait of an
        // answer that is slow.
        long before = System.nanoTime();
        giving.breakAtTheGate();
        assertEquals(2L, asked(nextEvent()).get("FCUP_Response_RequestID"));
        long waitedMs = (System.nanoTime() - before) / 1_000_000;
        assertTrue("waited " + waitedMs + " ms", waitedMs < SenderTurns.ANSWERED_WITHIN_MS);
        acknowledge();
        assertEquals(200, give(answer(2L, SOUND, 0, PLAYLIST)));
        assertArrayEquals(PLAYLIST, second.get(10, TimeUnit.SECONDS).data);
        assertEquals("", giving.written());
        assertFalse(log(), log().contains("was not written within"));
    }

    @Test public void anAnswerThatIsNotWrittenKeepsTheNextRequestBackNoLongerThanItsLimit()
            throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        Future<SenderResource> first = ask(sender, MEDIA, 10_000);
        nextEvent();
        acknowledge();
        Future<SenderResource> second = ask(sender, SOUND, 10_000);
        awaitInLine(1);
        // The sender reads nothing of the connection it gave the resource on.
        GatedSocket giving = new GatedSocket(answer(1L, MEDIA, 0, PLAYLIST));
        long before = System.nanoTime();
        new ControlConnection(receiver, giving).start();
        assertArrayEquals(PLAYLIST, first.get(10, TimeUnit.SECONDS).data);
        assertEquals(2L, asked(nextEvent()).get("FCUP_Response_RequestID"));
        long waitedMs = (System.nanoTime() - before) / 1_000_000;
        assertTrue("waited " + waitedMs + " ms",
                waitedMs >= SenderTurns.ANSWERED_WITHIN_MS && waitedMs < 8_000);
        assertEquals("", giving.written());
        assertTrue(log(), log().contains("An answer to session (present) was not written within "
                + SenderTurns.ANSWERED_WITHIN_MS + " ms: the next request waits for it no "
                + "longer"));
        acknowledge();
        // The answer that leaves at last changes nothing.
        giving.letThrough();
        assertEquals(200, give(answer(2L, SOUND, 0, PLAYLIST)));
        assertArrayEquals(PLAYLIST, second.get(10, TimeUnit.SECONDS).data);
        assertEquals(0, receiver.playback().requestsInLine());
    }

    @Test public void anActionThatGivesNoResourceKeepsNoRequestBack() throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        // Read, and its answer not written yet: it gave nothing, and nothing waits for it.
        assertEquals(200, control.handle(request("POST /action HTTP/1.1\r\n"
                + "X-Apple-Session-ID: s\r\n", BplistCodec.write(Map.of("type", "other"))))
                .status());
        long before = System.nanoTime();
        Future<SenderResource> asked = ask(sender, MASTER, 10_000);
        assertEquals(1L, asked(nextEvent()).get("FCUP_Response_RequestID"));
        long waitedMs = (System.nanoTime() - before) / 1_000_000;
        assertTrue("waited " + waitedMs + " ms", waitedMs < SenderTurns.ANSWERED_WITHIN_MS);
        acknowledge();
        assertEquals(200, give(answer(1L, MASTER, 0, PLAYLIST)));
        assertArrayEquals(PLAYLIST, asked.get(10, TimeUnit.SECONDS).data);
        assertEquals("Resource 1 asked from session (present): " + MediaAddress.start(MASTER),
                logLine("Resource 1 asked"));
        assertFalse(log(), log().contains("was not written within"));
    }

    /** Skips the events that tell the state of a video; each is answered as a sender does. */
    private Map<String, Object> nextEventOfType(String type) throws Exception {
        while (true) {
            Map<String, Object> event = nextEvent();
            if (type.equals(event.get("type"))) return event;
            acknowledge();
        }
    }

    @Test public void theChannelThatClosesEndsTheWaitOfWhatItCarried() throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        Future<SenderResource> asked = ask(sender, MASTER, 20_000);
        nextEvent();
        // The sender goes away without a word for the request. The wait ends at once,
        // long before its limit; a sender that closes its last channel itself also takes
        // its video back, and the host hears whichever of the two is told first: the end
        // of the channel as a rule, the end of the video when the writer of the channel,
        // which may be the one that tells its end, comes after its connection.
        fromSender.end();
        SenderRefusalException.Reason reason = refusal(asked);
        assertTrue("refused for " + reason, reason == SenderRefusalException.Reason.CHANNEL_CLOSED
                || reason == SenderRefusalException.Reason.VIDEO_OVER);
        assertEquals(0, receiver.playback().requestsWaiting());
        serving.join();
        // A sender that closes its channel itself takes its video back: it is over.
        assertEquals(SenderRefusalException.Reason.VIDEO_OVER,
                refusal(ask(sender, MASTER, 20_000)));
    }

    @Test public void aChannelThatBreaksAfterTheRequestWasAcknowledgedEndsTheWaitToo()
            throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        Future<SenderResource> asked = ask(sender, MASTER, 20_000);
        nextEvent();
        // The sender says it got the request: from here on nothing of the channel waits
        // for it. Then the connection is cut: an error, not the end a sender puts to it.
        fromSender.write(OK);
        long before = System.nanoTime();
        fromSender.breakNow();
        assertEquals(SenderRefusalException.Reason.CHANNEL_CLOSED, refusal(asked));
        long waitedMs = (System.nanoTime() - before) / 1_000_000;
        assertTrue("waited " + waitedMs + " ms", waitedMs < 5_000);
        assertEquals(0, receiver.playback().requestsWaiting());
        assertTrue(log(), log().contains("Event channel ended: Connection reset"));
        // The video itself is not stopped for a channel that broke: only its sender, or
        // its host that can read no more of it, ends it.
        assertNotNull(receiver.playback().state("s"));
        assertEquals(SenderRefusalException.Reason.NO_CHANNEL,
                refusal(ask(sender, MASTER, 20_000)));
    }

    @Test public void theLastChannelOfASenderEndsTheWaitWhateverChannelTheRequestLeftOn()
            throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        Future<SenderResource> asked = ask(sender, MASTER, 20_000);
        nextEvent();
        acknowledge();
        // The sender turns another connection around for its events: the wait goes on.
        SenderEnd second = new SenderEnd(reverse("event"));
        assertEquals(1, receiver.playback().requestsWaiting());
        // Then that one is cut, and the sender has no other. The request left on the
        // first: it was waited for until its limit, twenty seconds here, nothing tying
        // it to the channel that was left.
        long before = System.nanoTime();
        second.out.breakNow();
        assertEquals(SenderRefusalException.Reason.CHANNEL_CLOSED, refusal(asked));
        long waitedMs = (System.nanoTime() - before) / 1_000_000;
        assertTrue("waited " + waitedMs + " ms", waitedMs < 5_000);
        assertEquals(0, receiver.playback().requestsWaiting());
    }

    @Test public void aRequestAskedAfterASenderWasSeenWithoutAChannelIsNotRefusedForIt()
            throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        byte[] playlist = "#EXTM3U\n".getBytes(StandardCharsets.UTF_8);
        SenderRequests requests = requestsOf(receiver.playback());
        Future<Integer> given;
        SenderResource resource;
        // Whoever refuses the requests of a sender needs their monitor, and this thread
        // has it: the end of the channel stops just before it refuses anything.
        synchronized (requests) {
            // The only channel of the sender breaks, and the receiver sees its session
            // without a channel.
            fromSender.breakNow();
            awaitLog("Channel of session (present) (event) closed");
            awaitBlocked(serving);
            // Before anything is refused for it, the sender turns another connection
            // around and is asked on it for a resource: by this thread, which the monitor
            // lets through, and which gives it up as it waits for the resource.
            SenderEnd second = new SenderEnd(reverse("event"));
            given = asking.submit(() -> {
                // Once the end of the first channel is dealt with, whatever it refused.
                serving.join();
                assertEquals(1L, asked(second.nextEvent()).get("FCUP_Response_RequestID"));
                second.acknowledge();
                return give(answer(1L, MASTER, 0, playlist));
            });
            // Before this the request was refused here, "the channel of its sender
            // closed", its sender there on the channel it had just been asked on: the
            // channel that ended had never carried it.
            resource = sender.fetch(MASTER, 10_000);
        }
        assertArrayEquals(playlist, resource.data);
        assertEquals(200, (int) given.get(10, TimeUnit.SECONDS));
        assertFalse(log(), log().contains("not given"));
        assertEquals(0, receiver.playback().requestsWaiting());
    }

    /** The requests of {@code playback}: a test holds their monitor to stop who needs it. */
    private static SenderRequests requestsOf(MediaPlayback playback) throws Exception {
        java.lang.reflect.Field requests = MediaPlayback.class.getDeclaredField("requests");
        requests.setAccessible(true);
        return (SenderRequests) requests.get(playback);
    }

    /** Returns once {@code thread} waits for a monitor another thread has. */
    private static void awaitBlocked(Thread thread) throws InterruptedException {
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (thread.getState() != Thread.State.BLOCKED) {
            assertTrue(thread.getName() + " is " + thread.getState() + ", not stopped at a "
                    + "monitor", System.nanoTime() < deadline);
            Thread.sleep(2);
        }
    }

    @Test public void aSenderThatOpensItsChannelAgainIsStillWaitedFor() throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        Future<SenderResource> asked = ask(sender, MASTER, 10_000);
        nextEvent();
        // The sender says it got the request, and the receiver has read that: from here
        // on nothing of the channel waits for it.
        acknowledge();
        // The sender turns another connection around for its events: the first is hung
        // up, and the sender is there as much as before.
        ReverseChannel second = reverse("event");
        assertTrue(log(), log().contains("Channel of session (present) (event) hung up: its sender "
                + "opened another"));
        // The wait did not end with the channel that was replaced, and the request the
        // sender said it got is not written a second time.
        assertEquals(log(), 1, receiver.playback().requestsWaiting());
        assertFalse(log(), log().contains("asked again"));
        byte[] playlist = "#EXTM3U\n".getBytes(StandardCharsets.UTF_8);
        assertEquals(200, give(answer(1L, MASTER, 200, playlist)));
        assertArrayEquals(playlist, asked.get(10, TimeUnit.SECONDS).data);
        second.close();
    }

    @Test public void aResourceThatComesBeforeTheAnswerToItsRequestIsTaken() throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        Future<SenderResource> asked = ask(sender, MASTER, 10_000);
        nextEvent();
        // The answer to the event and the resource come on two connections, and nothing
        // says which is read first: here the resource.
        byte[] playlist = "#EXTM3U\n".getBytes(StandardCharsets.UTF_8);
        assertEquals(200, give(answer(1L, MASTER, 0, playlist)));
        assertArrayEquals(playlist, asked.get(10, TimeUnit.SECONDS).data);
        acknowledge();
        assertEquals(0, receiver.playback().requestsWaiting());
        assertFalse(log(), log().contains("not given"));
    }

    @Test public void aRequestNotAnsweredWhenItsChannelIsReplacedIsAskedAgainOnTheOther()
            throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        Future<SenderResource> asked = ask(sender, MASTER, 20_000);
        Map<String, Object> first = nextEvent();
        // The event left, and the sender has not answered it when it turns another
        // connection around for its events: the first channel is hung up with the event
        // unanswered. The sender is there as much as before, and nothing says it got the
        // event. Before this the resource was refused there, "the channel of its sender
        // closed", and the video stopped.
        ReverseChannel replacing = reverse("event");
        assertEquals(log(), 1, receiver.playback().requestsWaiting());
        // The same event is written on the channel that replaces the first.
        SenderEnd second = new SenderEnd(replacing);
        assertEquals(first, second.nextEvent());
        assertEquals(1L, asked(first).get("FCUP_Response_RequestID"));
        second.acknowledge();
        // The end of a channel is told by whichever of its threads comes to it first, its
        // writer among them: the line may be written after the event was read here.
        awaitLog("Resource 1 asked again from session (present): the channel of its request ended "
                + "before its sender answered it");

        // A sender that got the event both times answers it twice: the first answer gives
        // the resource, the second is accepted and finds nobody.
        byte[] playlist = "#EXTM3U\n".getBytes(StandardCharsets.UTF_8);
        assertEquals(200, give(answer(1L, MASTER, 0, playlist)));
        assertArrayEquals(playlist, asked.get(10, TimeUnit.SECONDS).data);
        assertEquals(200, give(answer(1L, MASTER, 0, playlist)));
        assertTrue(log(), log().contains("Resource answer 1 finds nobody waiting"));
        assertEquals(0, receiver.playback().requestsWaiting());
    }

    private static final byte[] BAD_REQUEST =
            "HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\n\r\n".getBytes(
                    StandardCharsets.ISO_8859_1);

    /**
     * A request is asked, its event leaves unanswered, the sender turns another connection
     * around and the same event is written on it, which the sender answers with an error.
     * Returns the wait for the resource, and leaves that other channel in {@link #others}.
     */
    private Future<SenderResource> askedAgainAndRefusedThere(SenderResources sender)
            throws Exception {
        Future<SenderResource> asked = ask(sender, MASTER, 20_000);
        Map<String, Object> first = nextEvent();
        SenderEnd second = new SenderEnd(reverse("event"));
        assertEquals(first, second.nextEvent());
        second.out.write(BAD_REQUEST);
        second.out.awaitRead();
        return asked;
    }

    @Test public void aSenderThatRefusesARequestWrittenAgainIsStillWaitedForItsResource()
            throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        // A sender that got the event the first time, on the channel it then replaced,
        // may refuse the copy for a request it has already, and give the resource for the
        // first. Nothing tells that error from the refusal of a sender that never got the
        // first, so it refuses nothing. Before this the request was refused, "its sender
        // answered the request with 400", and the resource given next found nobody.
        Future<SenderResource> asked = askedAgainAndRefusedThere(sender);
        assertTrue(log(), log().contains("Resource 1: its sender answered with 400 a request "
                + "written 2 times, of which it may have got an earlier one: still waited "
                + "for"));
        assertFalse(log(), log().contains("not given"));
        assertEquals(log(), 1, receiver.playback().requestsWaiting());
        assertFalse(asked.isDone());
        byte[] playlist = "#EXTM3U\n".getBytes(StandardCharsets.UTF_8);
        assertEquals(200, give(answer(1L, MASTER, 0, playlist)));
        assertArrayEquals(playlist, asked.get(10, TimeUnit.SECONDS).data);
        assertEquals(0, receiver.playback().requestsWaiting());
    }

    @Test public void aRequestWrittenAgainAndRefusedThereStillEndsWithTheLastChannel()
            throws Exception {
        openChannel();
        SenderResources sender = play(MASTER);
        Future<SenderResource> asked = askedAgainAndRefusedThere(sender);
        assertEquals(log(), 1, receiver.playback().requestsWaiting());
        // A sender that gives nothing after that error is waited for as any other: until
        // the limit of the wait, or until its last channel ends, which is here.
        long before = System.nanoTime();
        others.get(0).out.breakNow();
        assertEquals(SenderRefusalException.Reason.CHANNEL_CLOSED, refusal(asked));
        long waitedMs = (System.nanoTime() - before) / 1_000_000;
        assertTrue("waited " + waitedMs + " ms", waitedMs < 5_000);
        assertEquals(0, receiver.playback().requestsWaiting());
    }

    @Test public void aRequestThatHadNotLeftWhenItsChannelIsReplacedLeavesOnTheOther()
            throws Exception {
        // The connection of the channel has not come to serve it: what is asked on it
        // waits to be written.
        reverse("event");
        SenderResources sender = play(MASTER);
        Future<SenderResource> asked = ask(sender, MASTER, 20_000);
        awaitLog("Resource 1 asked from session (present)");
        // The sender turns another connection around: the first channel is hung up with
        // the event still to be written.
        ReverseChannel replacing = reverse("event");
        assertEquals(log(), 1, receiver.playback().requestsWaiting());
        SenderEnd second = new SenderEnd(replacing);
        Map<String, Object> event = second.nextEvent();
        assertEquals("unhandledURLRequest", event.get("type"));
        assertEquals(1L, asked(event).get("FCUP_Response_RequestID"));
        assertEquals(MASTER, asked(event).get("FCUP_Response_URL"));
        second.acknowledge();
        byte[] playlist = "#EXTM3U\n".getBytes(StandardCharsets.UTF_8);
        assertEquals(200, give(answer(1L, MASTER, 0, playlist)));
        assertArrayEquals(playlist, asked.get(10, TimeUnit.SECONDS).data);
    }

    @Test public void aRequestNotAnsweredWhenItsChannelIsCutIsAskedAgainOnAnotherOfItsSender()
            throws Exception {
        openChannel();
        // The sender has a second channel, for the photos of a slide show.
        SenderEnd slides = new SenderEnd(reverse("slideshow"));
        SenderResources sender = play(MASTER);
        Future<SenderResource> asked = ask(sender, MASTER, 20_000);
        Map<String, Object> first = nextEvent();
        // The connection of the channel of events is cut, its event unanswered. The
        // channel is still among those of its session when it ends: it is not the other
        // channel its sender has.
        fromSender.breakNow();
        serving.join();
        assertEquals(log(), 1, receiver.playback().requestsWaiting());
        assertEquals(first, slides.nextEvent());
        slides.acknowledge();
        byte[] playlist = "#EXTM3U\n".getBytes(StandardCharsets.UTF_8);
        assertEquals(200, give(answer(1L, MASTER, 0, playlist)));
        assertArrayEquals(playlist, asked.get(10, TimeUnit.SECONDS).data);
    }

    @Test public void aRequestIsWrittenThreeTimesAtTheMostAndStillWaitedFor() throws Exception {
        // No connection comes to serve its channel before the sender turns the next one
        // around: each channel is hung up with the event still to be written.
        reverse("event");
        SenderResources sender = play(MASTER);
        Future<SenderResource> asked = ask(sender, MASTER, 20_000);
        awaitLog("Resource 1 asked from session (present)");
        reverse("event");
        reverse("event");
        assertEquals(log(), 2, count(log(), "Resource 1 asked again from session (present)"));
        ReverseChannel last = reverse("event");
        assertEquals(log(), 2, count(log(), "Resource 1 asked again from session (present)"));
        assertTrue(log(), log().contains("Resource 1 is not asked again: its request was "
                + "written 3 times and never answered"));
        assertEquals(3, SenderRequests.MOST_TIMES_ASKED);
        assertEquals(log(), 1, receiver.playback().requestsWaiting());

        // Nothing of the request is on the last channel: the first event it carries is
        // the state told next.
        SenderEnd end = new SenderEnd(last);
        host.listeners.get(0).onPlaybackStatus(PlaybackStatus.LOADING);
        assertEquals("loading", end.nextEvent().get("state"));
        end.acknowledge();
        // The wait goes on for an answer to one of the three.
        byte[] playlist = "#EXTM3U\n".getBytes(StandardCharsets.UTF_8);
        assertEquals(200, give(answer(1L, MASTER, 0, playlist)));
        assertArrayEquals(playlist, asked.get(10, TimeUnit.SECONDS).data);
    }

    @Test public void aRequestThatCannotBeAskedAgainIsWaitedForAsLongAsItsSenderHasAChannel()
            throws Exception {
        openChannel();
        // The other channel of the sender is over, and still among those of its session:
        // its connection has not said so yet.
        ReverseChannel over = reverse("slideshow");
        over.close();
        SenderResources sender = play(MASTER);
        Future<SenderResource> asked = ask(sender, MASTER, 20_000);
        nextEvent();
        fromSender.breakNow();
        serving.join();
        // The writer of the channel may be the one that tells its end, after its
        // connection is over: the request has met its end once this is written.
        awaitLog("Resource 1 not asked again: the other channel of session (present) is closed or "
                + "full");
        assertEquals(log(), 1, receiver.playback().requestsWaiting());
        // The wait ends with the last channel of the sender, as every other.
        receiver.playback().channelClosed(over);
        assertEquals(SenderRefusalException.Reason.CHANNEL_CLOSED, refusal(asked));
        assertEquals(0, receiver.playback().requestsWaiting());
    }

    @Test public void aRequestWhoseChannelEndedAsItCameToBeAskedLeavesOnAnotherOfItsSender()
            throws Exception {
        openChannel();
        SenderEnd slides = new SenderEnd(reverse("slideshow"));
        SenderResources sender = play(MASTER);
        // The channel of events is over, and still the one a request finds: its
        // connection has not said so yet. So is, for a request that found it a moment
        // before, a channel hung up for another its sender turns around. Before this the
        // request was refused, "closed or full", with its sender there on the other.
        channel.close();
        Future<SenderResource> asked = ask(sender, MASTER, 20_000);
        awaitLog("Resource 1 asked from session (present)");
        Map<String, Object> event = slides.nextEvent();
        assertEquals("unhandledURLRequest", event.get("type"));
        assertEquals(1L, asked(event).get("FCUP_Response_RequestID"));
        slides.acknowledge();
        // It left once, and is one request.
        assertFalse(log(), log().contains("asked again"));
        byte[] playlist = "#EXTM3U\n".getBytes(StandardCharsets.UTF_8);
        assertEquals(200, give(answer(1L, MASTER, 0, playlist)));
        assertArrayEquals(playlist, asked.get(10, TimeUnit.SECONDS).data);

        // With no channel left that can carry it, the request is refused at once.
        slides.channel.close();
        assertEquals(SenderRefusalException.Reason.NOT_SENT,
                refusal(ask(sender, MASTER, 20_000)));
        assertEquals(0, receiver.playback().requestsWaiting());
        assertTrue(log(), log().contains("Resource not asked: no channel of session (present) can "
                + "carry its request, closed or full"));
    }

    private void awaitLog(String text) throws InterruptedException {
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (!log().contains(text)) {
            assertTrue(text + " missing from\n" + log(), System.nanoTime() < deadline);
            Thread.sleep(2);
        }
    }

    @Test public void withoutAChannelNothingIsAskedAndNothingWaits() throws Exception {
        SenderResources sender = play(MASTER);
        long before = System.nanoTime();
        assertEquals(SenderRefusalException.Reason.NO_CHANNEL,
                refusal(ask(sender, MASTER, 20_000)));
        assertTrue((System.nanoTime() - before) / 1_000_000 < 5_000);
        // Nor for what is no address at all.
        assertEquals(SenderRefusalException.Reason.BAD_ADDRESS,
                refusal(ask(sender, "../master.m3u8", 20_000)));
    }

    @Test public void aHostThatReadsNothingThroughItsSenderNeverGetsSuchAnAddress()
            throws Exception {
        host.throughSender = false;
        assertEquals(400, control.handle(request("POST /play HTTP/1.1\r\n"
                + "X-Apple-Session-ID: s\r\n", BplistCodec.write(Map.of(
                        "Content-Location", MASTER)))).status());
        assertEquals(List.of(), host.requests);
        assertTrue(log(), log().contains("Play refused: an address with another scheme"));

        // And one that says it does, without the method that does it: the video fails
        // before its address reaches a player.
        List<String> calls = new ArrayList<>();
        PlaybackSink forgetful = new PlaybackSink() {
            @Override public boolean playsThroughSender() { return true; }
            @Override public void onPlay(PlaybackRequest request, PlaybackListener listener) {
                calls.add("play " + request.location);
            }
            @Override public void onSeek(double positionSeconds) {}
            @Override public void onRate(double rate) {}
            @Override public void onMuted(boolean muted) {}
            @Override public void onStop() {}
            @Override public PlaybackState playbackState() { return PlaybackState.NOT_READY; }
            @Override public void onPhoto(Photo photo) {}
            @Override public void onPhotoCleared() {}
        };
        forgetful.onPlay(new PlaybackRequest(MASTER, 0, 0, 1, Map.of()),
                status -> calls.add(status.name()), null);
        forgetful.onPlay(new PlaybackRequest("http://media.example/a.mp4", 0, 0, 1, Map.of()),
                status -> calls.add(status.name()), null);
        assertEquals(List.of("FAILED", "play http://media.example/a.mp4"), calls);
    }

    @Test public void whatNoSenderIsKnownToGiveIsRefusedAtOnceByAHostThatAsksItsSender()
            throws Exception {
        openChannel();
        // Measured before this: accepted, then asked from a sender that knows nothing of
        // it, the screen of the video black for the ten seconds of the wait.
        for (String address : new String[] {"http://localhost:8662/clip.mp4",
                "http://127.0.0.1/clip.m3u8", "https://[::1]/x", "rtsp://10.0.0.1/live",
                "file://nas/films/a.mp4", "content://media/external/video/1"}) {
            assertEquals(address, 400, control.handle(request("POST /play HTTP/1.1\r\n"
                    + "X-Apple-Session-ID: s\r\n", BplistCodec.write(Map.of(
                            "Content-Location", address)))).status());
        }
        assertEquals(List.of(), host.requests);
        assertEquals(0, receiver.playback().requestsWaiting());
        assertTrue(log(), log().contains("Play refused: http address of the receiver itself"));
        assertTrue(log(), log().contains("Play refused: scheme \"rtsp\""));
        // Nor does the host ask its sender for one, should a playlist name it.
        SenderResources sender = play(MASTER);
        assertEquals(SenderRefusalException.Reason.BAD_ADDRESS,
                refusal(ask(sender, "http://localhost:8662/clip-000.ts", 20_000)));
        assertEquals(SenderRefusalException.Reason.BAD_ADDRESS,
                refusal(ask(sender, "rtsp://10.0.0.1/live", 20_000)));
    }

    @Test public void theOtherActionsAreStillReadInBothForms() throws Exception {
        openChannel();
        play("http://media.example/film.mp4");
        Map<String, Object> remove = Map.of("type", "playlistRemove",
                "params", Map.of("item", Map.of("uuid", "none-given")));
        assertEquals(200, control.handle(request("POST /action HTTP/1.1\r\n"
                + "X-Apple-Session-ID: s\r\n", XmlPlist.write(remove))).status());
        assertEquals(200, control.handle(request("POST /action HTTP/1.1\r\n"
                + "X-Apple-Session-ID: s\r\n", "neither".getBytes(StandardCharsets.UTF_8)))
                .status());
        assertTrue(log(), log().contains("Session (present) removed its video"));
        assertNull(receiver.playback().state("s"));
    }

    private static HttpRequest request(String head, byte[] body) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bytes.write((head + "Content-Length: " + body.length + "\r\n\r\n")
                .getBytes(StandardCharsets.ISO_8859_1));
        bytes.write(body);
        return new HttpRequestReader(new ByteArrayInputStream(bytes.toByteArray()), 32 << 20)
                .read();
    }

    /** A host that plays through the sender, and keeps what it is given. */
    private static final class Host implements PlaybackSink {
        final List<PlaybackRequest> requests = new ArrayList<>();
        final List<PlaybackListener> listeners = new ArrayList<>();
        final List<SenderResources> senders = new ArrayList<>();
        boolean throughSender = true;

        @Override public boolean playsThroughSender() { return throughSender; }

        @Override public void onPlay(PlaybackRequest request, PlaybackListener listener,
                SenderResources sender) {
            requests.add(request);
            listeners.add(listener);
            senders.add(sender);
        }

        @Override public void onPlay(PlaybackRequest request, PlaybackListener listener) {
            throw new AssertionError("the receiver calls the form with the sender");
        }
        @Override public void onSeek(double positionSeconds) {}
        @Override public void onRate(double rate) {}
        @Override public void onMuted(boolean muted) {}
        @Override public void onStop() {}
        @Override public PlaybackState playbackState() { return PlaybackState.NOT_READY; }
        @Override public void onPhoto(Photo photo) {}
        @Override public void onPhotoCleared() {}
    }

    private static final class NoMirror implements MediaSink {
        @Override public void onSessionOpened(SessionInfo session) {}
        @Override public void onVideoFormat(VideoFormat format) {}
        @Override public void onVideoFrame(VideoFrame frame) {}
        @Override public void onVideoClosed() {}
        @Override public void onAudioFormat(AudioFormat format) {}
        @Override public void onAudioFrame(AudioFrame frame) {}
        @Override public void onAudioFlush() {}
        @Override public void onAudioClosed() {}
        @Override public void onVolume(double decibels) {}
        @Override public void onSessionClosed(SessionInfo session) {}
    }
}
