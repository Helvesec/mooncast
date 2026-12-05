package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.XmlPlist;

public final class PlaybackJournalTest {
    private static final String HOST = "journal-fixture.invalid";
    private static final String LOCATION = "https://" + HOST + "/clip.mp4";
    private static final String MARKER = "journal-fixture-value";

    @Test public void playTextDoesNotLogPrivateFields() throws Exception {
        byte[] body = ("Content-Location: " + LOCATION + "\r\n"
                + "Private-Field: " + MARKER + "\r\n").getBytes(StandardCharsets.UTF_8);
        assertAbsent(play("/play", "text/parameters", "", body), MARKER);
    }

    @Test public void playXmlDoesNotLogPrivateFields() throws Exception {
        assertAbsent(play("/play", "text/x-apple-plist+xml", "", XmlPlist.write(Map.of(
                "Content-Location", LOCATION, "privateField", List.of(Map.of("label", MARKER))))),
                MARKER);
    }

    @Test public void playBinaryPlistDoesNotLogPrivateFields() throws Exception {
        assertAbsent(play("/play", "application/x-apple-binary-plist", "", BplistCodec.write(Map.of(
                "Content-Location", LOCATION, "privateField", Map.of(MARKER, 1L)))), MARKER);
    }

    @Test public void playDoesNotLogTheLocationInThePlaybackJournal() throws Exception {
        List<String> lines = play("/play", "text/parameters", "",
                ("Content-Location: " + LOCATION + "\r\n").getBytes(StandardCharsets.UTF_8));
        assertTrue(lines.stream().anyMatch(line -> line.startsWith("Video")));
        assertAbsent(lines.stream().filter(line -> line.startsWith("Video")).toList(), HOST);
        assertAbsent(lines, HOST);
    }

    @Test public void playDoesNotLogHeaderValues() throws Exception {
        assertAbsent(play("/play", "text/parameters", "X-Apple-Test: " + MARKER + "\r\n",
                textBody()), MARKER);
    }

    @Test public void playDoesNotLogTheSenderSession() throws Exception {
        assertAbsent(play("/play", "text/parameters", "X-Apple-Session-ID: " + MARKER + "\r\n",
                textBody()), MARKER);
    }

    @Test public void playDoesNotLogTheRequestQuery() throws Exception {
        assertAbsent(play("/play?probe=" + MARKER, "text/parameters", "", textBody()), MARKER);
    }

    @Test public void mediaStatesAndChannelsDoNotLogTheSenderSession() throws Exception {
        String session = "X-Apple-Session-ID: " + MARKER + "\r\n";
        try (TestReceiver receiver = new TestReceiver(); Socket sender = receiver.connect(5_000)) {
            assertEquals(200, TestReceiver.exchange(sender, "GET /playback-info HTTP/1.1\r\n"
                    + session, new byte[0]));
            assertEquals(101, TestReceiver.exchange(sender, "POST /reverse HTTP/1.1\r\n" + session,
                    new byte[0]));
            List<String> lines = receiver.log.stream().filter(line -> line.startsWith("State read")
                    || line.startsWith("Channel opened")).toList();
            assertEquals(2, lines.size());
            assertAbsent(lines, MARKER);
        }
    }

    @Test public void channelDoesNotLogAnArbitraryPurpose() throws Exception {
        try (TestReceiver receiver = new TestReceiver(); Socket sender = receiver.connect(5_000)) {
            assertEquals(101, TestReceiver.exchange(sender, "POST /reverse HTTP/1.1\r\n"
                    + "X-Apple-Purpose: " + MARKER + "\r\n", new byte[0]));
            assertAbsent(receiver.log, MARKER);
        }
    }

    @Test public void resourceAnswerDoesNotLogArbitraryFieldNames() throws Exception {
        byte[] body = BplistCodec.write(Map.of("type", "unhandledURLResponse",
                "params", Map.of(MARKER, 1L)));
        assertAbsent(play("/action", "application/x-apple-binary-plist", "", body), MARKER);
    }

    @Test public void resourceSummaryDoesNotLogArbitraryHeaderNames() {
        SenderResource resource = new SenderResource(LOCATION, 200, Map.of(MARKER, "field"),
                new byte[0]);
        assertAbsent(List.of(resource.toString()), MARKER);
    }

    @Test public void actionDoesNotLogAPlaylistBody() throws Exception {
        byte[] body = BplistCodec.write(Map.of("type", "playlistRemove",
                "params", Map.of("item", Map.of("uuid", MARKER))));
        assertAbsent(play("/action", "application/x-apple-binary-plist", "", body), MARKER);
    }

    @Test public void propertyDoesNotLogAPlistBody() throws Exception {
        byte[] body = BplistCodec.write(Map.of("value", MARKER));
        assertAbsent(play("/setProperty?muted", "application/x-apple-binary-plist", "", body),
                MARKER);
    }

    @Test public void slideShowDoesNotLogThePathOrBody() throws Exception {
        byte[] body = BplistCodec.write(Map.of("name", MARKER, "state", "stopped"));
        assertAbsent(exchange("PUT /slideshows/" + MARKER,
                "application/x-apple-binary-plist", "", body), MARKER);
    }

    @Test public void slideShowPlaybackDoesNotLogThePathOrTheme() throws Exception {
        byte[] body = BplistCodec.write(Map.of("settings", Map.of("theme", MARKER)));
        try (TestReceiver receiver = new TestReceiver(); Socket events = receiver.connect(5_000);
                Socket sender = receiver.connect(5_000)) {
            assertEquals(101, TestReceiver.exchange(events, "POST /reverse HTTP/1.1\r\n", new byte[0]));
            assertEquals(200, TestReceiver.exchange(sender, "PUT /slideshows/" + MARKER
                    + " HTTP/1.1\r\n", body));
            assertAbsent(receiver.log, MARKER);
        }
    }

    @Test public void photoDoesNotLogTheAssetKeyOrHeaders() throws Exception {
        List<String> lines = exchange("PUT /photo", MARKER, "X-Apple-AssetKey: " + MARKER + "\r\n"
                + "X-Apple-Transition: " + MARKER + "\r\n", new byte[] {1});
        assertTrue(lines.stream().anyMatch(line -> line.startsWith("Photo for session")));
        assertAbsent(lines, MARKER);
    }

    @Test public void addressSummaryDoesNotLogHostOrPath() {
        String summary = MediaAddress.start(LOCATION + "?q=" + MARKER);
        assertAbsent(List.of(summary), HOST);
        assertAbsent(List.of(summary), "clip.mp4");
        assertAbsent(List.of(summary), MARKER);
    }

    private static List<String> play(String target, String type, String headers, byte[] body)
            throws Exception {
        return exchange("POST " + target, type, headers, body);
    }

    private static List<String> exchange(String target, String type, String headers, byte[] body)
            throws Exception {
        try (TestReceiver receiver = new TestReceiver(); Socket sender = receiver.connect(5_000)) {
            assertEquals(200, TestReceiver.exchange(sender, target + " HTTP/1.1\r\n"
                    + "Content-Type: " + type + "\r\n" + headers, body));
            return List.copyOf(receiver.log);
        }
    }

    private static byte[] textBody() {
        return ("Content-Location: " + LOCATION + "\r\n").getBytes(StandardCharsets.UTF_8);
    }

    private static void assertAbsent(List<String> lines, String marker) {
        assertFalse("journal exposed private input",
                lines.stream().anyMatch(line -> line.contains(marker)));
    }
}
