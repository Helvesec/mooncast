package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.MediaSelection;
import tv.mooncast.receiver.airplay.PlaybackStatus;

/**
 * The tracks a sender chose for a video it plays again after its end, as Safari on an iPhone
 * does: a seek to the start, then the speed 1. The player was freed at the end, and a new one
 * starts the video again: it starts with what its sender chose, as it does with its silence.
 */
public final class ChosenTracksAgainTest {
    private static final String STREAM = "http://192.0.2.10:8642/hls/clip.m3u8";

    @Rule public final Timeout limit = Timeout.seconds(30);

    private ReceiverFixture fixture;

    @After public void stop() {
        if (fixture != null) fixture.close();
    }

    private static List<Object> english() {
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("MediaSelectionGroupMediaType", "sbtl");
        group.put("MediaSelectionOptionsMediaType", "sbtl");
        group.put("MediaSelectionOptionsPersistentID", 2L);
        group.put("MediaSelectionOptionsLanguageCode", "eng");
        group.put("MediaSelectionOptionsExtendedLanguageTag", "en");
        group.put("MediaSelectionOptionsName", "English");
        return new ArrayList<>(List.of(group));
    }

    private static List<Object> off() {
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("MediaSelectionGroupMediaType", "sbtl");
        return new ArrayList<>(List.of(group));
    }

    @Test public void aVideoPlayedAgainStartsWithTheTracksItsSenderChose() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender iphone = fixture.sender(new FakeSender.Options()).playback();
        iphone.openEvents();
        iphone.handOverAsIphone(STREAM, 0, 0, "streaming", false);
        iphone.setProperty("selectedMediaArray", english());
        fixture.playback.report(PlaybackStatus.PLAYING);
        fixture.playback.report(PlaybackStatus.ENDED);
        assertNotNull(fixture.log(), iphone.awaitEvent(PlaybackTest.state("stopped"), 5_000));

        // Turned off after its end: said only with the video played again.
        iphone.setProperty("selectedMediaArray", off());
        iphone.scrub(0);
        iphone.rate(1);
        assertNull(fixture.playback.requests().get(1).selection
                .group(MediaSelection.SUBTITLES).option);
        assertEquals(fixture.log(), List.of("playback play " + STREAM, "playback rate 1.0",
                "playback selection sbtl: \"English\" (en), option 2",
                "playback play " + STREAM, "playback selection sbtl: none"),
                fixture.sink.events());
    }
}
