package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderResource;
import tv.mooncast.receiver.airplay.SenderResources;

/**
 * How long the relay holds the names it gives its player ({@link RelayNames}), asked as a
 * player asks, of a real server on the loopback address, with a clock the test sets.
 */
public class SenderRelayNamesTest {
    private static final String MASTER = "mlhls://localhost/master.m3u8";
    private static final String LIVE = "mlhls://localhost/live.m3u8";

    @Rule public final Timeout limit = Timeout.seconds(60);

    /** What the sender holds: a text, or a status alone. */
    private final Map<String, Object> held = new ConcurrentHashMap<>();
    /** Where the sender says what it holds at an address is, in a header Location. */
    private final Map<String, String> locations = new ConcurrentHashMap<>();
    private final List<String> askedOfSender = Collections.synchronizedList(new ArrayList<>());
    private final List<String> log = Collections.synchronizedList(new ArrayList<>());
    private final LinkedBlockingQueue<String> reports = new LinkedBlockingQueue<>();
    private final AtomicLong now = new AtomicLong(1_000);
    private final SenderResources sender = new SenderResources() {
        @Override public SenderResource fetch(String address, long waitMs) {
            askedOfSender.add(address);
            String location = locations.get(address);
            if (location != null) {
                return new SenderResource(address, 302, Map.of("Location", location),
                        new byte[0]);
            }
            Object found = held.get(address);
            if (found instanceof Integer) {
                return new SenderResource(address, (Integer) found, Map.of(), new byte[0]);
            }
            if (found == null) return new SenderResource(address, 404, Map.of(), new byte[0]);
            return new SenderResource(address, 200, Map.of(),
                    ((String) found).getBytes(StandardCharsets.UTF_8));
        }

        @Override public SenderResource fetchWhereSent(String address, long waitMs) {
            return fetch(address, waitMs);
        }
    };
    private final SenderRelay relay = new SenderRelay(sender, (address, maxBytes) -> {
        throw new IOException("no web here");
    }, new ReceiverLog() {
        @Override public void info(String message) { log.add(message); }
        @Override public void warn(String message, Throwable cause) { log.add(message); }
    }, new Relays.Host() {
        @Override public void onRelayReady(String localAddress) {
            reports.add("ready " + localAddress);
        }
        @Override public void onRelayFailed(FailureCause cause, String why) {
            reports.add("failed " + cause + " " + why);
        }
        @Override public void onNotOnTheWeb(FailureCause cause, String why) {
            reports.add("not there " + why);
        }
    }, now::get);

    @After public void stop() {
        relay.close();
    }

    /** The address the relay gives the player once it is ready. */
    private String ready() throws Exception {
        String report = reports.poll(10, TimeUnit.SECONDS);
        assertNotNull("the relay reported nothing", report);
        assertTrue(report + "\n" + log, report.startsWith("ready "));
        return report.substring("ready ".length());
    }

    private static int status(String address) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setInstanceFollowRedirects(false);
        try {
            return connection.getResponseCode();
        } finally {
            connection.disconnect();
        }
    }

    private static String text(String address) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setInstanceFollowRedirects(false);
        try (InputStream in = connection.getInputStream()) {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            byte[] block = new byte[8192];
            for (int n = in.read(block); n >= 0; n = in.read(block)) body.write(block, 0, n);
            return body.toString("UTF-8");
        } finally {
            connection.disconnect();
        }
    }

    /** The address of the relay for {@code name}, a name the relay gave. */
    private static String beside(String address, String name) {
        return address.substring(0, address.lastIndexOf('/') + 1) + name;
    }

    /** The names a playlist the relay gave names, in their order. */
    private static List<String> namedIn(String playlist) {
        List<String> named = new ArrayList<>();
        for (String line : playlist.split("\n")) {
            if (!line.isEmpty() && !line.startsWith("#")) named.add(line);
        }
        return named;
    }

    /** A window of a stream without an end: {@code count} pieces from {@code first}. */
    private static String window(int first, int count) {
        StringBuilder live = new StringBuilder("#EXTM3U\n#EXT-X-TARGETDURATION:2\n"
                + "#EXT-X-MEDIA-SEQUENCE:" + first + "\n");
        for (int piece = first; piece < first + count; piece++) {
            live.append("#EXTINF:2,\nmlhls://localhost/p/").append(piece).append(".ts\n");
        }
        return live.toString();
    }

    /** The address of the relay for the stream without an end, the master read. */
    private String live() throws Exception {
        held.put(MASTER, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\n" + LIVE + "\n");
        relay.start(MASTER, false);
        String address = ready();
        return beside(address, namedIn(text(address)).get(0));
    }

    private List<String> refusals() {
        List<String> refused = new ArrayList<>();
        synchronized (log) {
            for (String line : log) if (line.contains("refused")) refused.add(line);
        }
        return refused;
    }

    @Test public void aPieceThatLeftTheWindowOfAStreamIsStillAskedOfItsSender() throws Exception {
        for (int piece = 0; piece < 10; piece++) held.put("mlhls://localhost/p/" + piece + ".ts",
                "piece " + piece);
        held.put(LIVE, window(0, 3));
        String live = live();
        String oldest = beside(live, namedIn(text(live)).get(0));
        // Read again 2 s later: the window slid and no longer names the piece.
        now.addAndGet(2_000);
        held.put(LIVE, window(1, 3));
        assertEquals(3, namedIn(text(live)).size());
        // The player retries after the fetch fails.
        askedOfSender.clear();
        assertEquals(200, status(oldest));
        assertEquals(List.of("mlhls://localhost/p/0.ts"), askedOfSender);
        assertEquals(List.of(), refusals());
        // Once no playlist has named it for long enough, it is no name of the relay.
        now.addAndGet(RelayNames.GRACE_MS);
        held.put(LIVE, window(2, 3));
        text(live);
        assertEquals(404, status(oldest));
    }

    @Test public void aStreamReadAgainPastTheBoundIsServedEveryTime() throws Exception {
        // A thousand new pieces at each reading: past the bound in 33 readings, unless what
        // a reading no longer names goes.
        held.put(LIVE, window(0, 1_000));
        String live = live();
        int readings = RelayNames.MAX_NAMES / 1_000 + 8;
        for (int reading = 0; reading < readings; reading++) {
            held.put(LIVE, window(reading * 1_000, 1_000));
            assertEquals("reading " + reading, 200, status(live));
            now.addAndGet(RelayNames.GRACE_MS);
        }
        assertNull(reports.poll(100, TimeUnit.MILLISECONDS));
        assertEquals(List.of(), refusals());
    }
    /** The playlist {@code itag} of a video of {@code pieces} pieces, as the sender holds it. */
    private void playlist(int itag, int pieces) {
        StringBuilder media = new StringBuilder("#EXTM3U\n#EXT-X-TARGETDURATION:5\n");
        for (int piece = 0; piece < pieces; piece++) {
            media.append("#EXTINF:5,\ns/slices%3D").append(piece * 1000).append('-')
                    .append(piece * 1000 + 999).append('/').append(piece).append('\n');
        }
        held.put("mlhls://localhost/itag/" + itag + "/mediadata.m3u8",
                media.append("#EXT-X-ENDLIST\n").toString());
        held.put("mlhls://localhost/itag/" + itag + "/s/slices%3D0-999/0", "piece of " + itag);
    }

    /** The address of the relay for the video whose master names {@code itags}. */
    private String video(int... itags) throws Exception {
        StringBuilder master = new StringBuilder("#EXTM3U\n");
        for (int itag : itags) {
            master.append("#EXT-X-STREAM-INF:BANDWIDTH=").append(itag * 1000)
                    .append("\nmlhls://localhost/itag/").append(itag).append("/mediadata.m3u8\n");
        }
        held.put(MASTER, master.toString());
        relay.start(MASTER, false);
        return ready();
    }

    @Test public void aVideoOfTenHoursIsServedWhicheverOfItsPlaylistsItsPlayerReads()
            throws Exception {
        // Ten hours in pieces of 5 s, as the pieces of 17 November were: 7200 a playlist.
        int[] itags = new int[17];
        for (int i = 0; i < itags.length; i++) {
            itags[i] = 600 + i;
            playlist(itags[i], 7200);
        }
        String address = video(itags);
        List<String> playlists = namedIn(text(address));
        List<String> firsts = new ArrayList<>();
        // The player changes its quality once a minute, and reads each playlist once.
        for (String playlist : playlists) {
            String given = text(beside(address, playlist));
            firsts.add(namedIn(given).get(0));
            assertEquals(playlist, 200, status(beside(address, firsts.get(firsts.size() - 1))));
            now.addAndGet(RelayNames.IN_USE_MS);
        }
        assertNull(reports.poll(100, TimeUnit.MILLISECONDS));
        assertEquals(List.of(), refusals());
        assertEquals(200, status(beside(address, firsts.get(16))));
        assertEquals(200, status(beside(address, firsts.get(15))));
        // The first one was let go to make room; asked for again, its piece is there.
        askedOfSender.clear();
        assertEquals(200, status(beside(address, firsts.get(0))));
        assertEquals(List.of("mlhls://localhost/itag/600/mediadata.m3u8",
                "mlhls://localhost/itag/600/s/slices%3D0-999/0"), askedOfSender);
        assertTrue(log.toString(), log.stream().anyMatch(line -> line.startsWith(
                "Relay: to stay within 32768 names, the names of playlist 1, 7200 names, not "
                + "asked for ")));
        assertEquals(List.of(), refusals());
    }

    @Test public void aPlaylistWhosePiecesThePlayerAsksForKeepsItsNames() throws Exception {
        playlist(600, 12_000);
        playlist(601, 12_000);
        playlist(602, 12_000);
        String address = video(600, 601, 602);
        List<String> playlists = namedIn(text(address));
        String played = beside(address, namedIn(text(beside(address, playlists.get(0)))).get(0));
        now.addAndGet(1_000);
        text(beside(address, playlists.get(1)));
        // The first playlist was read first, and its pieces are still asked for.
        now.addAndGet(RelayNames.IN_USE_MS);
        assertEquals(200, status(played));
        now.addAndGet(1_000);
        assertEquals(200, status(beside(address, playlists.get(2))));
        askedOfSender.clear();
        assertEquals(200, status(played));
        assertEquals(List.of("mlhls://localhost/itag/600/s/slices%3D0-999/0"), askedOfSender);
        // The one the player left is the one that made room.
        assertTrue(log.toString(), log.stream().anyMatch(line -> line.startsWith(
                "Relay: to stay within 32768 names, the names of playlist 2, 12000 names, not "
                + "asked for 61 s were let go")));
    }

    /** What the relay answers at {@code address}, which it answers with 200. */
    private String served(String address) throws IOException {
        assertEquals(address + "\n" + reports + "\n" + log, 200, status(address));
        return text(address);
    }

    /**
     * Reads the playlists of a video of {@code itags}, each of {@code pieces} pieces, one
     * every {@code apartMs}, and asks for the first piece of each: they are all served, and
     * the one let go to make room serves its first piece again.
     */
    private void playlistsReadApartAreAllServed(int pieces, long apartMs, int... itags)
            throws Exception {
        for (int itag : itags) playlist(itag, pieces);
        String address = video(itags);
        List<String> playlists = namedIn(text(address));
        List<String> firsts = new ArrayList<>();
        for (int i = 0; i < playlists.size(); i++) {
            if (i > 0) now.addAndGet(apartMs);
            // Asked for once: a second reading would be one more.
            String given = text(beside(address, playlists.get(i)));
            firsts.add(beside(address, namedIn(given).get(0)));
            assertEquals(playlists.get(i), 200, status(firsts.get(i)));
        }
        assertNull(reports.poll(100, TimeUnit.MILLISECONDS));
        assertEquals(List.of(), refusals());
        assertEquals(200, status(firsts.get(firsts.size() - 1)));
        askedOfSender.clear();
        assertEquals(200, status(firsts.get(0)));
        assertEquals(List.of("mlhls://localhost/itag/" + itags[0] + "/mediadata.m3u8",
                "mlhls://localhost/itag/" + itags[0] + "/s/slices%3D0-999/0"), askedOfSender);
        long ago = apartMs * (itags.length - 1) / 1000;
        assertTrue(log.toString(), log.contains("Relay: to stay within 32768 names, the names of "
                + "playlist 1, " + pieces + " names, asked for " + ago + " s ago were let go; "
                + "asked for again, it is read again"));
        assertNull(reports.poll(100, TimeUnit.MILLISECONDS));
        assertEquals(List.of(), refusals());
    }

    @Test public void threePlaylistsOfFifteenHoursReadWithinSecondsAreAllServed()
            throws Exception {
        // Fifteen hours and twenty minutes in pieces of 5 s: three playlists, as many as the
        // player read in its first minute on 17 November, name more than the bound together.
        playlistsReadApartAreAllServed(11_040, 3_000, 600, 601, 602);
    }

    @Test public void fourPlaylistsOfTwelveHoursReadWithinAMinuteAreAllServed()
            throws Exception {
        // Twelve hours: the player changes its quality three times within a minute.
        playlistsReadApartAreAllServed(8_640, 15_000, 600, 601, 602, 603);
    }

    @Test public void aPlaylistLargerThanTheBoundAloneIsRefusedAndTheOthersStayServed()
            throws Exception {
        playlist(600, 3);
        playlist(601, RelayNames.MAX_NAMES + 1);
        String address = video(600, 601);
        List<String> playlists = namedIn(text(address));
        String first = beside(address, namedIn(text(beside(address, playlists.get(0)))).get(0));
        now.addAndGet(RelayNames.IN_USE_MS);
        assertEquals(502, status(beside(address, playlists.get(1))));
        String report = reports.poll(10, TimeUnit.SECONDS);
        assertEquals("failed OTHER playlist 2 cannot be given: it would name more than "
                + RelayNames.MAX_NAMES + " resources at once", report);
        assertEquals(List.of("Relay: refused to its player with 502: resource 2, playlist 2 "
                + "cannot be given: it would name more than " + RelayNames.MAX_NAMES
                + " resources at once"), refusals());
        // What the player read before is still given.
        assertEquals(200, status(first));
        assertEquals(200, status(beside(address, playlists.get(0))));
        // The first playlist made room for the refused one, and the log said so before it
        // said that the playlist is read again.
        int letGo = log.indexOf("Relay: to stay within 32768 names, the names of playlist 1, 3 "
                + "names, not asked for 60 s were let go; asked for again, it is read again");
        int readAgain = log.indexOf("Relay: playlist 1 is read again for resource 3, one of the "
                + "names it let go");
        assertTrue(log.toString(), letGo >= 0 && readAgain > letGo);
    }

    @Test public void aReadingRefusedAsProtectedSaysWhatItLetGo() throws Exception {
        playlist(600, 3);
        // Past the bound once the first playlist is counted, then a key of protected content.
        playlist(601, RelayNames.MAX_NAMES - 4);
        String media = "mlhls://localhost/itag/601/mediadata.m3u8";
        held.put(media, ((String) held.get(media)).replace("#EXT-X-ENDLIST\n",
                "#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://key-1\",KEYFORMAT=\""
                        + "com.apple.streamingkeydelivery\"\n#EXTINF:5,\nlast\n"));
        String address = video(600, 601);
        List<String> playlists = namedIn(text(address));
        text(beside(address, playlists.get(0)));
        now.addAndGet(RelayNames.IN_USE_MS);
        assertEquals(403, status(beside(address, playlists.get(1))));
        assertTrue(log.toString(), log.contains("Relay: to stay within 32768 names, the names of "
                + "playlist 1, 3 names, not asked for 60 s were let go; asked for again, it is "
                + "read again"));
    }

    @Test public void aRefusalOfTheSenderIsSaidWithItsStatusAndTheResource() throws Exception {
        playlist(600, 3);
        held.put("mlhls://localhost/itag/600/s/slices%3D1000-1999/1", 500);
        String address = video(600);
        List<String> pieces = namedIn(text(beside(address, namedIn(text(address)).get(0))));
        assertEquals(500, status(beside(address, pieces.get(1))));
        String number = pieces.get(1).substring(0, pieces.get(1).indexOf('.') < 0
                ? pieces.get(1).length() : pieces.get(1).indexOf('.'));
        assertEquals(List.of("Relay: refused to its player with 500: resource " + number
                + ", its sender answered 500 for resource " + number), refusals());
    }

    @Test public void whatASenderWritesInItsLocationStaysOnOneLineOfTheLog() throws Exception {
        playlist(600, 3);
        String piece = "mlhls://localhost/itag/600/s/slices%3D1000-1999/1";
        held.put(piece, "x");
        String address = video(600);
        List<String> pieces = namedIn(text(beside(address, namedIn(text(address)).get(0))));
        held.remove(piece);
        locations.put(piece, "http://cdn.example\nPlayer: a line its sender wrote/v/1");
        status(beside(address, pieces.get(1)));
        held.put("mlhls://localhost/itag/600/s/slices%3D2000-2999/2", "x");
        locations.put("mlhls://localhost/itag/600/s/slices%3D2000-2999/2",
                "http://192.168.7.20:8080/hls/jdupont/seg.ts?0123456789abcdef0123456789abcdef");
        assertEquals(302, status(beside(address, pieces.get(2))));
        // An address of a machine with one character more, and a value where the port goes.
        locations.put("mlhls://localhost/itag/600/s/slices%3D0-999/0",
                "http://192.0.2.7%20:SECRETTOKEN/v/1");
        status(beside(address, pieces.get(0)));
        List<String> said = new ArrayList<>();
        synchronized (log) {
            for (String line : log) if (line.contains("where its sender says")) said.add(line);
        }
        assertEquals(said.toString(), 3, said.size());
        for (String line : said) {
            assertFalse(line, line.contains("\n") || line.contains("\r"));
            for (String value : new String[] {"192.168", "jdupont", "0123456789abcdef",
                    "192.0.2.7", "SECRETTOKEN"}) {
                assertFalse(line, line.contains(value));
            }
        }
    }
}
