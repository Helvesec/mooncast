package tv.mooncast.receiver.media;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderRefusalException;
import tv.mooncast.receiver.airplay.SenderResource;
import tv.mooncast.receiver.airplay.SenderResources;

/**
 * The relay between a player and the sender of a video: a real server on the loopback
 * address, asked as a player asks, with a sender and a web that hold what the test gives.
 */
public class SenderRelayTest {
    private static final String MASTER = "mlhls://localhost/a1/master.m3u8";
    private static final String MEDIA = "mlhls://localhost/a1/media.m3u8";

    @Rule public final Timeout limit = Timeout.seconds(30);

    /** What the sender holds, and what it was asked for. */
    private final Map<String, Object> held = new LinkedHashMap<>();
    /**
     * The sender may omit the content type. The fixture returns resources without headers
     * unless a test specifies otherwise.
     */
    private final Map<String, String> typed = new java.util.concurrent.ConcurrentHashMap<>();
    private final List<String> askedOfSender = new ArrayList<>();
    /** Of those, the addresses asked as ones the sender itself sent to. */
    private final List<String> askedWhereSent = new ArrayList<>();
    /** How long each request to the sender was allowed to wait, in their order. */
    private final List<Long> waits = new ArrayList<>();
    /** How long the sender takes to answer each request. */
    private volatile long senderDelayMs;
    private final Map<String, String> web = new LinkedHashMap<>();
    private final List<String> fetchedFromWeb = new ArrayList<>();
    /** The addresses whose server sends whoever asks elsewhere, and where. */
    private final Map<String, String> webSends = new LinkedHashMap<>();
    /** The addresses the web answers with a status and nothing else. */
    private final Map<String, Integer> webStatus = new LinkedHashMap<>();
    /** The addresses whose server is not reached, with what the fetch throws for each. */
    private final Map<String, IOException> webLost = new LinkedHashMap<>();
    /** How long the web takes to answer each fetch. */
    private volatile long webDelayMs;
    private final LinkedBlockingQueue<String> reports = new LinkedBlockingQueue<>();
    /** Why each failure was said to be one, for the viewer; told before its report. */
    private final LinkedBlockingQueue<FailureCause> causes = new LinkedBlockingQueue<>();
    private final List<String> log = new ArrayList<>();
    private final SenderResources sender = new SenderResources() {
        @Override public SenderResource fetch(String address, long waitMs)
                throws SenderRefusalException {
            return give(address, waitMs);
        }

        @Override public SenderResource fetchWhereSent(String address, long waitMs)
                throws SenderRefusalException {
            synchronized (askedOfSender) {
                askedWhereSent.add(address);
            }
            return give(address, waitMs);
        }
    };

    /** The sender says that what it was asked for is at {@code location}. */
    private static SenderResource elsewhere(int status, String location) {
        return new SenderResource("", status,
                location == null ? Map.of() : Map.of("Location", location), new byte[0]);
    }

    private SenderResource give(String address, long waitMs) throws SenderRefusalException {
        synchronized (askedOfSender) {
            askedOfSender.add(address);
            waits.add(waitMs);
        }
        if (senderDelayMs > 0) {
            try {
                Thread.sleep(senderDelayMs);
            } catch (InterruptedException over) {
                throw new SenderRefusalException(SenderRefusalException.Reason.VIDEO_OVER, "");
            }
        }
        Object found = held.get(address);
        if (found instanceof SenderResource) return (SenderResource) found;
        if (found instanceof SenderRefusalException.Reason) {
            throw new SenderRefusalException((SenderRefusalException.Reason) found, "refused");
        }
        if (found instanceof Integer) {
            return new SenderResource(address, (Integer) found, Map.of(), new byte[0]);
        }
        if (found == null) return new SenderResource(address, 404, Map.of(), new byte[0]);
        // As the core hands over what the measured sender gave: its status of 0 beside a
        // resource is taken as 200, and there are no headers.
        String type = typed.get(address);
        return new SenderResource(address, 200,
                type == null ? Map.of() : Map.of("Content-Type", type),
                found instanceof String ? ((String) found).getBytes(StandardCharsets.UTF_8)
                        : (byte[]) found);
    }

    private final SenderRelay relay = new SenderRelay(sender, (address, maxBytes) -> {
        synchronized (fetchedFromWeb) {
            fetchedFromWeb.add(address);
        }
        if (webDelayMs > 0) {
            try {
                Thread.sleep(webDelayMs);
            } catch (InterruptedException over) {
                throw new IOException("interrupted");
            }
        }
        Integer status = webStatus.get(address);
        if (status != null) throw new WebFetch.AnsweredException(status);
        IOException lost = webLost.get(address);
        if (lost != null) throw lost;
        String at = webSends.getOrDefault(address, address);
        String found = web.get(at);
        if (found == null) throw new IOException("Answered 404");
        return new WebFetch.Fetched(at, found.getBytes(StandardCharsets.UTF_8));
    }, new ReceiverLog() {
        @Override public synchronized void info(String message) { log.add(message); }
        @Override public synchronized void warn(String message, Throwable cause) {
            log.add(message);
        }
    }, new Relays.Host() {
        @Override public void onRelayReady(String localAddress) {
            reports.add("ready " + localAddress);
        }
        @Override public void onRelayFailed(FailureCause cause, String why) {
            causes.add(cause);
            reports.add("failed " + why);
        }
        @Override public void onNotOnTheWeb(FailureCause cause, String why) {
            causes.add(cause);
            reports.add("not there " + why);
        }
    });

    @After public void stop() {
        relay.close();
    }

    private String report() throws Exception {
        String report = reports.poll(10, TimeUnit.SECONDS);
        assertNotNull("the relay reported nothing", report);
        return report;
    }

    /** The address the relay gives the player once it is ready. */
    private String ready() throws Exception {
        String report = report();
        assertTrue(report + "\n" + log, report.startsWith("ready http://127.0.0.1:"));
        return report.substring("ready ".length());
    }

    /** One request as a player makes it: the status, and the body when there is one. */
    private static final class Answer {
        int status;
        String type;
        String range;
        byte[] body = new byte[0];

        String text() { return new String(body, StandardCharsets.UTF_8); }
    }

    private static Answer get(String address, String range) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        // What the relay answers is what is read here, wherever it sends.
        connection.setInstanceFollowRedirects(false);
        if (range != null) connection.setRequestProperty("Range", range);
        Answer answer = new Answer();
        try {
            answer.status = connection.getResponseCode();
            answer.type = connection.getContentType();
            answer.range = connection.getHeaderField("Content-Range");
            if (answer.status < 400) {
                try (InputStream in = connection.getInputStream()) {
                    ByteArrayOutputStream body = new ByteArrayOutputStream();
                    byte[] block = new byte[8192];
                    for (int n = in.read(block); n >= 0; n = in.read(block)) body.write(block, 0, n);
                    answer.body = body.toByteArray();
                }
            }
        } finally {
            connection.disconnect();
        }
        return answer;
    }

    /** One request to the relay, written by hand: the answer whole, its head and its body. */
    private static String raw(String method, String address, String range) throws IOException {
        URL url = new URL(address);
        try (java.net.Socket socket = new java.net.Socket("127.0.0.1", url.getPort())) {
            socket.getOutputStream().write((method + " " + url.getFile() + " HTTP/1.1\r\n"
                    + "Host: 127.0.0.1:" + url.getPort() + "\r\n"
                    + (range == null ? "" : "Range: " + range + "\r\n") + "\r\n")
                    .getBytes(StandardCharsets.ISO_8859_1));
            socket.getOutputStream().flush();
            return new String(socket.getInputStream().readAllBytes(),
                    StandardCharsets.ISO_8859_1);
        }
    }

    /** What the relay answers a player it sends to {@code address}, to the byte. */
    private static String sentTo(String address) {
        return "HTTP/1.1 302 Found\r\nLocation: " + address + "\r\nContent-Length: 0\r\n"
                + "Cache-Control: no-store\r\nConnection: close\r\n\r\n";
    }

    /** The address of {@code name} beside the playlist the relay gave at {@code address}. */
    private static String beside(String address, String name) {
        return address.substring(0, address.lastIndexOf('/') + 1) + name;
    }

    @Test public void thePlayerIsGivenThePlaylistsThroughTheSenderAndFetchesThePiecesItself()
            throws Exception {
        held.put(MASTER, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=2000000\nmedia.m3u8\n");
        held.put(MEDIA, "#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\n"
                + "http://192.168.7.20:8642/hls/clip-000.ts\n#EXTINF:4,\nkept-001.ts\n"
                + "#EXT-X-ENDLIST\n");
        byte[] piece = new byte[300_000];
        for (int i = 0; i < piece.length; i++) piece[i] = (byte) (i * 31);
        held.put("mlhls://localhost/a1/kept-001.ts", piece);

        relay.start(MASTER, false);
        String address = ready();
        // The player of Android tells a live stream by the end of its address.
        assertTrue(address, address.matches("http://127\\.0\\.0\\.1:\\d+/[0-9a-f]{32}/0\\.m3u8"));

        Answer master = get(address, null);
        assertEquals(200, master.status);
        assertEquals("application/vnd.apple.mpegurl", master.type);
        assertEquals("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=2000000\n1.m3u8\n", master.text());

        // The piece of the web keeps its address: the relay is never asked for it.
        Answer media = get(beside(address, "1.m3u8"), null);
        assertEquals("#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\n"
                + "http://192.168.7.20:8642/hls/clip-000.ts\n#EXTINF:4,\n2.ts\n"
                + "#EXT-X-ENDLIST\n", media.text());

        // The piece only the sender reads comes whole, or in the part a player asks for.
        // The sender named no type for it, as the one that was measured names none for
        // what it gives: the player is told it is bytes, and no more.
        Answer whole = get(beside(address, "2.ts"), null);
        assertEquals(200, whole.status);
        assertEquals("application/octet-stream", whole.type);
        assertArrayEquals(piece, whole.body);
        // Should a sender name a type, the player is told that type.
        typed.put("mlhls://localhost/a1/kept-001.ts", "video/mp2t");
        assertEquals("video/mp2t", get(beside(address, "2.ts"), null).type);
        typed.clear();
        Answer part = get(beside(address, "2.ts"), "bytes=100-199");
        assertEquals(206, part.status);
        assertEquals("bytes 100-199/300000", part.range);
        assertArrayEquals(java.util.Arrays.copyOfRange(piece, 100, 200), part.body);
        Answer tail = get(beside(address, "2.ts"), "bytes=299990-");
        assertEquals("bytes 299990-299999/300000", tail.range);
        assertEquals(10, tail.body.length);
        assertEquals(416, get(beside(address, "2.ts"), "bytes=300000-").status);

        // The master was read once, before the player was given its address; a playlist
        // asked again is read again, as one of a stream without an end must be.
        get(beside(address, "1.m3u8"), null);
        assertEquals(List.of(MASTER, MEDIA, "mlhls://localhost/a1/kept-001.ts",
                "mlhls://localhost/a1/kept-001.ts", "mlhls://localhost/a1/kept-001.ts",
                "mlhls://localhost/a1/kept-001.ts", "mlhls://localhost/a1/kept-001.ts",
                MEDIA), askedOfSender);
        assertEquals(List.of(), fetchedFromWeb);
        assertNull("nothing failed", reports.poll());
    }

    @Test public void theClientOfThePlayerReachesTheRelayWhileItIsOpen() throws Exception {
        held.put(MASTER, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=2000000\nmedia.m3u8\n");
        held.put(MEDIA, "#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\nkept-001.ts\n"
                + "#EXT-X-ENDLIST\n");
        relay.start(MASTER, false);
        String address = ready();
        OkHttpClient player = PlayerWeb.player();
        try (Response master = player.newCall(
                new Request.Builder().url(address).build()).execute()) {
            assertEquals(200, master.code());
            assertEquals("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=2000000\n1.m3u8\n",
                    master.body().string());
        }
        URI listening = URI.create(address);
        InetSocketAddress endpoint = new InetSocketAddress(
                InetAddress.getByName(listening.getHost()), listening.getPort());
        assertFalse(PlayerWeb.refused(endpoint));
        relay.close();
        assertTrue("a closed relay is out of reach like any service of this device",
                PlayerWeb.refused(endpoint));
    }

    @Test public void aMasterLikeTheOneMeasuredIsServedAndItsPlaylistsAskedFromTheSender()
            throws Exception {
        // The sender hands over a master playlist that names 23 playlists,
        // all under addresses only the sender reads, and no piece; the one the player
        // asked for next was mlhls://localhost/itag/234/mediadata.m3u8. The lines of this
        // master are made up to that count and that address: its text was not kept.
        String handedOver = "mlhls://localhost/master.m3u8";
        StringBuilder master = new StringBuilder("#EXTM3U\n");
        for (int itag = 230; itag < 253; itag++) {
            master.append("#EXT-X-STREAM-INF:BANDWIDTH=").append(itag * 10_000)
                    .append("\nmlhls://localhost/itag/").append(itag)
                    .append("/mediadata.m3u8\n");
        }
        held.put(handedOver, master.toString());
        // What the sender gives for such a playlist was not measured: this one is made up.
        held.put("mlhls://localhost/itag/234/mediadata.m3u8",
                "#EXTM3U\n#EXTINF:4,\nhttp://192.168.7.20:8642/s0.ts\n");

        relay.start(handedOver, false);
        String address = ready();
        assertTrue(log.toString(), log.toString().contains("Relay: playlist 0 read through "
                + "the sender: " + master.length() + " bytes, 23 playlists and 0 pieces to "
                + "ask for here"));
        Answer served = get(address, null);
        assertEquals("application/vnd.apple.mpegurl", served.type);
        assertFalse(served.text(), served.text().contains("mlhls"));
        String[] lines = served.text().split("\n");
        assertEquals(47, lines.length);
        // The fifth playlist it names is the one of itag 234.
        assertEquals("5.m3u8", lines[10]);
        assertEquals(200, get(beside(address, "5.m3u8"), null).status);
        assertEquals(List.of(handedOver, "mlhls://localhost/itag/234/mediadata.m3u8"),
                askedOfSender);
        assertEquals(List.of(), fetchedFromWeb);
        assertNull("nothing failed", reports.poll());
    }

    @Test public void everyPieceOfEveryPlaylistThePlayerReadKeepsItsNameHoweverManyTheyAre()
            throws Exception {
        // The master names 17 playlists. The player reads three with 2061 pieces each, all
        // under addresses only the sender reads. The player then asked for the first pieces
        // of the sound, whose playlist was read second, and was answered 404 by the relay
        // itself: past 4096 names, it forgot the oldest. Here the same counts, with three
        // playlists of the shape of that master and of those pieces.
        StringBuilder master = new StringBuilder("#EXTM3U\n");
        for (int itag = 600; itag < 617; itag++) {
            master.append("#EXT-X-STREAM-INF:BANDWIDTH=").append(itag * 1000)
                    .append("\nmlhls://localhost/itag/").append(itag)
                    .append("/mediadata.m3u8\n");
        }
        String handedOver = "mlhls://localhost/master.m3u8";
        held.put(handedOver, master.toString());
        for (int itag = 600; itag < 617; itag++) {
            held.put("mlhls://localhost/itag/" + itag + "/mediadata.m3u8",
                    "#EXTM3U\n#EXT-X-ENDLIST\n");
        }
        int[] read = {609, 600, 606};
        for (int itag : read) {
            StringBuilder media = new StringBuilder("#EXTM3U\n#EXT-X-TARGETDURATION:5\n");
            for (int piece = 0; piece < 2061; piece++) {
                media.append("#EXTINF:5,\ns/slices%3D").append(piece * 1000).append('-')
                        .append(piece * 1000 + 999).append('/').append(piece).append('\n');
            }
            held.put("mlhls://localhost/itag/" + itag + "/mediadata.m3u8",
                    media.append("#EXT-X-ENDLIST\n").toString());
            held.put("mlhls://localhost/itag/" + itag + "/s/slices%3D0-999/0", "piece of " + itag);
        }

        relay.start(handedOver, false);
        String address = ready();
        String[] given = get(address, null).text().split("\n");
        List<String> firstPieces = new ArrayList<>();
        for (int itag : read) {
            String playlist = given[2 * (itag - 600) + 2];
            String[] media = get(beside(address, playlist), null).text().split("\n");
            assertEquals(2 + 2 * 2061 + 1, media.length);
            firstPieces.add(media[3]);
        }
        for (int i = 0; i < read.length; i++) {
            Answer piece = get(beside(address, firstPieces.get(i)), null);
            assertEquals("the first piece of itag " + read[i] + "\n" + log, 200, piece.status);
            assertEquals("piece of " + read[i], piece.text());
        }
        // And the playlists the master names, should the player choose another.
        for (int itag = 600; itag < 617; itag++) {
            assertEquals(200, get(beside(address, given[2 * (itag - 600) + 2]), null).status);
        }
        assertNull("nothing failed", reports.poll());
    }

    @Test public void whatIsNotAskedByItsNameAndItsNumberIsNotGiven() throws Exception {
        held.put(MASTER, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8\n");
        relay.start(MASTER, false);
        String address = ready();
        String port = address.substring(0, address.indexOf('/', 8));
        assertEquals(404, get(port + "/0.m3u8", null).status);
        assertEquals(404, get(port + "/" + "0".repeat(32) + "/0.m3u8", null).status);
        assertEquals(404, get(beside(address, "7.m3u8"), null).status);
        assertEquals(404, get(beside(address, "x"), null).status);
        HttpURLConnection post = (HttpURLConnection) new URL(address).openConnection();
        post.setRequestMethod("POST");
        assertEquals(405, post.getResponseCode());
        // None of that is a failure of the video, and each refusal is in the log, without
        // the number drawn for the video.
        assertNull(reports.poll(200, TimeUnit.MILLISECONDS));
        assertEquals(List.of(MASTER), askedOfSender);
        String token = address.substring(address.indexOf('/', 8) + 1, address.lastIndexOf('/'));
        assertTrue(log.toString(), log.contains("Relay: refused to its player with 404: it "
                + "asked for name 7.m3u8, which it does not hold"));
        assertTrue(log.toString(), log.contains("Relay: refused to its player with 404: it "
                + "asked for a name of 1 characters the relay never gives, which it does not "
                + "hold"));
        assertTrue(log.toString(), log.contains("Relay: refused to its player with 404: it "
                + "asked for a name of no video of this relay, 7 characters, which it does not "
                + "hold"));
        assertTrue(log.toString(), log.contains("Relay: refused to its player with 405: a "
                + "request that is no GET"));
        assertFalse(log.toString(), log.toString().contains(token));
    }

    @Test public void aKeyOfProtectedContentEndsTheVideoAndIsNeverAskedFor() throws Exception {
        held.put(MASTER, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8\n");
        held.put(MEDIA, "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://key-1\","
                + "KEYFORMAT=\"com.apple.streamingkeydelivery\"\n#EXTINF:4,\ns0.ts\n");
        relay.start(MASTER, false);
        String address = ready();
        assertEquals(403, get(beside(address, "1.m3u8"), null).status);
        assertEquals("failed its content is protected (METHOD=SAMPLE-AES, "
                + "KEYFORMAT=com.apple.streamingkeydelivery): it plays on its sender only",
                report());
        assertEquals("what its screen says", FailureCause.PROTECTED, causes.poll());
        assertEquals(List.of(MASTER, MEDIA), askedOfSender);
    }

    @Test public void aProtectedVideoIsGivenUpBeforeThePlayerIsGivenAnything() throws Exception {
        held.put(MASTER, "#EXTM3U\n#EXT-X-SESSION-KEY:METHOD=SAMPLE-AES,URI=\"skd://key-1\"\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8\n");
        relay.start(MASTER, false);
        assertEquals("failed its content is protected (METHOD=SAMPLE-AES): it plays on its "
                + "sender only", report());
        assertEquals(List.of(MASTER), askedOfSender);
    }

    @Test public void aProtectedVideoDoesNotJournalAnUnknownMethod() throws Exception {
        assertProtectionJournalOmits("METHOD=fixture-label", "fixture-label");
    }

    @Test public void aProtectedVideoDoesNotJournalAnUnknownKeyFormat() throws Exception {
        assertProtectionJournalOmits("METHOD=AES-128,KEYFORMAT=\"fixture.invalid\"",
                "fixture.invalid");
    }

    private void assertProtectionJournalOmits(String attributes, String marker) throws Exception {
        held.put(MASTER, "#EXTM3U\n#EXT-X-SESSION-KEY:" + attributes
                + ",URI=\"key.bin\"\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8\n");
        relay.start(MASTER, false);
        assertTrue("The playlist was expected to be rejected", report().startsWith("failed "));
        assertEquals(FailureCause.PROTECTED, causes.poll());
        assertFalse("The playlist diagnostic exposed an unknown field value",
                log.stream().anyMatch(line -> line.contains(marker)));
    }

    /** A playlist of {@code size} bytes: its first line, then lines of one letter. */
    private static byte[] playlistOf(int size) {
        byte[] list = new byte[size];
        byte[] start = "#EXTM3U\n".getBytes(StandardCharsets.UTF_8);
        System.arraycopy(start, 0, list, 0, start.length);
        for (int i = start.length; i < size; i++) list[i] = (byte) (i % 2 == 0 ? 'a' : '\n');
        return list;
    }

    @Test public void aPlaylistLargerThanOneMayBeIsNotReadWhoeverGivesIt() throws Exception {
        // A sender gives a resource whole, and it may be as large as a request: a piece of
        // the video may be that large, a playlist may not. Measured before the bound: 31 MB
        // of short lines given for a playlist ended the app, out of memory.
        held.put(MASTER, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8\n");
        held.put(MEDIA, playlistOf(SenderRelay.MAX_PLAYLIST_BYTES + 1));
        relay.start(MASTER, false);
        String address = ready();
        assertEquals(502, get(beside(address, "1.m3u8"), null).status);
        assertEquals("failed playlist 1 is larger than a playlist may be: "
                + (SenderRelay.MAX_PLAYLIST_BYTES + 1) + " bytes", report());
        relay.close();

        // The same for the video itself, before the player is given anything.
        SenderRelay second = new SenderRelay((asked, waitMs) -> new SenderResource(asked, 200,
                Map.of(), playlistOf(SenderRelay.MAX_PLAYLIST_BYTES + 1)),
                (asked, maxBytes) -> new WebFetch.Fetched(asked, new byte[0]),
                ReceiverLog.NONE, new Relays.Host() {
                    @Override public void onRelayReady(String localAddress) {
                        reports.add("ready " + localAddress);
                    }
                    @Override public void onNotOnTheWeb(FailureCause cause, String why) {}
                    @Override public void onRelayFailed(FailureCause cause, String why) {
                        reports.add("failed " + why);
                    }
                });
        try {
            second.start(MASTER, false);
            assertEquals("failed playlist 0 is larger than a playlist may be: "
                    + (SenderRelay.MAX_PLAYLIST_BYTES + 1) + " bytes", report());
        } finally {
            second.close();
        }
    }

    @Test public void aPlaylistAsLargeAsOneMayBeIsStillServed() throws Exception {
        held.put(MASTER, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8\n");
        held.put(MEDIA, playlistOf(SenderRelay.MAX_PLAYLIST_BYTES));
        relay.start(MASTER, false);
        String address = ready();
        Answer media = get(beside(address, "1.m3u8"), null);
        assertEquals(200, media.status);
        // Every line names the same piece, which only the sender reads: one name for all.
        assertTrue(media.text().startsWith("#EXTM3U\n2\n2\n2\n"));
        assertNull(reports.poll());
    }

    @Test public void aSenderThatSaysNoOrNothingEndsTheVideo() throws Exception {
        // For the video itself.
        held.put(MASTER, SenderRefusalException.Reason.TIMED_OUT);
        relay.start(MASTER, false);
        assertEquals("failed its sender did not give the video (timed out)", report());
        // Silent, as a sender is whose network is lost: not reached.
        assertEquals("what its screen says", FailureCause.UNREACHABLE, causes.poll());
    }

    /** A sender that answers no is not one that may be heard again. */
    @Test public void aSenderThatRefusesIsNotSaidUnreachable() throws Exception {
        held.put(MASTER, SenderRefusalException.Reason.REFUSED);
        relay.start(MASTER, false);
        assertEquals("failed its sender did not give the video (refused)", report());
        assertEquals("what its screen says", FailureCause.OTHER, causes.poll());
    }

    /**
     * A host that keeps the video through a failure of the network has its player ask
     * again. While nothing is given the failure is told once; what fails after the relay
     * has given again is told anew, with its own reason.
     */
    @Test public void aRelayThatGivesAgainTellsOfItsNextFailure() throws Exception {
        held.put(MASTER, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8\n");
        held.put(MEDIA, "#EXTM3U\n#EXTINF:4,\nhttp://192.168.7.20/s0.ts\n");
        relay.start(MASTER, false);
        String address = ready();
        assertEquals(200, get(beside(address, "1.m3u8"), null).status);

        // The network is lost: the sender no longer answers.
        held.put(MEDIA, SenderRefusalException.Reason.TIMED_OUT);
        assertEquals(502, get(beside(address, "1.m3u8"), null).status);
        assertEquals("failed its sender did not give resource 1 (timed out)", report());
        assertEquals(FailureCause.UNREACHABLE, causes.poll());
        assertEquals(502, get(beside(address, "1.m3u8"), null).status);
        assertEquals(502, get(beside(address, "1.m3u8"), null).status);
        assertNull("told once while nothing is given", reports.poll(200, TimeUnit.MILLISECONDS));

        // It is back, and the player is given the playlist again.
        held.put(MEDIA, "#EXTM3U\n#EXTINF:4,\nhttp://192.168.7.20/s1.ts\n");
        assertEquals(200, get(beside(address, "1.m3u8"), null).status);
        assertNull(reports.poll(200, TimeUnit.MILLISECONDS));

        // What fails from here is news again, whatever it is.
        held.put(MEDIA, 403);
        assertEquals(403, get(beside(address, "1.m3u8"), null).status);
        assertEquals("failed its sender answered 403 for resource 1", report());
        assertEquals(FailureCause.OTHER, causes.poll());
    }

    @Test public void aSenderThatAsksBeforeItOpensItsChannelIsWaitedForAMoment()
            throws Exception {
        java.util.concurrent.atomic.AtomicInteger asked =
                new java.util.concurrent.atomic.AtomicInteger();
        SenderRelay patient = new SenderRelay((address, waitMs) -> {
            if (asked.incrementAndGet() < 3) {
                throw new SenderRefusalException(SenderRefusalException.Reason.NO_CHANNEL, "");
            }
            return new SenderResource(address, 200, Map.of(),
                    "#EXTM3U\n#EXTINF:4,\nhttp://192.168.7.20/s0.ts\n"
                            .getBytes(StandardCharsets.UTF_8));
        }, (address, maxBytes) -> new WebFetch.Fetched(address, new byte[0]), ReceiverLog.NONE,
                new Relays.Host() {
            @Override public void onRelayReady(String localAddress) {
                reports.add("ready " + localAddress);
            }
            @Override public void onRelayFailed(FailureCause cause, String why) {
                reports.add("failed " + why);
            }
            @Override public void onNotOnTheWeb(FailureCause cause, String why) {}
        });
        try {
            patient.start(MASTER, false);
            ready();
            assertEquals(3, asked.get());
        } finally {
            patient.close();
        }

        // One that never opens any is given up after that moment, and no later.
        held.put(MASTER, SenderRefusalException.Reason.NO_CHANNEL);
        long before = System.nanoTime();
        relay.start(MASTER, false);
        assertEquals("failed its sender did not give the video (no channel)", report());
        long waitedMs = (System.nanoTime() - before) / 1_000_000;
        assertTrue("waited " + waitedMs + " ms", waitedMs >= SenderRelay.CHANNEL_WAIT_MS
                && waitedMs < SenderRelay.CHANNEL_WAIT_MS + 3_000);
    }

    @Test public void aRefusalForAResourceOfTheVideoEndsItToo() throws Exception {
        held.put(MASTER, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=2\nhigh.m3u8\n");
        held.put(MEDIA, 403);
        relay.start(MASTER, false);
        String address = ready();
        assertEquals(403, get(beside(address, "1.m3u8"), null).status);
        assertEquals("failed its sender answered 403 for resource 1", report());
        // Told once: the player may ask for more before it is released.
        assertEquals(404, get(beside(address, "2.m3u8"), null).status);
        assertNull(reports.poll(200, TimeUnit.MILLISECONDS));
    }

    @Test public void aPieceNobodyCanReadEndsTheVideoAndIsAskedOfNobody() throws Exception {
        // The web address of this device itself, and a file of it: the player must not
        // open them, and nothing says a sender gives what is there.
        held.put(MASTER, "#EXTM3U\n#EXTINF:4,\nhttp://127.0.0.1:8080/s0.ts\n"
                + "#EXTINF:4,\nfile:///sdcard/s1.ts\n#EXTINF:4,\nrtsp://10.0.0.1/s2\n");
        relay.start(MASTER, false);
        String address = ready();
        assertEquals("#EXTM3U\n#EXTINF:4,\n1.ts\n#EXTINF:4,\n2.ts\n#EXTINF:4,\n3\n",
                get(address, null).text());
        assertEquals(404, get(beside(address, "1.ts"), null).status);
        assertEquals("failed a playlist names an address nobody can read (http address of "
                + "the receiver itself)", report());
        assertEquals(404, get(beside(address, "2.ts"), null).status);
        assertEquals(404, get(beside(address, "3"), null).status);
        assertEquals(List.of(MASTER), askedOfSender);
        assertEquals(List.of(), fetchedFromWeb);
    }

    @Test public void aPlaylistOfTheWebNamedByTheSenderIsReadByTheRelayToo() throws Exception {
        held.put(MASTER, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\n"
                + "https://cdn.example/v/media.m3u8?sig=a|b\n");
        web.put("https://cdn.example/v/media.m3u8?sig=a|b", "#EXTM3U\n#EXTINF:4,\ns0.ts\n"
                + "#EXTINF:4,\nmlhls://localhost/a1/kept.ts\n");
        relay.start(MASTER, false);
        String address = ready();
        assertEquals("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\n1.m3u8\n",
                get(address, null).text());
        assertEquals("#EXTM3U\n#EXTINF:4,\nhttps://cdn.example/v/s0.ts\n#EXTINF:4,\n2.ts\n",
                get(beside(address, "1.m3u8"), null).text());
        assertEquals(List.of("https://cdn.example/v/media.m3u8?sig=a|b"), fetchedFromWeb);
    }

    @Test public void aVideoOfTheWebIsRelayedOnlyWhenItsPlaylistsNameWhatTheSenderReads()
            throws Exception {
        String top = "https://cdn.example/v/master.m3u8";
        web.put(top, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8\n");
        web.put("https://cdn.example/v/media.m3u8", "#EXTM3U\n#EXTINF:4,\n"
                + "mlhls://localhost/a1/kept.ts\n");
        relay.start(top, true);
        String address = ready();
        assertEquals("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\n1.m3u8\n",
                get(address, null).text());
        assertEquals("#EXTM3U\n#EXTINF:4,\n2.ts\n", get(beside(address, "1.m3u8"), null).text());
        assertEquals(List.of(), askedOfSender);
    }

    @Test public void aVideoOfTheWebThatNeedsNothingOfItsSenderIsLeftAsItsPlayerLeftIt()
            throws Exception {
        String top = "https://cdn.example/v/master.m3u8";
        web.put(top, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8\n");
        web.put("https://cdn.example/v/media.m3u8", "#EXTM3U\n#EXTINF:4,\ns0.ts\n");
        relay.start(top, true);
        assertEquals("failed its playlists name nothing only its sender reads", report());
        assertEquals(List.of(), askedOfSender);
    }

    /**
     * The player tells a playlist by its address. One of the web under an address that
     * does not say so is given to the player under a name that does, the playlists it
     * names as well; the pieces keep their web addresses, and nothing is asked of the
     * sender.
     */
    @Test public void aPlaylistOfTheWebUnderAnAddressThatDoesNotSayItIsOneIsGivenAsOne()
            throws Exception {
        String top = "https://cdn.example/v/stream?id=7";
        web.put(top, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nchunks?id=7&q=hd\n");
        web.put("https://cdn.example/v/chunks?id=7&q=hd", "#EXTM3U\n#EXTINF:4,\ns0.ts\n");
        relay.start(top, true);
        String address = ready();
        assertTrue(address, address.endsWith("/0.m3u8"));
        assertEquals("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\n1.m3u8\n",
                get(address, null).text());
        assertEquals("#EXTM3U\n#EXTINF:4,\nhttps://cdn.example/v/s0.ts\n",
                get(beside(address, "1.m3u8"), null).text());
        assertEquals(List.of(), askedOfSender);
    }

    /**
     * A link that leads to another server: the address handed over answers "elsewhere",
     * and the playlist is read there. What it names is beside the place it was read at,
     * not beside the address that was asked for; so is what the playlists it names name,
     * each of which its own server may send elsewhere again.
     */
    @Test public void whatAPlaylistNamesIsBesideWhereItsServerSentTheFetch() throws Exception {
        String top = "https://site.example/play/7";
        webSends.put(top, "https://cdn.example/a/index.m3u8");
        web.put("https://cdn.example/a/index.m3u8", "#EXTM3U\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=1\nhd/media.m3u8\n");
        webSends.put("https://cdn.example/a/hd/media.m3u8", "https://edge.example/7/list.m3u8");
        web.put("https://edge.example/7/list.m3u8", "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,"
                + "URI=\"key.bin\"\n#EXTINF:4,\ns0.ts\n#EXTINF:4,\n/other/s1.ts\n");
        relay.start(top, true);
        String address = ready();
        assertTrue(address, address.endsWith("/0.m3u8"));
        assertEquals("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\n1.m3u8\n",
                get(address, null).text());
        assertEquals("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,"
                + "URI=\"https://edge.example/7/key.bin\"\n#EXTINF:4,\n"
                + "https://edge.example/7/s0.ts\n#EXTINF:4,\nhttps://edge.example/other/s1.ts\n",
                get(beside(address, "1.m3u8"), null).text());
        assertTrue(askedOfSender.toString(), askedOfSender.isEmpty());
    }

    /** The look into the playlists of a video follows where their server sent it as well. */
    @Test public void aLookReadsThePlaylistsBesideWhereTheirServerSentTheFetch()
            throws Exception {
        String top = "https://site.example/v/master.m3u8";
        webSends.put(top, "https://cdn.example/x/master.m3u8");
        web.put("https://cdn.example/x/master.m3u8", "#EXTM3U\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8\n");
        webSends.put("https://cdn.example/x/media.m3u8", "https://edge.example/y/media.m3u8");
        web.put("https://edge.example/y/media.m3u8", "#EXTM3U\n#EXTINF:4,\n"
                + "mlhls://localhost/a1/s0.ts\n#EXTINF:4,\ns1.ts\n");
        held.put("mlhls://localhost/a1/s0.ts", new byte[] {1, 2, 3});
        relay.start(top, true);
        String address = ready();
        String media = get(beside(address, "1.m3u8"), null).text();
        assertEquals("#EXTM3U\n#EXTINF:4,\n2.ts\n#EXTINF:4,\nhttps://edge.example/y/s1.ts\n",
                media);
        assertArrayEquals(new byte[] {1, 2, 3}, get(beside(address, "2.ts"), null).body);
    }

    /** What the player takes for a playlist by its address is left to the player. */
    @Test public void anAddressSaysItIsAPlaylistWhenItHoldsTheWord() {
        assertTrue(HlsPlaylist.saysItIsOne("https://cdn.example/v/index.m3u8"));
        assertTrue(HlsPlaylist.saysItIsOne("https://cdn.example/v/stream?format=m3u8"));
        assertFalse(HlsPlaylist.saysItIsOne("https://cdn.example/v/stream"));
        assertFalse(HlsPlaylist.saysItIsOne("https://cdn.example/v/list.m3u"));
        // In capitals before a query the player of the bench did not take it for one;
        // at the end of the address it did, and nothing is lost by saying no there.
        assertFalse(HlsPlaylist.saysItIsOne("https://cdn.example/v/INDEX.M3U8?token=a"));
        assertFalse(HlsPlaylist.saysItIsOne("https://cdn.example/v/INDEX.M3U8"));
    }

    /** So a playlist under such an address is given to the player as one, like any other. */
    @Test public void aPlaylistUnderAnAddressThatSaysSoInCapitalsIsGivenAsOne()
            throws Exception {
        String top = "https://cdn.example/v/INDEX.M3U8?token=a";
        web.put(top, "#EXTM3U\n#EXTINF:4,\ns0.ts\n");
        relay.start(top, true);
        String address = ready();
        assertTrue(address, address.endsWith("/0.m3u8"));
        assertEquals("#EXTM3U\n#EXTINF:4,\nhttps://cdn.example/v/s0.ts\n",
                get(address, null).text());
    }

    /**
     * A look that finds the address answered with "not there" says so, which is more
     * than that it found nothing to relay: no player will load that video. An answer
     * that may change if asked again is not that.
     */
    @Test public void aLookSaysWhenTheWebAnswersThatTheVideoIsNotThere() throws Exception {
        webStatus.put("https://cdn.example/v/gone.mp4", 404);
        relay.start("https://cdn.example/v/gone.mp4", true);
        assertEquals("not there the video is not there: its address answers 404", report());
        assertEquals("what its screen says", FailureCause.NOT_FOUND, causes.poll());
    }

    @Test public void anAnswerThatMayChangeIsNotThatTheVideoIsNotThere() throws Exception {
        webStatus.put("https://cdn.example/v/busy.mp4", 503);
        relay.start("https://cdn.example/v/busy.mp4", true);
        assertEquals("failed the video is not there: its address answers 503", report());
        assertEquals("what its screen says", FailureCause.UNREACHABLE, causes.poll());
        assertFalse(new WebFetch.AnsweredException(429).saysNotThere());
        assertFalse(new WebFetch.AnsweredException(408).saysNotThere());
        assertFalse(new WebFetch.AnsweredException(302).saysNotThere());
        assertTrue(new WebFetch.AnsweredException(403).saysNotThere());
        assertTrue(new WebFetch.AnsweredException(410).saysNotThere());
    }

    /**
     * A fetch that reaches no server is the network's doing, and the viewer is told so:
     * the relay passes on why its fetch failed, as the player does for its own.
     */
    @Test public void aFetchThatReachesNoServerIsSaidUnreachable() throws Exception {
        webLost.put("https://cdn.example/v/far.m3u8",
                new java.net.UnknownHostException("cdn.example"));
        relay.start("https://cdn.example/v/far.m3u8", true);
        assertEquals("failed the video cannot be fetched from the web: UnknownHostException", report());
        assertEquals("what its screen says", FailureCause.UNREACHABLE, causes.poll());
    }

    /** A master of the web that names {@code variants} playlists after one of sound. */
    private String masterOfTheWeb(int variants) {
        StringBuilder master = new StringBuilder("#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,"
                + "GROUP-ID=\"a\",NAME=\"fr\",URI=\"audio.m3u8\"\n");
        web.put("https://cdn.example/v/audio.m3u8", "#EXTM3U\n#EXTINF:4,\na0.aac\n");
        for (int i = 1; i <= variants; i++) {
            master.append("#EXT-X-STREAM-INF:BANDWIDTH=").append(i).append("000\nv").append(i)
                    .append(".m3u8\n");
            web.put("https://cdn.example/v/v" + i + ".m3u8", "#EXTM3U\n#EXTINF:4,\ns0.ts\n");
        }
        web.put("https://cdn.example/v/master.m3u8", master.toString());
        return "https://cdn.example/v/master.m3u8";
    }

    @Test public void everyPlaylistAVideoOfTheWebNamesIsLookedIntoNotTheFirstFewOnly()
            throws Exception {
        // The player chooses the playlist it plays, and nothing here knows which: the one
        // whose key only the sender reads may be the last named. Measured before this:
        // with the key in the fourth or the fifth, the look read three and found nothing.
        String top = masterOfTheWeb(5);
        web.put("https://cdn.example/v/v5.m3u8", "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,"
                + "URI=\"appkey://keys/1\"\n#EXTINF:4,\ns0.ts\n");
        relay.start(top, true);
        ready();
        // The look ends with the first playlist that names what only the sender reads:
        // one already handed to a looker may still be read after the relay is ready.
        synchronized (fetchedFromWeb) {
            assertTrue(fetchedFromWeb.toString(),
                    fetchedFromWeb.contains("https://cdn.example/v/v5.m3u8"));
        }
        assertEquals(List.of(), askedOfSender);
    }

    @Test public void aLookThatFindsNothingHasReadEveryPlaylistTheVideoNamesItsSoundToo()
            throws Exception {
        // Nothing names what only the sender reads: the look says so once it has read
        // every playlist named, each once, the one of the sound with the others.
        String top = masterOfTheWeb(5);
        relay.start(top, true);
        assertEquals("failed its playlists name nothing only its sender reads", report());
        synchronized (fetchedFromWeb) {
            assertEquals(fetchedFromWeb.toString(), 7, fetchedFromWeb.size());
            assertTrue(fetchedFromWeb.contains("https://cdn.example/v/v5.m3u8"));
            assertTrue(fetchedFromWeb.contains("https://cdn.example/v/audio.m3u8"));
        }
        assertEquals(List.of(), askedOfSender);
    }

    @Test public void theLookIsBoundedInWhatItReadsAndInTime() throws Exception {
        // More playlists than a video names: the first ones are read, and no more.
        String top = masterOfTheWeb(SenderRelay.MAX_LOOKS + 6);
        web.put("https://cdn.example/v/v" + (SenderRelay.MAX_LOOKS + 6) + ".m3u8",
                "#EXTM3U\n#EXTINF:4,\nmlhls://localhost/a1/kept.ts\n");
        relay.start(top, true);
        assertEquals("failed its playlists name nothing only its sender reads", report());
        synchronized (fetchedFromWeb) {
            assertEquals(1 + SenderRelay.MAX_LOOKS, fetchedFromWeb.size());
        }
        assertTrue(log.toString(), log.toString().contains("Relay: the video names "
                + (SenderRelay.MAX_LOOKS + 7) + " playlists; the first " + SenderRelay.MAX_LOOKS
                + " are looked into"));
    }

    @Test public void aSlowWebDoesNotMakeTheLookAsLongAsItsPlaylistsAreMany() throws Exception {
        String top = masterOfTheWeb(11);
        web.put("https://cdn.example/v/v11.m3u8",
                "#EXTM3U\n#EXTINF:4,\nmlhls://localhost/a1/kept.ts\n");
        webDelayMs = 500;
        long before = System.nanoTime();
        relay.start(top, true);
        ready();
        long tookMs = (System.nanoTime() - before) / 1_000_000;
        // Thirteen fetches of half a second: 6.5 s one after the other, 2 s four at a time.
        assertTrue("took " + tookMs + " ms", tookMs < 4_500);
    }

    @Test public void aFileThatIsNoPlaylistIsNotLookedInto() throws Exception {
        web.put("https://cdn.example/v/film.mp4", "\u0000\u0000\u0000 ftypisom");
        relay.start("https://cdn.example/v/film.mp4", true);
        assertEquals("failed its playlists name nothing only its sender reads", report());
    }

    @Test public void aSmallFileOnlyTheSenderReadsIsServedWholeFromTheRelay() throws Exception {
        byte[] film = new byte[50_000];
        film[4] = 'f';
        held.put("mlhls://localhost/a1/film.mp4", film);
        relay.start("mlhls://localhost/a1/film.mp4", false);
        String address = ready();
        assertTrue(address, address.endsWith("/0.mp4"));
        assertArrayEquals(film, get(address, null).body);
        assertEquals(206, get(address, "bytes=0-1").status);
        // Asked of the sender once: the player moves in it as it likes.
        assertEquals(1, askedOfSender.size());
    }

    // ---- A sender that says a resource is elsewhere ----

    @Test public void aRedirectKeepsTheHostAndUrlPrefixOutOfTheJournal() throws Exception {
        holdOnePlaylistOfOnePiece();
        String host = "fixture-host.invalid";
        String web = "https://" + host + "/segment.ts";
        held.put(PIECE, elsewhere(302, web));
        relay.start(MASTER, false);
        String address = ready();
        get(beside(address, "1.m3u8"), null);
        assertEquals(sentTo(web), raw("GET", beside(address, "2"), null));
        assertFalse("The relay journal exposed the host", log.toString().contains(host));
    }

    @Test public void aWebFetchErrorKeepsTheHostOutOfTheJournal() throws Exception {
        String host = "fixture-host.invalid";
        String web = "https://" + host + "/master.m3u8";
        held.put(MASTER, elsewhere(302, web));
        webLost.put(web, new java.net.UnknownHostException(host));
        relay.start(MASTER, false);
        assertTrue("The fetch was expected to fail", report().startsWith("failed "));
        assertTrue("The network error was expected in the journal",
                log.stream().anyMatch(line -> line.contains("cannot be fetched")));
        assertFalse("The network error exposed the host", log.toString().contains(host));
    }

    /** A master with one playlist, as the measured sender names its own. */
    private static final String ITAG = "mlhls://localhost/itag/234/mediadata.m3u8";
    private static final String PIECE = "mlhls://localhost/itag/234/s/0/6006/slices%3D0-163158/0";

    private void holdOnePlaylistOfOnePiece() {
        held.put(MASTER, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\n" + ITAG + "\n");
        held.put(ITAG, "#EXTM3U\n#EXTINF:5,\ns/0/6006/slices%3D0-163158/0\n#EXT-X-ENDLIST\n");
    }

    @Test public void aPieceItsSenderSaysIsOnTheWebIsFetchedThereByThePlayer() throws Exception {
        // The sender returns playlists and answers the piece request with status
        // 302, no data, and one header: Location, an https address of 1198 to 1256
        // characters. The player of the platform, answered 302 with that address, fetched
        // the piece and played. The address here is made up to one of those lengths, on a
        // server of this test, with what lets one fetch it in its path and in its query.
        byte[] piece = new byte[40_000];
        for (int i = 0; i < piece.length; i++) piece[i] = (byte) (i * 7);
        List<String> askedOfWeb = new ArrayList<>();
        java.net.ServerSocket cdn = new java.net.ServerSocket(0, 8,
                java.net.InetAddress.getByAddress(new byte[] {127, 0, 0, 1}));
        Thread serving = new Thread(() -> {
            while (true) {
                try (java.net.Socket socket = cdn.accept()) {
                    StringBuilder head = new StringBuilder();
                    while (!head.toString().endsWith("\r\n\r\n")) {
                        int next = socket.getInputStream().read();
                        if (next < 0) break;
                        head.append((char) next);
                    }
                    String range = null;
                    for (String line : head.toString().split("\r\n")) {
                        if (line.startsWith("Range: ")) range = line.substring(7);
                    }
                    synchronized (askedOfWeb) {
                        askedOfWeb.add(head.toString().split(" ")[1] + " " + range);
                    }
                    int from = 0;
                    int to = piece.length - 1;
                    if (range != null) {
                        String[] ends = range.substring("bytes=".length()).split("-");
                        from = Integer.parseInt(ends[0]);
                        to = Integer.parseInt(ends[1]);
                    }
                    java.io.OutputStream out = socket.getOutputStream();
                    out.write(((range == null ? "HTTP/1.1 200 OK\r\n"
                            : "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes " + from
                                    + "-" + to + "/" + piece.length + "\r\n")
                            + "Content-Length: " + (to - from + 1)
                            + "\r\nConnection: close\r\n\r\n")
                            .getBytes(StandardCharsets.ISO_8859_1));
                    out.write(piece, from, to - from + 1);
                    out.flush();
                } catch (IOException | RuntimeException over) {
                    if (cdn.isClosed()) return;
                }
            }
        }, "test-web");
        serving.setDaemon(true);
        serving.start();
        try {
            String start = "http://rr4---sn-test.cdn.example:" + cdn.getLocalPort();
            String path = "/videoplayback/expire/1763236800/sig/";
            String query = "?itag=234&slices=0-738,1754624-1864981&lsig=tokenInTheQuery";
            String web = start + path
                    + "t".repeat(1232 - start.length() - path.length() - query.length())
                    + query;
            assertEquals(1232, web.length());
            holdOnePlaylistOfOnePiece();
            held.put(PIECE, elsewhere(302, web));

            relay.start(MASTER, false);
            String address = ready();
            assertEquals("#EXTM3U\n#EXTINF:5,\n2\n#EXT-X-ENDLIST\n",
                    get(beside(address, "1.m3u8"), null).text());

            // The player is told where the piece is, and nothing else: whole, or for the
            // part it asks for, which is not answered here but left to the request it
            // then makes.
            assertEquals(sentTo(web), raw("GET", beside(address, "2"), null));
            assertEquals(sentTo(web), raw("GET", beside(address, "2"), "bytes=100-199"));
            assertEquals(sentTo(web), raw("GET", beside(address, "2"), "bytes=40000-"));
            assertEquals(sentTo(web), raw("HEAD", beside(address, "2"), null));

            // The request a player then makes, with the part it asked for: the name of
            // the web stands for this machine, as a name of the web stands for a server.
            Answer sent = get(beside(address, "2"), "bytes=100-199");
            assertEquals(302, sent.status);
            URL there = new URL(web);
            Answer part = get("http://127.0.0.1:" + there.getPort() + there.getFile(),
                    "bytes=100-199");
            assertEquals(206, part.status);
            assertEquals("bytes 100-199/40000", part.range);
            assertArrayEquals(java.util.Arrays.copyOfRange(piece, 100, 200), part.body);
            assertEquals(List.of(there.getFile() + " bytes=100-199"), askedOfWeb);

            // The sender is asked each time the player asks: what it names may not last.
            assertEquals(List.of(MASTER, ITAG, PIECE, PIECE, PIECE, PIECE, PIECE),
                    askedOfSender);
            assertEquals(List.of(), askedWhereSent);
            // The relay fetched nothing: a piece is the player's to fetch.
            assertEquals(List.of(), fetchedFromWeb);
            assertNull("nothing failed", reports.poll());

            // The redirect decision and the address shape are reported separately.
            assertTrue(log.toString(), log.contains("Relay: resource 2 is elsewhere, says its "
                    + "sender (302): its player is sent there"));
            // And its shape: the names its path and its query give, never what follows them.
            assertTrue(log.toString(), log.contains("Relay: where its sender says resource 2 "
                    + "is: http, 5 steps "
                    + "in its path named videoplayback/expire/sig, a query of 3 parameters "
                    + "[itag, slices, lsig], 0 '%', 1232 characters"));
            assertFalse(log.toString(), log.toString().contains("tttt"));
            assertFalse(log.toString(), log.toString().contains("1763236800"));
            assertFalse(log.toString(), log.toString().contains("tokenInTheQuery"));
            assertFalse(log.toString(), log.toString().contains("1754624"));
        } finally {
            cdn.close();
        }
    }

    @Test public void everyStatusThatSaysElsewhereIsFollowedWhateverTheCaseOfItsHeader()
            throws Exception {
        holdOnePlaylistOfOnePiece();
        relay.start(MASTER, false);
        String address = ready();
        get(beside(address, "1.m3u8"), null);
        String web = "https://cdn.example/v/s0.ts?sig=a|b";
        for (int status : new int[] {301, 302, 303, 307, 308}) {
            held.put(PIECE, new SenderResource(PIECE, status, Map.of("LOCATION", web),
                    new byte[0]));
            // Always 302: the one status the player of the platform was seen to follow.
            assertEquals("status " + status, sentTo(web), raw("GET", beside(address, "2"), null));
            held.put(PIECE, new SenderResource(PIECE, status, Map.of("location", " " + web
                    + " "), new byte[0]));
            assertEquals("status " + status, sentTo(web), raw("GET", beside(address, "2"), null));
        }
        assertNull("nothing failed", reports.poll());

        // A status that sends nowhere is the refusal it was, with a Location or without.
        held.put(PIECE, elsewhere(304, web));
        assertEquals(502, get(beside(address, "2"), null).status);
        assertEquals("failed its sender answered 304 for resource 2", report());
    }

    @Test public void aPlaylistItsSenderSaysIsOnTheWebIsReadThereAndItsNamesAreRelativeToIt()
            throws Exception {
        // Not measured: the sender that was measured gives its playlists.
        held.put(MASTER, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8\n");
        String web = "https://cdn.example/v/tokenInThePath/media.m3u8?sig=tokenInTheQuery";
        held.put(MEDIA, elsewhere(302, web));
        this.web.put(web, "#EXTM3U\n#EXTINF:4,\ns0.ts\n#EXTINF:4,\n../other/s1.ts?x=1\n"
                + "#EXTINF:4,\nmlhls://localhost/a1/kept.ts\n#EXTINF:4,\n/top.ts\n");
        relay.start(MASTER, false);
        String address = ready();

        // Read by the relay, which gives it as any playlist: the pieces of the web under
        // their own addresses, resolved against the address the sender gave and not the
        // one the playlist was named by; the piece only the sender reads under a name of
        // the relay.
        Answer media = get(beside(address, "1.m3u8"), null);
        assertEquals(200, media.status);
        assertEquals("application/vnd.apple.mpegurl", media.type);
        assertEquals("#EXTM3U\n#EXTINF:4,\nhttps://cdn.example/v/tokenInThePath/s0.ts\n"
                + "#EXTINF:4,\nhttps://cdn.example/v/other/s1.ts?x=1\n#EXTINF:4,\n2.ts\n"
                + "#EXTINF:4,\nhttps://cdn.example/top.ts\n", media.text());
        assertEquals(List.of(MASTER, MEDIA), askedOfSender);
        assertEquals(List.of(web), fetchedFromWeb);
        assertTrue(log.toString(), log.contains("Relay: resource 1 is elsewhere, says its "
                + "sender (302): it is read there"));
        assertTrue(log.toString(), log.contains("Relay: playlist 1 read from the web: 114 "
                + "bytes, 0 playlists and 1 pieces to ask for here"));
        assertFalse(log.toString(), log.toString().contains("tokenIn"));
        assertNull("nothing failed", reports.poll());
    }

    @Test public void aPlaylistSentElsewhereTwiceIsReadWhereTheWebSentTheFetch()
            throws Exception {
        // The sender says the playlist is on the web, and the server of that address
        // sends the fetch to another: what the playlist names is beside the last one.
        held.put(MASTER, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8\n");
        String link = "https://link.example/go/tokenInThePath?to=media";
        String there = "https://cdn.example/v/media.m3u8";
        held.put(MEDIA, elsewhere(302, link));
        webSends.put(link, there);
        this.web.put(there, "#EXTM3U\n#EXTINF:4,\ns0.ts\n");
        relay.start(MASTER, false);
        String address = ready();
        assertEquals("#EXTM3U\n#EXTINF:4,\nhttps://cdn.example/v/s0.ts\n",
                get(beside(address, "1.m3u8"), null).text());
        assertEquals(List.of(link), fetchedFromWeb);
        assertTrue(log.toString(), log.contains("Relay: resource 1 is elsewhere, says its "
                + "sender (302): it is read there"));
        assertTrue(log.toString(), log.contains("Relay: playlist 1 read from the web, where "
                + "its server sent: 25 bytes, 0 playlists and 0 pieces to ask for here"));
        assertNull("nothing failed", reports.poll());
    }

    @Test public void theVideoItselfMayBeElsewhereAndIsReadThereAsAPlaylist() throws Exception {
        String web = "https://cdn.example/v/master.m3u8?sig=tokenInTheQuery";
        held.put(MASTER, elsewhere(307, web));
        this.web.put(web, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nlow/media.m3u8\n");
        this.web.put("https://cdn.example/v/low/media.m3u8",
                "#EXTM3U\n#EXTINF:4,\ns0.ts\n");
        relay.start(MASTER, false);
        String address = ready();
        assertTrue(address, address.endsWith("/0.m3u8"));
        assertEquals("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\n1.m3u8\n",
                get(address, null).text());
        assertEquals("#EXTM3U\n#EXTINF:4,\nhttps://cdn.example/v/low/s0.ts\n",
                get(beside(address, "1.m3u8"), null).text());
        assertEquals(List.of(MASTER), askedOfSender);
        assertTrue(log.toString(), log.contains("Relay: the video is elsewhere, says its "
                + "sender (307): it is read there"));
        assertNull("nothing failed", reports.poll());
    }

    @Test public void anAddressOnlyTheSenderReadsGivenForAnotherIsAskedOfTheSenderInItsTurn()
            throws Exception {
        // Not measured: the sender that was measured names the web.
        holdOnePlaylistOfOnePiece();
        String moved = "mlhls://localhost/moved/tokenInThePath/0?sig=tokenInTheQuery";
        held.put(PIECE, elsewhere(302, moved));
        byte[] piece = new byte[5_000];
        for (int i = 0; i < piece.length; i++) piece[i] = (byte) (i * 3);
        held.put(moved, piece);
        relay.start(MASTER, false);
        String address = ready();
        get(beside(address, "1.m3u8"), null);

        // The piece comes from the relay, as one the sender gives at once does.
        Answer whole = get(beside(address, "2"), null);
        assertEquals(200, whole.status);
        assertArrayEquals(piece, whole.body);
        Answer part = get(beside(address, "2"), "bytes=10-19");
        assertEquals(206, part.status);
        assertArrayEquals(java.util.Arrays.copyOfRange(piece, 10, 20), part.body);
        assertEquals(List.of(MASTER, ITAG, PIECE, moved, PIECE, moved), askedOfSender);
        // Asked as an address the sender gave, of which the log says less than of one a
        // playlist names.
        assertEquals(List.of(moved, moved), askedWhereSent);
        assertTrue(log.toString(), log.contains("Relay: resource 2 is elsewhere, says its "
                + "sender (302): its sender is asked for that one"));
        assertFalse(log.toString(), log.toString().contains("tokenIn"));

        // A name without a host is one of the place that was asked; and from an address
        // of the sender the way may still lead to the web, where the player goes.
        held.put(PIECE, elsewhere(302, "/again/0"));
        held.put("mlhls://localhost/again/0", elsewhere(301, "https://cdn.example/v/0.ts"));
        assertEquals(sentTo("https://cdn.example/v/0.ts"), raw("GET", beside(address, "2"), null));
        assertEquals("mlhls://localhost/again/0", askedOfSender.get(askedOfSender.size() - 1));
        assertEquals(List.of(), fetchedFromWeb);
        assertNull("nothing failed", reports.poll());
    }

    @Test public void aPlaylistAtAnotherAddressOfItsSenderNamesWhatIsBesideThatAddress()
            throws Exception {
        // Not measured. The sender says the playlist is at another address of its own:
        // what the playlist names is beside the address it was read at, and not beside
        // the one the master named it by.
        held.put(MASTER, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8\n");
        String moved = "mlhls://localhost/moved/x/list.m3u8";
        held.put(MEDIA, elsewhere(302, moved));
        held.put(moved, "#EXTM3U\n#EXTINF:4,\ns0.ts\n#EXTINF:4,\n../y/s1.ts\n#EXT-X-ENDLIST\n");
        byte[] piece = {1, 2, 3, 4};
        held.put("mlhls://localhost/moved/x/s0.ts", piece);
        held.put("mlhls://localhost/moved/y/s1.ts", new byte[] {5, 6});
        relay.start(MASTER, false);
        String address = ready();

        assertEquals("#EXTM3U\n#EXTINF:4,\n2.ts\n#EXTINF:4,\n3.ts\n#EXT-X-ENDLIST\n",
                get(beside(address, "1.m3u8"), null).text());
        assertArrayEquals(piece, get(beside(address, "2.ts"), null).body);
        assertArrayEquals(new byte[] {5, 6}, get(beside(address, "3.ts"), null).body);
        assertEquals(List.of(MASTER, MEDIA, moved, "mlhls://localhost/moved/x/s0.ts",
                "mlhls://localhost/moved/y/s1.ts"), askedOfSender);
        assertEquals(List.of(), fetchedFromWeb);
        assertTrue(log.toString(), log.contains("Relay: playlist 1 read through the sender: "
                + "62 bytes, 0 playlists and 2 pieces to ask for here"));
        assertNull("nothing failed", reports.poll());
    }

    @Test public void whatIsNamedBesideAnAddressTheSenderGaveIsAskedAsOneTheSenderGave()
            throws Exception {
        // Not measured. An address the sender gave carries tokens anywhere, in its path
        // as well, and a name beside it has that path: the log is to say no more of
        // such a name than of the address itself, so it is asked as the address was.
        held.put(MASTER, elsewhere(302,
                "mlhls://localhost/moved/tokenInThePath/master.m3u8?sig=tokenInTheQuery"));
        String master = "mlhls://localhost/moved/tokenInThePath/master.m3u8?sig=tokenInTheQuery";
        String media = "mlhls://localhost/moved/tokenInThePath/low/media.m3u8";
        String piece = "mlhls://localhost/moved/tokenInThePath/low/s0.ts";
        held.put(master, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nlow/media.m3u8\n");
        held.put(media, "#EXTM3U\n#EXTINF:4,\ns0.ts\n#EXT-X-ENDLIST\n");
        held.put(piece, new byte[] {7, 8, 9});
        relay.start(MASTER, false);
        String address = ready();
        assertEquals("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\n1.m3u8\n",
                get(address, null).text());
        assertEquals("#EXTM3U\n#EXTINF:4,\n2.ts\n#EXT-X-ENDLIST\n",
                get(beside(address, "1.m3u8"), null).text());
        assertArrayEquals(new byte[] {7, 8, 9}, get(beside(address, "2.ts"), null).body);

        // The playlist beside the address the sender gave, and the piece beside that
        // playlist in its turn: neither is asked as an address a playlist names.
        assertEquals(List.of(MASTER, master, media, piece), askedOfSender);
        assertEquals(List.of(master, media, piece), askedWhereSent);
        assertFalse(log.toString(), log.toString().contains("tokenIn"));
        assertNull("nothing failed", reports.poll());

        // The video asked for again is asked by the address it was handed over under,
        // which is no address the sender gave in an answer.
        get(address, null);
        assertEquals(List.of(MASTER, master, media, piece, MASTER, master), askedOfSender);
        assertEquals(List.of(master, media, piece, master), askedWhereSent);
    }

    @Test public void whatAPlaylistTheSenderGaveAtOnceNamesIsAskedAsAPlaylistNamesIt()
            throws Exception {
        // As the sender that was measured does: nothing was said to be elsewhere, and
        // the log names what is asked for as it did before.
        holdOnePlaylistOfOnePiece();
        held.put(PIECE, new byte[] {1});
        relay.start(MASTER, false);
        String address = ready();
        get(beside(address, "1.m3u8"), null);
        assertArrayEquals(new byte[] {1}, get(beside(address, "2"), null).body);
        assertEquals(List.of(MASTER, ITAG, PIECE), askedOfSender);
        assertEquals(List.of(), askedWhereSent);
    }

    /** The sender says each of {@code count} addresses is at the next; the first of them. */
    private String chain(int count) {
        for (int i = 0; i < count; i++) {
            held.put(i == 0 ? PIECE : "mlhls://localhost/turn/" + i,
                    elsewhere(302, "mlhls://localhost/turn/" + (i + 1)));
        }
        return "mlhls://localhost/turn/" + count;
    }

    @Test public void aSenderThatSendsElsewhereWithoutEndIsAskedSixTimesAndTheVideoEnds()
            throws Exception {
        holdOnePlaylistOfOnePiece();
        // In a circle: the piece is at the other address, which is at the first.
        held.put(PIECE, elsewhere(302, "mlhls://localhost/turn/1"));
        held.put("mlhls://localhost/turn/1", elsewhere(302, PIECE));
        relay.start(MASTER, false);
        String address = ready();
        get(beside(address, "1.m3u8"), null);
        assertEquals(502, get(beside(address, "2"), null).status);
        assertEquals("failed its sender said more than 5 times in a row that resource 2 is "
                + "elsewhere", report());
        assertEquals(List.of(MASTER, ITAG, PIECE, "mlhls://localhost/turn/1", PIECE,
                "mlhls://localhost/turn/1", PIECE, "mlhls://localhost/turn/1"), askedOfSender);
        assertEquals(1 + SenderRelay.MAX_TURNS, askedOfSender.size() - 2);
    }

    @Test public void asManyTurnsAsASenderMayTakeStillGiveTheResourceWithinOneWait()
            throws Exception {
        holdOnePlaylistOfOnePiece();
        held.put(chain(SenderRelay.MAX_TURNS), new byte[] {1, 2, 3});
        relay.start(MASTER, false);
        String address = ready();
        get(beside(address, "1.m3u8"), null);
        synchronized (askedOfSender) {
            waits.clear();
        }
        senderDelayMs = 100;
        assertArrayEquals(new byte[] {1, 2, 3}, get(beside(address, "2"), null).body);
        assertNull("nothing failed", reports.poll());

        // The first request may wait as any does. From its answer on the sender has one
        // such wait for all that follows: each request is allowed what is left of it.
        List<Long> allowed;
        synchronized (askedOfSender) {
            allowed = new ArrayList<>(waits);
        }
        assertEquals(1 + SenderRelay.MAX_TURNS, allowed.size());
        assertEquals(SenderRelay.WAIT_MS, (long) allowed.get(0));
        for (int turn = 1; turn < allowed.size(); turn++) {
            long most = SenderRelay.WAIT_MS - 100L * (turn - 1);
            assertTrue("turn " + turn + " may wait " + allowed.get(turn) + " ms of " + allowed,
                    allowed.get(turn) <= most && allowed.get(turn) > most - 5_000);
        }
    }

    @Test public void anAddressNobodyCanReadGivenByTheSenderEndsTheVideo() throws Exception {
        holdOnePlaylistOfOnePiece();
        // This device itself: the player must not open it, and no sender is asked for it.
        held.put(PIECE, elsewhere(302, "http://127.0.0.1:8080/tokenInThePath/0.ts"));
        relay.start(MASTER, false);
        String address = ready();
        get(beside(address, "1.m3u8"), null);
        assertEquals(404, get(beside(address, "2"), null).status);
        assertEquals("failed its sender says resource 2 is at an address nobody can read "
                + "(http address of the receiver itself)", report());
        assertEquals(List.of(MASTER, ITAG, PIECE), askedOfSender);
        assertEquals(List.of(), fetchedFromWeb);
        assertTrue(log.toString(), log.contains("Relay: resource 2 is elsewhere, says its "
                + "sender (302): nobody can read that"));
    }

    @Test public void aFileOfTheDeviceGivenByTheSenderForAPlaylistEndsTheVideoToo()
            throws Exception {
        held.put(MASTER, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8\n");
        held.put(MEDIA, elsewhere(302, "file:///sdcard/media.m3u8"));
        relay.start(MASTER, false);
        String address = ready();
        assertEquals(404, get(beside(address, "1.m3u8"), null).status);
        assertEquals("failed its sender says resource 1 is at an address nobody can read "
                + "(scheme \"file\")", report());
        assertEquals(List.of(MASTER, MEDIA), askedOfSender);
        assertEquals(List.of(), fetchedFromWeb);
    }

    @Test public void aSenderThatSaysElsewhereWithoutSayingWhereEndsTheVideo() throws Exception {
        holdOnePlaylistOfOnePiece();
        held.put(PIECE, elsewhere(302, null));
        relay.start(MASTER, false);
        String address = ready();
        get(beside(address, "1.m3u8"), null);
        assertEquals(502, get(beside(address, "2"), null).status);
        assertEquals("failed its sender answered 302 for resource 2 without saying where it "
                + "is", report());
        assertEquals(List.of(MASTER, ITAG, PIECE), askedOfSender);
    }

    @Test public void aLocationThatSaysNothingIsNoPlaceEither() throws Exception {
        held.put(MASTER, elsewhere(302, "  "));
        relay.start(MASTER, false);
        assertEquals("failed its sender answered 302 for the video without saying where it "
                + "is", report());
    }

    @Test public void anAddressThatWouldWriteALineOfItsOwnToThePlayerIsNotWritten()
            throws Exception {
        // The query of an address is not looked at by what tells who reads it; written
        // as it is in the head of an answer, a line break in it would start a header of
        // the sender's making.
        holdOnePlaylistOfOnePiece();
        held.put(PIECE, elsewhere(302, "https://cdn.example/0.ts?a=1\r\nSet-Cookie: made=up"));
        relay.start(MASTER, false);
        String address = ready();
        get(beside(address, "1.m3u8"), null);
        String answer = raw("GET", beside(address, "2"), null);
        assertTrue(answer, answer.startsWith("HTTP/1.1 502 "));
        assertFalse(answer, answer.contains("Set-Cookie"));
        assertEquals("failed its sender says resource 2 is at an address that cannot be "
                + "written to its player", report());
    }

    @Test public void theLogDoesNotSayAPlayerIsSentWhereTheAddressCannotBeWrittenToIt()
            throws Exception {
        holdOnePlaylistOfOnePiece();
        relay.start(MASTER, false);
        String address = ready();
        get(beside(address, "1.m3u8"), null);
        // The first refusal ends the video and is the only one reported; the line that
        // says where the sender sent is written each time, and says what was done.
        for (String unwritable : List.of("https://cdn.example/\u00e9",
                "https://cdn.example/x?a=1 b")) {
            held.put(PIECE, elsewhere(302, unwritable));
            String answer = raw("GET", beside(address, "2"), null);
            assertTrue(answer, answer.startsWith("HTTP/1.1 502 "));
            assertFalse(answer, answer.contains("Location"));
            assertTrue(log.toString(), log.contains("Relay: resource 2 is elsewhere, says its "
                    + "sender (302): it cannot be written to its player"));
        }
        assertFalse(log.toString(), log.toString().contains("its player is sent there"));
        assertEquals("failed its sender says resource 2 is at an address that cannot be "
                + "written to its player", report());
        assertNull("one report", reports.poll());
    }

    @Test public void theRelayListensOnTheLoopbackAddressAndOnNoOther() throws Exception {
        held.put(MASTER, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8\n");
        relay.start(MASTER, false);
        String address = ready();
        assertTrue(String.valueOf(relay.listensOn()), relay.listensOn().isLoopbackAddress());

        // And a device of the network finds nobody at that port: tried on every other
        // address this machine has, when it has one.
        int port = new URL(address).getPort();
        for (java.net.NetworkInterface network
                : java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) {
            if (!network.isUp() || network.isLoopback()) continue;
            for (java.net.InetAddress local : java.util.Collections.list(
                    network.getInetAddresses())) {
                if (!(local instanceof java.net.Inet4Address) || local.isLoopbackAddress()) {
                    continue;
                }
                try (java.net.Socket socket = new java.net.Socket()) {
                    socket.connect(new java.net.InetSocketAddress(local, port), 1_000);
                    throw new AssertionError("the relay answers on " + local);
                } catch (IOException nobodyThere) {
                    // Refused, which is what a device of the network gets.
                }
            }
        }
    }

    @Test public void closingTheRelayEndsItsServer() throws Exception {
        held.put(MASTER, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8\n");
        relay.start(MASTER, false);
        String address = ready();
        relay.close();
        try {
            get(address, null);
            throw new AssertionError("the relay still answers");
        } catch (IOException refused) {
            // Nobody listens any more.
        }
        relay.close();
        assertFalse(log.toString(), log.toString().contains("failed"));
    }

    @Test public void theEndOfANameTellsAPlayerTheKindOfAPiece() {
        assertEquals(".ts", SenderRelay.suffix("mlhls://localhost/a/s0.ts?x=1.5"));
        assertEquals(".mp4", SenderRelay.suffix("http://h/a.b/init.mp4#f"));
        assertEquals("", SenderRelay.suffix("mlhls://localhost/a/segment"));
        assertEquals("", SenderRelay.suffix("mlhls://local.host/segment"));
        assertEquals("", SenderRelay.suffix("mlhls://localhost/a/s0.t-s"));
        assertEquals("", SenderRelay.suffix("mlhls://localhost/a/s0.toolong"));
    }
}
