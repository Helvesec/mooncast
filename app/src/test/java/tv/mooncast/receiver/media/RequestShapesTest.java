package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.Test;

/** What the log says of a request and of an address, and what it never says. */
public class RequestShapesTest {
    /**
     * Synthetic media URL with the same structure as a sender URL.
     */
    private static final String SENT = "https://rr9---sn-test-a1.cdn.example/videoplayback/"
            + "expire/1700000000/ei/AbCdEf/ip/192.0.2.7/id/o-SECRET/sparams/a%2Cb%2Cc/"
            + "?sig=SECRETSIG&range=0-367762&lsig=ANOTHER%3D";
    private static final String TOKEN = "0123456789abcdef0123456789abcdef";
    private static final String RELAY = "http://127.0.0.1:37663/" + TOKEN + "/";

    /** Says {@code said} holds none of {@code values}, and is one line. */
    private static void holdsNone(String said, String... values) {
        for (String value : values) assertFalse(value + " in " + said, said.contains(value));
        assertFalse(said, said.contains("\n") || said.contains("\r") || said.contains("\t"));
    }

    @Test public void networkFailuresDoNotExposeTheHostOfTheRequest() {
        String host = "fixture-host.invalid";
        String said = RequestShapes.failed("https://" + host + "/media", null, List.of(),
                null, 404, List.of(), new byte[0]);
        assertFalse("The request journal exposed the host", said.contains(host));
    }

    @Test public void anUnknownSchemeDoesNotEnterTheJournal() {
        String marker = "fixture";
        assertFalse("The request journal exposed an unknown scheme",
                RequestShapes.address(marker + "://example.invalid/path").contains(marker));
    }

    @Test public void anUnknownQueryNameDoesNotEnterTheJournal() {
        String marker = "fixture-name";
        assertFalse("The request journal exposed an unknown query name",
                RequestShapes.address("https://example.invalid/path?" + marker + "=1")
                        .contains(marker));
    }

    @Test public void anUnknownHeaderNameDoesNotEnterTheJournal() {
        String marker = "Fixture-Name";
        String said = RequestShapes.failed("https://example.invalid/path", null, List.of(),
                null, 404, List.of(marker), new byte[0]);
        assertFalse("The request journal exposed an unknown header name", said.contains(marker));
    }

    @Test public void anUnknownRelaySuffixDoesNotEnterTheJournal() {
        String marker = "mark";
        String said = RequestShapes.relayTarget("/" + TOKEN + "/12." + marker, TOKEN);
        assertFalse("The relay journal exposed an unknown suffix", said.contains(marker));
    }

    @Test public void anAddressIsSaidByItsShapeAndNeverByItsValues() {
        String said = RequestShapes.address(SENT);
        assertEquals("https, 12 steps in its path named "
                + "videoplayback/expire/ei/ip/id/sparams/?, a query of 3 parameters "
                + "[sig, range, lsig], 3 '%', " + SENT.length() + " characters", said);
        holdsNone(said, "1700000000", "AbCdEf", "192.0.2.7", "SECRET", "SECRETSIG", "367762",
                "ANOTHER");
    }

    @Test public void aStepOrANameThatIsNoPlainNameIsCountedNotSaid() {
        assertEquals("http, 2 steps in its path named ?/?, no "
                + "query, 0 '%', 51 characters", RequestShapes.address(
                        "http://127.0.0.1:4242/0123456789abcdef0123456789/12"));
        assertEquals("https, 0 steps in its path, a query of 1 parameters "
                + "[?], 1 '%', 31 characters", RequestShapes.address(
                        "https://user:pw@example.org?a%b"));
        assertEquals("an address without a scheme, 0 '%', 5 characters",
                RequestShapes.address("x/y/z"));
    }

    @Test public void aPathOfOtherNamesSaysNoneOfThem() {
        String said = RequestShapes.address(
                "https://media.example/users/alice/holiday/secretalbum/master/seg.ts");
        assertEquals("https, 6 steps in its path named ?/?/?/?, no query, "
                + "0 '%', 67 characters", said);
        holdsNone(said, "users", "alice", "secretalbum", "master", "seg");
        holdsNone(RequestShapes.address("https://cdn.example/hls/jdupont/index.m3u8"),
                "hls", "jdupont", "index");
        holdsNone(RequestShapes.address(
                "https://cdn.example/videoplayback/tokenabcdefghijk/x/yz"), "tokenabcdefghijk",
                "yz");
        holdsNone(RequestShapes.address("https://h.example/a;jsessionid=SECRET/b"),
                "jsessionid", "SECRET");
        // A step too many puts values where names were: a word of the list says only itself.
        said = RequestShapes.address("https://h.example/videoplayback/id/o-A/expire/1/extra/"
                + "itag/eighteen/source/youtube");
        assertEquals("https, 10 steps in its path named "
                + "videoplayback/id/expire/?/?/?, no query, 0 '%', 82 characters", said);
        holdsNone(said, "extra", "eighteen", "youtube", "o-A");
    }

    @Test public void aParameterWithoutANameIsCountedNotSaid() {
        for (String value : new String[] {"0123456789abcdef0123456789abcdef", "192.0.2.7",
                "jean.dupont-1984", "deadbeefcafe"}) {
            String said = RequestShapes.address("https://cdn.example/seg.ts?sig=abc&" + value
                    + "&user=bob");
            assertEquals("https, 1 step in its path named ?, a query of 3 "
                    + "parameters [sig, ?, ?], 0 '%', " + (44 + value.length())
                    + " characters", said);
            holdsNone(said, value, "abc", "bob");
        }
    }

    @Test public void addressShapesKeepHostsAndPortsOutOfTheJournal() {
        String address = "https://user:pw@fixture-host.invalid:8080/x";
        String said = RequestShapes.address(address);
        assertEquals("https, 1 step in its path named ?, no query, 0 '%', "
                + address.length() + " characters", said);
        holdsNone(said, "user", "pw", "fixture-host.invalid", "8080");
        holdsNone(RequestShapes.address("http://[2001:db8:85a3::8a2e:370:7334]:8080/x"),
                "2001", "7334", "8080");
        holdsNone(RequestShapes.address("http://192.0.2.7%20:SECRETTOKEN/x"),
                "192.0.2.7", "SECRETTOKEN");
        holdsNone(RequestShapes.address("https://h.example\tPlayer: a line of its own/p"));
        holdsNone(RequestShapes.address("http://cdn.example\nPlayer: a line its sender wrote/v/1"));
        said = RequestShapes.address("SECRET-abc123 x://h/p");
        assertEquals("?, 1 step in its path named ?, no query, 0 '%', 21 characters", said);
        holdsNone(said, "SECRET", "abc123");
        assertEquals("mlhls, 1 step in its path named ?, no query, 0 '%', 29 characters",
                RequestShapes.address("mlhls://localhost/master.m3u8"));
    }

    @Test public void theRelayIsSaidByTheNameAskedAndNotByTheNumberDrawnForTheVideo() {
        assertEquals("name 2081.ts", RequestShapes.relayTarget("/" + TOKEN + "/2081.ts", TOKEN));
        assertEquals("a name of no video of this relay, 11 characters",
                RequestShapes.relayTarget("/other/2.ts", TOKEN));
        assertEquals("name 12.ts and 14 characters more",
                RequestShapes.relayTarget("/" + TOKEN + "/12.ts?x=SECRETVALUE", TOKEN));
        assertEquals(RELAY, RequestShapes.relayOf(RELAY + "0.m3u8"));
        String said = RequestShapes.failed(RELAY + "2081", RELAY, List.of("Icy-MetaData"),
                null, 404, java.util.Arrays.asList(null, "Content-Length", "Connection"),
                new byte[0]);
        assertEquals("asked at the relay, name 2081; request headers [Icy-MetaData], no Range; "
                + "answered 404 with headers [Connection, Content-Length] and a body of 0 bytes",
                said);
        holdsNone(said, TOKEN);
    }

    @Test public void onlyTheAddressOfTheRelayTheVideoWasGivenIsTakenForTheRelay() {
        assertNull(RequestShapes.relayOf("http://127.0.0.1:80@cdn.example/v/SECRETTOKENVALUE"));
        assertNull(RequestShapes.relayOf("https://cdn.example/master.m3u8"));
        assertNull(RequestShapes.relayOf(null));
        String said = RequestShapes.failed("http://127.0.0.1:80@cdn.example/v/SECRETTOKENVALUE",
                RELAY, List.of(), null, 404, List.of(), new byte[0]);
        holdsNone(said, "SECRETTOKENVALUE", "the relay");
        // Another relay of this device, of another video, is not the one asked.
        said = RequestShapes.failed("http://127.0.0.1:37663/ffffffffffffffffffffffffffffffff/"
                + "SECRET", RELAY, List.of(), null, 404, List.of(), new byte[0]);
        holdsNone(said, "SECRET", "ffffffff", "the relay");
    }

    @Test public void aRefusalSaysTheLengthOfItsBodyAndNeverWhatItSays() {
        String apache = "<!DOCTYPE HTML PUBLIC \"-//IETF//DTD HTML 2.0//EN\">\n<html><head>\n"
                + "<title>404 Not Found</title>\n</head><body>\n<h1>Not Found</h1>\n"
                + "<p>The requested URL /videoplayback/expire/1700000000/ip/192.0.2.7/id/o-SECRET"
                + " was not found on this server.</p>\n</body></html>\n";
        byte[] body = apache.getBytes(StandardCharsets.US_ASCII);
        String said = RequestShapes.failed(SENT, null, List.of("Range"), "bytes=0-99", 404,
                List.of("Content-Type"), body);
        assertEquals("asked at " + RequestShapes.address(SENT) + "; request headers [Range], "
                + "Range bytes=0-99; answered 404 with headers [Content-Type] and a body of "
                + body.length + " bytes, text", said);
        holdsNone(said, "1700000000", "192.0.2.7", "o-SECRET", "requested", "Not Found");
        String store = "<?xml version=\"1.0\"?><Error><Code>NoSuchKey</Code>"
                + "<Key>users/jdupont/SECRETTOKEN/seg5.ts</Key></Error>";
        holdsNone(RequestShapes.failed("https://store.example/users/jdupont/SECRETTOKEN/seg5.ts",
                null, List.of(), null, 404, List.of(),
                store.getBytes(StandardCharsets.US_ASCII)), "jdupont", "SECRETTOKEN", "Key");
        holdsNone(RequestShapes.failed("https://cdn.example/a", null, List.of(), null, 403,
                List.of(), "Access denied for 203.0.113.9: token eyJhbGciOiJIUzI1NiJ9"
                        .getBytes(StandardCharsets.US_ASCII)), "203.0.113.9", "eyJhbG");
        assertEquals("asked at " + RequestShapes.address(SENT) + "; request headers [], no "
                + "Range; answered 403 with headers [] and a body of 3 bytes, not text",
                RequestShapes.failed(SENT, null, List.of(), null, 403, List.of(),
                        new byte[] {1, 2, 3}));
    }

    @Test public void theRangeIsTheOneAPlayerSendsForWhatItReads() {
        assertNull(RequestShapes.range(0, -1));
        assertEquals("bytes=0-99", RequestShapes.range(0, 100));
        assertEquals("bytes=500-", RequestShapes.range(500, -1));
        assertEquals("bytes=500-599", RequestShapes.range(500, 100));
    }
}
