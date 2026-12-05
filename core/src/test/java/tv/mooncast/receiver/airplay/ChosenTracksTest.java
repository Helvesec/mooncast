package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static tv.mooncast.receiver.airplay.SelectionBodies.body;
import static tv.mooncast.receiver.airplay.SelectionBodies.list;

import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.CraftedPlist;

/**
 * The tracks a sender chooses in the player of its device while the receiver plays its video:
 * an iPhone sends {@code PUT /setProperty?selectedMediaArray} with a binary property list
 * {@code {value: [one entry for each group of tracks]}} as it hands a video over, and again
 * two or three times for each choice of its viewer (seen on 16 November 2026). A refusal makes
 * it give the video up, so no such request is ever refused.
 */
public final class ChosenTracksTest {
    private static final String PLIST = "Content-Type: application/x-apple-binary-plist\r\n";
    private static final String ENGLISH = "sbtl: \"English\" (en), option 2";

    @Rule public final Timeout limit = Timeout.seconds(60);

    private static String select(String session) {
        return "PUT /setProperty?selectedMediaArray HTTP/1.1\r\nX-Apple-Session-ID: " + session
                + "\r\n" + PLIST;
    }

    private static void play(Socket socket, String session) throws Exception {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("Content-Location", "http://192.0.2.10:8642/hls/clip.m3u8");
        assertEquals(200, TestReceiver.exchange(socket, "POST /play HTTP/1.1\r\n"
                + "X-Apple-Session-ID: " + session + "\r\n" + PLIST,
                BplistCodec.write(parameters)));
    }

    private static int select(Socket socket, String session, Object... groups)
            throws Exception {
        return TestReceiver.exchange(socket, select(session), body(list(groups)));
    }

    private static List<String> linesStartingWith(TestReceiver receiver, String start) {
        List<String> lines = new ArrayList<>();
        for (String line : receiver.log) {
            if (line.startsWith(start)) lines.add(line);
        }
        return lines;
    }

    /**
     * A body that cannot be read was refused with a 400 by the reading of it for the log: an
     * iPhone that got it would have given its video up. It is written down and accepted.
     */
    @Test public void aChoiceThatCannotBeReadIsAcceptedAndChoosesNothing() throws Exception {
        byte[] whole = body(list(SelectionBodies.english()));
        CraftedPlist list = new CraftedPlist();
        byte[] unfolding = list.build(list.dictionary(list.text("value"),
                list.unfolding(list.text("x"), 30, 2)));
        byte[] broken = new byte[28];
        System.arraycopy("bplist00".getBytes(StandardCharsets.US_ASCII), 0, broken, 0, 8);
        Arrays.fill(broken, 8, broken.length, (byte) 0x5a);
        List<byte[]> bodies = List.of(broken, Arrays.copyOf(whole, whole.length / 2), unfolding,
                "<plist><dict><key>value".getBytes(StandardCharsets.US_ASCII));

        try (TestReceiver receiver = new TestReceiver();
                Socket sender = receiver.connect(30_000)) {
            play(sender, "s");
            for (byte[] unread : bodies) {
                assertEquals(200, TestReceiver.exchange(sender, select("s"), unread));
            }
            List<String> lines = linesStartingWith(receiver,
                    "Property selectedMediaArray set to");
            assertEquals(lines.toString(), bodies.size(), lines.size());
            for (String line : lines) {
                assertTrue(line, line.contains("unreadable bytes")
                        && line.endsWith("nothing is chosen"));
            }
            assertEquals(200, TestReceiver.exchange(sender,
                    "GET /info RTSP/1.0\r\nCSeq: 2\r\n", new byte[0]));
            assertEquals(List.of("play"), receiver.calls);
        }
    }

    @Test public void theTracksASenderChoosesAreToldToTheHostOfItsVideo() throws Exception {
        try (TestReceiver receiver = new TestReceiver();
                Socket sender = receiver.connect(30_000)) {
            play(sender, "s");
            assertEquals(200, select(sender, "s", SelectionBodies.english()));
            assertEquals(List.of("play", "selection " + ENGLISH), receiver.calls);
            assertTrue(receiver.log.toString(),
                    receiver.log.contains("Session (present) chose tracks in 1 groups"));
        }
    }

    /**
     * An iPhone says each choice two or three times within 40 ms: the host hears it once,
     * and a player is not asked twice for the same track.
     */
    @Test public void aChoiceSaidThreeTimesIsToldOnce() throws Exception {
        try (TestReceiver receiver = new TestReceiver();
                Socket sender = receiver.connect(30_000)) {
            play(sender, "s");
            for (int i = 0; i < 3; i++) {
                assertEquals(200, select(sender, "s", SelectionBodies.english()));
            }
            assertEquals(200, select(sender, "s", SelectionBodies.off()));
            assertEquals(200, select(sender, "s", SelectionBodies.off()));
            assertEquals(List.of("play", "selection " + ENGLISH, "selection sbtl: none"),
                    receiver.calls);
            assertEquals(5, linesStartingWith(receiver,
                    "Media request PUT /setProperty (").size());
            assertEquals(2, linesStartingWith(receiver, "Session (present) chose").size());
        }
    }

    @Test public void aGroupTheListDoesNotNameKeepsWhatWasChosen() throws Exception {
        try (TestReceiver receiver = new TestReceiver();
                Socket sender = receiver.connect(30_000)) {
            play(sender, "s");
            assertEquals(200, select(sender, "s", SelectionBodies.english()));
            assertEquals(200, select(sender, "s", SelectionBodies.sound("fr", "Français")));
            assertEquals(List.of("play", "selection " + ENGLISH, "selection " + ENGLISH
                    + "; soun: \"Français\" (fr), option 5"), receiver.calls);
        }
    }

    @Test public void aChoiceWithoutAVideoOfItsSessionIsAcceptedAndLeft() throws Exception {
        try (TestReceiver receiver = new TestReceiver();
                Socket sender = receiver.connect(30_000);
                Socket other = receiver.connect(30_000)) {
            assertEquals(200, select(sender, "s", SelectionBodies.english()));
            assertEquals(List.of(), receiver.calls);
            assertTrue(receiver.log.toString(), receiver.log.contains(
                    "A choice of tracks for session (present) finds no video of its own"));
            play(sender, "s");
            assertEquals(200, select(other, "other", SelectionBodies.english()));
            assertEquals(List.of("play"), receiver.calls);
        }
    }

    /** Safari on a Mac says an empty list as it hands a video over. */
    @Test public void anEmptyListChoosesNothing() throws Exception {
        try (TestReceiver receiver = new TestReceiver();
                Socket sender = receiver.connect(30_000)) {
            play(sender, "s");
            assertEquals(200, select(sender, "s"));
            assertEquals(List.of("play"), receiver.calls);
        }
    }

    @Test public void whatIsNoListOfGroupsIsAcceptedAndChoosesNothing() throws Exception {
        try (TestReceiver receiver = new TestReceiver();
                Socket sender = receiver.connect(30_000)) {
            play(sender, "s");
            assertEquals(200, TestReceiver.exchange(sender, select("s"), body("text")));
            Map<String, Object> other = new LinkedHashMap<>();
            other.put("other", 1L);
            assertEquals(200, TestReceiver.exchange(sender, select("s"),
                    BplistCodec.write(other)));
            assertEquals(200, TestReceiver.exchange(sender, select("s"), new byte[0]));
            assertEquals(List.of("play"), receiver.calls);
            assertEquals(3, linesStartingWith(receiver,
                    "Property selectedMediaArray names no list of groups").size());
            assertEquals(200, select(sender, "s", SelectionBodies.english()));
            assertEquals(List.of("play", "selection " + ENGLISH), receiver.calls);
        }
    }

    @Test public void theSoundGroupIsToldAsTheSubtitlesOne() throws Exception {
        try (TestReceiver receiver = new TestReceiver();
                Socket sender = receiver.connect(30_000)) {
            play(sender, "s");
            assertEquals(200, select(sender, "s", SelectionBodies.sound("fr", "Français")));
            assertEquals(List.of("play", "selection soun: \"Français\" (fr), option 5"),
                    receiver.calls);
        }
    }

    /**
     * An iPhone reads enableTrack with a body of 43 bytes after a choice of tracks; the log
     * records its size. The receiver accepts the request even when the body cannot be read.
     */
    @Test public void aPropertyReadingIsLoggedBySizeAndNeverRefused() throws Exception {
        String read = "POST /getProperty?enableTrack HTTP/1.1\r\nX-Apple-Session-ID: s\r\n";
        try (TestReceiver receiver = new TestReceiver();
                Socket sender = receiver.connect(30_000)) {
            Map<String, Object> asked = new LinkedHashMap<>();
            asked.put("trackID", 2L);
            byte[] body = BplistCodec.write(asked);
            assertEquals(200, TestReceiver.exchange(sender, read + PLIST, body));
            assertEquals(200, TestReceiver.exchange(sender, read + PLIST,
                    "bplist00 not a list".getBytes(StandardCharsets.US_ASCII)));
            assertEquals(200, TestReceiver.exchange(sender, read, new byte[0]));
            String event = "Media request POST /getProperty (";
            assertEquals(List.of(event + body.length + " bytes)", event + "19 bytes)",
                    event + "0 bytes)"), linesStartingWith(receiver, event));
        }
    }
}
