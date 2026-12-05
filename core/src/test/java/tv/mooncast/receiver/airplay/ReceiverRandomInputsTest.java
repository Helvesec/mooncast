package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;

import java.io.IOException;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.zip.CRC32;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import tv.mooncast.receiver.RandomInputs;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.BplistException;
import tv.mooncast.receiver.protocol.XmlPlist;

/**
 * A whole receiver fed at random by its ports, as the study of hostile requests fed it
 * once from outside this repository: heads of requests that are malformed, every request
 * with bodies that are not its own, lists of the right names and the wrong types,
 * sessions whose streams, clock and sound carry anything, channels that answer anything.
 * Whatever came, no thread of the receiver may fail: neither a fault that leaves a thread,
 * nor one that the receiver contained and wrote to its log, and it must serve the next
 * request. See {@link RandomInputs} for the seeds and for the long set.
 */
public final class ReceiverRandomInputsTest {
    private static final String PLIST = "Content-Type: application/x-apple-binary-plist\r\n";
    private static final byte[] NOTHING = new byte[0];

    /** How much of each kind one seed sends: the short set, and the long one. */
    private static final int BODIES = RandomInputs.LONG ? 97 : 10;
    private static final int LISTS = RandomInputs.LONG ? 6_000 : 500;
    private static final int SESSIONS = RandomInputs.LONG ? 40 : 3;
    private static final int SLIDE_SHOWS = RandomInputs.LONG ? 60 : 4;

    /** What left a thread without being caught, each with the name of its thread. */
    private final List<String> escaped = new CopyOnWriteArrayList<>();
    private Thread.UncaughtExceptionHandler before;
    private TestReceiver receiver;
    private Random random;
    /** The connection the requests of a trial go on; another is opened when it is closed. */
    private Socket connection;
    private long sent;
    /** A sum of everything made to be sent, in the order it is made: the same at every run. */
    private final CRC32 madeSum = new CRC32();

    @Before public void watch() {
        before = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, fault) ->
                escaped.add(thread.getName() + ": " + fault + " at "
                        + Arrays.toString(Arrays.copyOf(fault.getStackTrace(), 4))));
    }

    @After public void stop() throws IOException {
        Thread.setDefaultUncaughtExceptionHandler(before);
        if (connection != null) connection.close();
        if (receiver != null) receiver.close();
    }

    @Test(timeout = 1_800_000) public void whateverSendersSendNoThreadOfTheReceiverFails()
            throws Exception {
        long start = System.nanoTime();
        long[] seeds = RandomInputs.LONG ? Arrays.copyOf(RandomInputs.seeds(), 3)
                : Arrays.copyOf(RandomInputs.seeds(), 1);
        for (long seed : seeds) {
            random = new Random(seed);
            // A head that is none yet is waited for as long as a connection may be idle.
            receiver = new TestReceiver(RandomInputs.LONG ? 2_000 : 400);
            heads();
            bodies();
            lists();
            sessions();
            channels();
            slideShows();
            // Time for what was sent last to be read.
            Thread.sleep(300);
            assertEquals("seed " + seed + ": the receiver serves the next request", 200,
                    ask("GET /info RTSP/1.0\r\nCSeq: 1\r\n", NOTHING));
            assertEquals("seed " + seed + ": faults the receiver contained", List.of(), faults());
            assertEquals("seed " + seed + ": faults that left a thread", List.of(), escaped);
            connection.close();
            connection = null;
            receiver.close();
        }
        System.out.println("Random inputs, " + (RandomInputs.LONG ? "long" : "short")
                + " set, a whole receiver: " + sent + " requests, packets and replies from "
                + seeds.length + " seeds, the sum of what was made for them "
                + madeSum.getValue() + ", in " + (System.nanoTime() - start) / 1_000_000L
                + " ms");
        // What is made follows from the seeds alone; how much of it a receiver that closes
        // a session early lets through does not, so the count above is not held to a value.
        if (!RandomInputs.LONG) {
            assertEquals("the inputs of the short set", 1_046_592_516L, madeSum.getValue());
        }
    }

    /** The lines the receiver writes when a thread of it failed and was contained. */
    private List<String> faults() {
        List<String> lines = new ArrayList<>();
        for (String line : receiver.log) {
            if (line.startsWith("Thread ") && line.contains(" failed")
                    || line.contains(": a step failed")) {
                lines.add(line);
            }
        }
        return lines;
    }

    /** Counts {@code bytes} among what was made to be sent, and returns them. */
    private byte[] made(byte[] bytes) {
        madeSum.update(bytes);
        return bytes;
    }

    /** Sends one request and returns its status; -1 when the receiver closed instead. */
    private int ask(String head, byte[] body) {
        sent++;
        made(head.getBytes(StandardCharsets.ISO_8859_1));
        made(body);
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                if (connection == null || connection.isClosed()) {
                    connection = receiver.connect(5_000);
                }
                return TestReceiver.exchange(connection, head, body);
            } catch (IOException closed) {
                try {
                    if (connection != null) connection.close();
                } catch (IOException ignored) {
                    // Closing is best effort.
                }
                connection = null;
            }
        }
        return -1;
    }

    private byte[] bytes(int length) {
        byte[] value = new byte[length];
        random.nextBytes(value);
        return value;
    }

    private byte[] damaged(byte[] source) {
        byte[] copy = source.clone();
        int changes = 1 + random.nextInt(4);
        for (int i = 0; i < changes && copy.length > 0; i++) {
            int at = random.nextInt(copy.length);
            switch (random.nextInt(3)) {
                case 0: copy[at] ^= (byte) (1 << random.nextInt(8)); break;
                case 1: copy[at] = (byte) random.nextInt(256); break;
                default: copy[at] = (byte) (random.nextBoolean() ? 0xff : 0); break;
            }
        }
        return random.nextInt(10) == 0 ? Arrays.copyOf(copy, random.nextInt(copy.length + 1))
                : copy;
    }

    private void heads() throws IOException {
        String[] heads = {"GET\r\n\r\n", "A B C D\r\n\r\n", "GET /info RTSP/1.0\r\nnocolon\r\n\r\n",
            "GET /info RTSP/1.0\r\n: x\r\n\r\n", "GET /info RTSP/1.0\r\nContent-Length: -1\r\n\r\n",
            "GET /info RTSP/1.0\r\nContent-Length: abc\r\n\r\n",
            "GET /info RTSP/1.0\r\nContent-Length: 99999999999\r\n\r\n",
            "GET /info RTSP/1.0\r\nContent-Length:  0 \r\n\r\n",
            "\u0000\u0001\u0002 \u0003 \u0004\r\n\r\n",
            "GET " + "a".repeat(20_000) + " RTSP/1.0\r\n\r\n", "  \r\n\r\n",
            "GET  /info  RTSP/1.0\r\n\r\n", "GET rtsp:// RTSP/1.0\r\n\r\n",
            "GET ://?? RTSP/1.0\r\n\r\n", "GET ? X\r\n\r\n",
            "POST /scrub?position=1e400 HTTP/1.1\r\n\r\n",
            "POST /scrub?position=&position==&= HTTP/1.1\r\n\r\n",
            "POST /rate?value=0x1p3 HTTP/1.1\r\n\r\n", "POST /rate?value=NaN HTTP/1.1\r\n\r\n"};
        for (String head : heads) {
            sent++;
            try (Socket sender = receiver.connect(3_000)) {
                sender.getOutputStream().write(head.getBytes(StandardCharsets.ISO_8859_1));
                TestReceiver.answer(sender);
            } catch (IOException closed) {
                // Closed without an answer: how a head that is no request is refused.
            }
        }
    }

    /** Every request the receiver knows, and one it does not, with bodies that are not its own. */
    private void bodies() throws IOException {
        String[] requests = {"POST /pair-setup HTTP/1.1", "POST /pair-verify HTTP/1.1",
            "POST /fp-setup HTTP/1.1", "POST /feedback HTTP/1.1", "POST /command HTTP/1.1",
            "POST /audioMode HTTP/1.1", "SETUP rtsp://x/1 RTSP/1.0", "RECORD rtsp://x/1 RTSP/1.0",
            "FLUSH rtsp://x/1 RTSP/1.0", "GET_PARAMETER rtsp://x/1 RTSP/1.0",
            "SET_PARAMETER rtsp://x/1 RTSP/1.0", "TEARDOWN rtsp://x/1 RTSP/1.0",
            "OPTIONS * RTSP/1.0", "GET /info RTSP/1.0", "GET /server-info HTTP/1.1",
            "GET /playback-info HTTP/1.1", "GET /scrub HTTP/1.1", "POST /play HTTP/1.1",
            "POST /scrub?position=3 HTTP/1.1", "POST /rate?value=1 HTTP/1.1",
            "POST /stop HTTP/1.1", "PUT /photo HTTP/1.1", "PUT /setProperty?muted HTTP/1.1",
            "POST /getProperty?x HTTP/1.1", "POST /action HTTP/1.1",
            "GET /slideshow-features HTTP/1.1", "PUT /slideshows/1 HTTP/1.1",
            "POST /reverse HTTP/1.1", "BOGUS /x HTTP/1.1"};
        List<byte[]> bodies = new ArrayList<>();
        bodies.add(NOTHING);
        for (int length : new int[] {1, 2, 3, 4, 8, 12, 15, 16, 17, 31, 32, 33, 64, 67, 68, 69,
            72, 96, 128, 164, 300}) {
            bodies.add(new byte[length]);
            bodies.add(bytes(length));
            byte[] one = bytes(length);
            one[0] = 1;
            bodies.add(one);
            // What starts as a message of the key exchange does.
            byte[] exchange = bytes(length);
            System.arraycopy("FPLY".getBytes(StandardCharsets.US_ASCII), 0, exchange, 0,
                    Math.min(4, length));
            if (length > 6) {
                exchange[4] = 3;
                exchange[5] = 1;
                exchange[6] = (byte) (1 + random.nextInt(4));
            }
            bodies.add(exchange);
        }
        for (String text : new String[] {"volume: NaN\r\n", "volume: 1e999\r\nvolume:\r\n:\r\n",
            "volume", "bplist00", "<plist",
            "<?xml?><plist><dict><key>a</key><integer>0x</integer></dict></plist>",
            "Content-Location: http://192.0.2.1/a\nStart-Position: x\n",
            "Content-Location: http://192.0.2.1/a\nStart-Position: 1e999\nrate: -0\n",
            "Content-Location: http://[::1\n", "Content-Location: http://999.999.999.999/\n",
            "Content-Location: HTTP://1.2.3.4.5/\n", "Content-Location: x://\u00e9\u0000/%zz\n"}) {
            bodies.add(text.getBytes(StandardCharsets.UTF_8));
        }
        String[] types = {"", PLIST, "Content-Type: text/parameters\r\n",
            "Content-Type: text/x-apple-plist+xml\r\n", "X-Apple-AssetAction: displayCached\r\n",
            "X-Apple-AssetAction: cacheOnly\r\nX-Apple-AssetKey: k\r\n",
            "X-Apple-Purpose: slideshow\r\n"};
        for (String request : requests) {
            for (int i = 0; i < BODIES; i++) {
                byte[] body = bodies.get(BODIES >= bodies.size() ? i
                        : random.nextInt(bodies.size()));
                ask(request + "\r\nX-Apple-Session-ID: s\r\nCSeq: 1\r\n"
                        + types[random.nextInt(types.length)], body);
                // A connection turned around is no longer one that asks.
                if (request.contains("/reverse") && connection != null) {
                    connection.close();
                    connection = null;
                }
            }
        }
    }

    /** Lists that name what the receiver reads, with values of every type but the right one. */
    private void lists() throws BplistException {
        Object[] odd = {"text", -1L, 0L, 1L, 65536L, 1L << 31, 1L << 32, Long.MIN_VALUE,
            Long.MAX_VALUE, 1.5, -1e300, true, new byte[0], new byte[1], new byte[16],
            new byte[72], bytes(72), new ArrayList<>(), new LinkedHashMap<>(), List.of("a", 1L),
            Map.of("type", 110L), Map.of("type", 96L), List.of(Map.of("type", 110L)),
            List.of(RandomInputs.ordered("type", 96L, "ct", 1L)), new Date(0)};
        String[] names = {"timingPort", "ekey", "eiv", "name", "model", "streams", "type",
            "streamConnectionID", "audioFormat", "ct", "sr", "spf", "controlPort",
            "Content-Location", "Start-Position", "Start-Position-Seconds", "rate", "uuid",
            "value", "params", "item", "state", "settings", "slideDuration", "theme",
            "FCUP_Response_RequestID", "FCUP_Response_StatusCode", "FCUP_Response_Data",
            "FCUP_Response_Headers", "FCUP_Response_URL", "data", "info", "key"};
        String[] requests = {"SETUP rtsp://x/1 RTSP/1.0", "TEARDOWN rtsp://x/1 RTSP/1.0",
            "POST /play HTTP/1.1", "POST /action HTTP/1.1", "PUT /slideshows/1 HTTP/1.1",
            "PUT /setProperty?muted HTTP/1.1"};
        for (int round = 0; round < LISTS; round++) {
            Map<String, Object> top = new LinkedHashMap<>();
            int fields = 1 + random.nextInt(5);
            for (int i = 0; i < fields; i++) {
                Object value = odd[random.nextInt(odd.length)];
                if (random.nextInt(4) == 0) {
                    Map<String, Object> stream = new LinkedHashMap<>();
                    stream.put("type", random.nextBoolean() ? 110L : 96L);
                    for (int j = 0; j < 3; j++) {
                        stream.put(names[random.nextInt(names.length)],
                                odd[random.nextInt(odd.length)]);
                    }
                    value = random.nextBoolean() ? List.of(stream) : Map.of("item", stream);
                }
                top.put(names[random.nextInt(names.length)], value);
            }
            if (random.nextInt(3) == 0) {
                top.put("type", random.nextBoolean() ? "playlistRemove" : "unhandledURLResponse");
            }
            if (random.nextInt(3) == 0) top.put("Content-Location", "http://192.0.2.1/v.mp4");
            String request = requests[random.nextInt(requests.length)];
            byte[] body = random.nextInt(4) == 0 ? XmlPlist.write(top) : BplistCodec.write(top);
            if (random.nextInt(3) == 0) body = damaged(body);
            ask(request + "\r\nX-Apple-Session-ID: s\r\nCSeq: 1\r\n" + PLIST, body);
        }
    }

    /**
     * Sessions whose screen stream, sound, clock and event channel carry anything. What a
     * session is sent is made before the session opens, and what answers its clock comes
     * from a source of its own: what the receiver does with a session, closing it early or
     * asking for the clock or not, then changes nothing of what the next ones are sent.
     */
    private void sessions() throws IOException, InterruptedException {
        byte[] nearlyAFormat = {1, 100, 0, 31, (byte) 0xff, (byte) 0xe1, 0, 4, 0x67, 100, 0, 31,
            1, 0, 2, 0x68, (byte) 0xee};
        int[] kinds = {0x60, 0xe0, 0x54, 0xd4, 0x56, 0xd6, 0x53, 0xd3};
        for (int round = 0; round < SESSIONS; round++) {
            long compression = 1L << random.nextInt(4);
            byte[] toEvents = made(bytes(5000));
            byte[][] packets = new byte[300][];
            for (int packet = 0; packet < packets.length; packet++) {
                int length = random.nextInt(4) == 0 ? 0 : random.nextInt(600);
                byte[] whole = bytes(128 + length);
                whole[0] = (byte) length;
                whole[1] = (byte) (length >> 8);
                whole[2] = 0;
                whole[3] = 0;
                whole[4] = (byte) random.nextInt(3);
                if (length > 8 && random.nextBoolean()) {
                    byte[] near = damaged(nearlyAFormat);
                    System.arraycopy(near, 0, whole, 128, Math.min(near.length, length));
                }
                packets[packet] = made(whole);
            }
            byte[][] datagrams = new byte[600][];
            int[] to = new int[datagrams.length];
            for (int packet = 0; packet < datagrams.length; packet++) {
                int length = random.nextInt(8) == 0 ? random.nextInt(21) : random.nextInt(200);
                datagrams[packet] = bytes(length);
                if (length > 1) datagrams[packet][1] = (byte) kinds[random.nextInt(kinds.length)];
                made(datagrams[packet]);
                to[packet] = random.nextInt(3);
            }
            Random clock = new Random(random.nextLong());
            try (TestSession session = new TestSession(receiver, true, compression)) {
                sent += 2;
                try (Socket events = new Socket(TestReceiver.LOOPBACK, session.eventPort)) {
                    events.getOutputStream().write(toEvents);
                    sent++;
                } catch (IOException refused) {
                    // The session closed meanwhile.
                }
                try (Socket screen = new Socket(TestReceiver.LOOPBACK, session.videoPort)) {
                    OutputStream out = screen.getOutputStream();
                    for (byte[] packet : packets) {
                        out.write(packet);
                        sent++;
                    }
                    out.flush();
                    Thread.sleep(20);
                } catch (IOException refused) {
                    // A packet the stream refuses closes it: the rest goes nowhere.
                }
                int[] ports = {session.audioPort, session.audioControlPort, session.timingPort};
                for (int packet = 0; packet < datagrams.length; packet++) {
                    if (ports[to[packet]] > 0) {
                        session.datagram(datagrams[packet], ports[to[packet]]);
                        sent++;
                    }
                    if (packet % 50 == 0) answerTheClockWithAnything(session, clock);
                }
                sent += 2;
                TestReceiver.exchange(session.control, "FLUSH rtsp://x/1 RTSP/1.0\r\nCSeq: 3\r\n",
                        NOTHING);
                TestReceiver.exchange(session.control,
                        "TEARDOWN rtsp://x/1 RTSP/1.0\r\nCSeq: 4\r\n", NOTHING);
            } catch (IOException closed) {
                // The receiver closed a session it would not go on with: the next one opens.
            }
        }
    }

    /** Answers a request for the sender's clock with its stamp and, around it, anything. */
    private void answerTheClockWithAnything(TestSession session, Random clock)
            throws IOException {
        byte[] in = new byte[128];
        DatagramPacket asked = new DatagramPacket(in, in.length);
        session.datagrams.setSoTimeout(5);
        try {
            session.datagrams.receive(asked);
        } catch (SocketTimeoutException none) {
            return;
        }
        byte[] answer = new byte[asked.getLength()];
        clock.nextBytes(answer);
        if (asked.getLength() == 32) {
            answer[1] = (byte) 0xd3;
            System.arraycopy(in, 24, answer, 8, 8);
        }
        if (asked.getLength() == 48) {
            answer[0] = 0x24;
            System.arraycopy(in, 40, answer, 24, 8);
        }
        session.datagrams.send(new DatagramPacket(answer, answer.length,
                asked.getSocketAddress()));
        sent++;
    }

    private static final String REVERSE = "POST /reverse HTTP/1.1\r\nX-Apple-Session-ID: z\r\n"
            + "X-Apple-Purpose: event\r\n";
    private static final String SLIDES = "PUT /slideshows/1 HTTP/1.1\r\nX-Apple-Session-ID: z\r\n"
            + PLIST;

    /** Channels turned around whose sender answers what no sender answers. */
    private void channels() throws Exception {
        String[] replies = {"HTTP/1.1 200 OK\r\nContent-Length: -5\r\n\r\n", "abc\r\n\r\n",
            "HTTP/1.1 abc OK\r\n\r\n",
            "HTTP/1.1 200\r\nContent-Length: 9999999999999999999999\r\n\r\n",
            "HTTP/1.1 200 OK\r\nContent-Length: 3\r\n\r\nabcHTTP/1.1 500 X\r\n\r\n",
            "HTTP/1.1 200 OK\r\n" + "x".repeat(20_000) + "\r\n\r\n", "\r\n\r\n",
            "HTTP/1.1 -3 OK\r\n\r\n", "HTTP/1.1 200 OK\r\nContent-Length: 4\r\n\r\nbpli"};
        byte[] show = BplistCodec.write(RandomInputs.ordered("state", "playing",
                "settings", Map.of("slideDuration", 0.01)));
        for (String reply : replies) {
            sent += 3;
            try (Socket channel = receiver.connect(3_000); Socket asker = receiver.connect(3_000)) {
                TestReceiver.exchange(channel, REVERSE, NOTHING);
                TestReceiver.exchange(asker, SLIDES, show);
                channel.getOutputStream().write(reply.getBytes(StandardCharsets.ISO_8859_1));
                Thread.sleep(40);
            } catch (IOException closed) {
                // The receiver hung up on an answer that is none.
            }
        }
    }

    /** Slide shows whose photos come in lists of any shape, three times each. */
    private void slideShows() throws Exception {
        Object[] odd = {"text", -1L, 1.5, true, new byte[0], new byte[16], bytes(72),
            new ArrayList<>(), new LinkedHashMap<>(), List.of("a", 1L), Map.of("key", 3L),
            new Date(0)};
        byte[] show = BplistCodec.write(RandomInputs.ordered("state", "playing",
                "settings", Map.of("slideDuration", 0.001)));
        for (int round = 0; round < SLIDE_SHOWS; round++) {
            Map<String, Object> photo = new LinkedHashMap<>();
            photo.put("data", odd[random.nextInt(odd.length)]);
            photo.put("info", random.nextBoolean()
                    ? Map.of("key", odd[random.nextInt(odd.length)])
                    : odd[random.nextInt(odd.length)]);
            byte[] body = BplistCodec.write(photo);
            if (random.nextInt(3) == 0) body = damaged(body);
            made(body);
            sent += 5;
            try (Socket channel = receiver.connect(3_000); Socket asker = receiver.connect(3_000)) {
                TestReceiver.exchange(channel, REVERSE, NOTHING);
                TestReceiver.exchange(asker, SLIDES, show);
                for (int i = 0; i < 3; i++) {
                    TestReceiver.send(channel, "HTTP/1.1 200 OK\r\n", body);
                }
                Thread.sleep(30);
            } catch (IOException closed) {
                // The receiver hung up on an answer that is none.
            }
        }
    }
}
