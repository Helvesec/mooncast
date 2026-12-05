package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.protocol.BplistCodec;

/**
 * A recorded audio-track replacement, through the receiver: the inserted item plays
 * at the following seek and with its own track choice.
 */
public class RecordedTrackReplacementTest {
    private static final String PLIST = "application/x-apple-binary-plist";
    private static final String ADDRESS = "mlhls://localhost/master.m3u8";
    private static final String FIRST = "first-item";
    private static final String INSERTED = "inserted-item";
    private static final String FR_NAME = "Français (France) - original";
    private static final String EN_NAME = "American English - dubbed-auto";

    @Rule public final Timeout limit = Timeout.seconds(30);
    private ReceiverFixture fixture;

    @After public void stop() {
        if (fixture != null) fixture.close();
    }

    private static Map<String, Object> dict(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) map.put((String) pairs[i], pairs[i + 1]);
        return map;
    }

    /** The /play of 22:26:13.799, its parameters as logged (the MAC address left out). */
    private static Map<String, Object> play() {
        return dict("mightSupportStorePastisKeyRequests", true, "playbackRestrictions", 0L,
                "playerItemLoggingID", "I/FIRST.01", "volume", 1.0, "secureConnectionMs", 0L,
                "playerLoggingID", "P/TEST", "Content-Location", ADDRESS, "uuid", FIRST,
                "infoMs", 80L, "allowedCommonMediaClientDataKeys", 0L, "streamType", 1L,
                "connectMs", 14L, "mediaType", "streaming", "authMs", 0L, "bonjourMs", 0L,
                "referenceRestrictions", 2L, "model", "iPhone18,1", "postAuthMs", 0L,
                "clientBundleID", "com.google.ios.youtube", "clientProcName", "YouTube",
                "osBuildVersion", "24B156", "rate", 1.0);
    }

    /** The playlistInsert of 22:26:22.436. */
    private static Map<String, Object> insert() {
        Map<String, Object> item = dict("uuid", INSERTED, "playerItemLoggingID", "I/NEXT.01",
                "playbackRestrictions", 0L, "mediaType", "streaming",
                "mightSupportStorePastisKeyRequests", true, "allowedCommonMediaClientDataKeys", 0L,
                "playerLoggingID", "P/TEST", "streamType", 1L, "referenceRestrictions", 2L,
                "clientBundleID", "com.google.ios.youtube", "clientProcName", "YouTube",
                "Content-Location", ADDRESS);
        return dict("type", "playlistInsert", "params", dict("item", item));
    }

    private static List<Object> list(Object... groups) {
        return new ArrayList<>(List.of(groups));
    }

    @Test public void passageCReachesTheInsertedVideoWithItsSeekAndItsOwnChoice()
            throws Exception {
        fixture = ReceiverFixture.withPlayback();
        fixture.playback.playThroughSender();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()
                .device("02:00:00:00:00:01")).playback();
        sender.openEvents();
        long began = System.nanoTime();
        assertEquals(200, sender.exchange("POST", "/play", PLIST, BplistCodec.write(play()))
                .status());
        sender.setProperty("mediaCharacteristicsForPreferredCustomMediaSelectionSchemes",
                list());
        // Two shapes of the same choice, 30 and 104 ms after the play.
        at(began, 30);
        sender.setProperty("selectedMediaArray", list(dict("MediaSelectionGroupMediaType", "soun",
                "MediaSelectionOptionsLanguageCode", "fra", "MediaSelectionOptionsName", FR_NAME,
                "AutomaticallySelected", true, "MediaSelectionOptionsPersistentID", 1L,
                "MediaSelectionOptionsExtendedLanguageTag", "fr-FR")));
        at(began, 104);
        sender.setProperty("selectedMediaArray", list(dict(
                "MediaSelectionOptionsUnicodeLanguageIdentifier", "fr-FR",
                "MediaSelectionOptionsDebugDescription",
                "Option: ID=1, Language=\"fr-FR\", Characteristics=\"\"",
                "MediaSelectionOptionsMediaType", "soun", "MediaSelectionGroupMediaType", "soun",
                "MediaSelectionOptionsUnicodeLanguageCode", "fr",
                "MediaSelectionOptionsLanguageCode", "fra", "MediaSelectionOptionsIsDefault", true,
                "MediaSelectionOptionsExtendedLanguageTag", "fr-FR",
                "MediaSelectionOptionsPersistentID", 1L, "MediaSelectionOptionsName", FR_NAME)));
        sender.setProperty("actionAtItemEnd", 1L);
        sender.rate(1);
        fixture.playback.report(PlaybackStatus.PLAYING);

        at(began, 8_604);
        sender.removeItem(FIRST);
        at(began, 8_618);
        sender.rate(1);
        at(began, 8_637);
        assertEquals(200, sender.exchange("POST", "/action", PLIST, BplistCodec.write(insert()))
                .status());
        at(began, 8_648);
        sender.scrub(7.227726);
        sender.setProperty("mediaCharacteristicsForPreferredCustomMediaSelectionSchemes",
                list());
        sender.exchange("POST", "/getProperty?playbackAccessLog", PLIST, new byte[0]);
        sender.exchange("POST", "/getProperty?selectedMediaArray", PLIST, new byte[0]);
        at(began, 8_733);
        sender.setProperty("selectedMediaArray", list(dict(
                "MediaSelectionOptionsUnicodeLanguageIdentifier", "en-US",
                "MediaSelectionOptionsDebugDescription",
                "Option: ID=0, Language=\"en-US\", Characteristics=\"\"",
                "MediaSelectionOptionsMediaType", "soun", "MediaSelectionGroupMediaType", "soun",
                "MediaSelectionOptionsUnicodeLanguageCode", "en",
                "MediaSelectionOptionsLanguageCode", "eng", "MediaSelectionOptionsIsDefault", true,
                "MediaSelectionOptionsExtendedLanguageTag", "en-US",
                "MediaSelectionOptionsPersistentID", 0L, "MediaSelectionOptionsName", EN_NAME)));

        List<String> events = fixture.sink.events().stream()
                .filter(e -> e.startsWith("playback")).collect(Collectors.toList());
        String log = fixture.log();
        assertEquals(log, 2, fixture.playback.requests().size());
        assertEquals(INSERTED, fixture.playback.requests().get(1).parameters.get("uuid"));
        assertEquals("the inserted request carries no earlier choice", "nothing",
                fixture.playback.requests().get(1).selection.toString());
        int secondPlay = events.lastIndexOf("playback play " + ADDRESS);
        List<String> after = events.subList(secondPlay + 1, events.size());
        assertTrue(events.toString(), after.contains("playback seek 7.228"));
        List<String> chosen = after.stream().filter(e -> e.startsWith("playback selection"))
                .collect(Collectors.toList());
        assertEquals(events.toString(), List.of("playback selection soun: \"" + EN_NAME
                + "\" (en-US), option 0"), chosen);
        List<String> before = events.subList(0, secondPlay);
        assertEquals(events.toString(), List.of(
                "playback selection soun: \"" + FR_NAME + "\" (fr-FR), option 1, by the sender itself",
                "playback selection soun: \"" + FR_NAME + "\" (fr-FR), option 1"),
                before.stream().filter(e -> e.startsWith("playback selection"))
                        .collect(Collectors.toList()));
        assertFalse(log, log.contains("A seek for session"));
        assertFalse(log, log.contains("A choice of tracks for session"));

    }
    private static void at(long began, long millis) throws InterruptedException {
        long wait = began + millis * 1_000_000L - System.nanoTime();
        if (wait > 0) Thread.sleep(wait / 1_000_000L, (int) (wait % 1_000_000L));
    }

}
