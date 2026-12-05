package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.protocol.BplistCodec;

/** A playlist insertion fills the place of its removed current item, but not a live one. */
public class QueuedVideoTest {
    private static final String CLIP = "http://media.example/clip/master.m3u8";
    private static final String MOVIE = "http://media.example/movie.mp4";
    private static final String PLIST = "application/x-apple-binary-plist";
    private static final String QUEUED = "11111111-2222-3333-4444-555555555555";

    @Rule public final Timeout limit = Timeout.seconds(30);
    private ReceiverFixture fixture;

    @After public void stop() {
        if (fixture != null) fixture.close();
    }

    private static Map<String, Object> insert(String item, String location) {
        return insert(item, location, "com.google.ios.youtube");
    }

    private static Map<String, Object> insert(String item, String location, String client) {
        Map<String, Object> named = new LinkedHashMap<>();
        named.put("uuid", item);
        named.put("mediaType", "streaming");
        named.put("streamType", 1L);
        named.put("Content-Location", location);
        named.put("clientBundleID", client);
        named.put("playerItemLoggingID", "item-log");
        named.put("playerLoggingID", "player-log");
        named.put("playbackRestrictions", 0L);
        named.put("referenceRestrictions", 3L);
        named.put("allowedCommonMediaClientDataKeys", 0L);
        named.put("mightSupportStorePastisKeyRequests", true);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("item", named);
        Map<String, Object> action = new LinkedHashMap<>();
        action.put("type", "playlistInsert");
        action.put("params", params);
        return action;
    }

    /** What the phone sent at 23:04:11, from the removal of its clip to that of the one queued. */
    @Test public void aVideoPutInTheQueueIsAcceptedNeverPlayedAndSaid() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        sender.openEvents();
        sender.handOverAsIphone(CLIP, 0, 42.0, "streaming", false);
        fixture.playback.report(PlaybackStatus.PLAYING);
        assertNotNull(fixture.log(), sender.awaitEvent(PlaybackTest.state("playing"), 5_000));
        sender.removeItem(sender.lastItem());
        assertEquals(200, sender.exchange("POST", "/rate?value=1.000000", null, null).status());
        int eventsBefore = sender.events().size();
        List<String> sinkBefore = new ArrayList<>(fixture.sink.events());

        assertEquals(200, sender.exchange("POST", "/action", PLIST,
                BplistCodec.write(insert(QUEUED, CLIP, "com.google.ios.youtubemusic"))).status());
        assertEquals(200, sender.exchange("POST", "/scrub?position=42.583096", null, null)
                .status());
        sender.removeItem(QUEUED);

        Thread.sleep(300);
        assertEquals(fixture.log(), sinkBefore, fixture.sink.events());
        assertEquals(fixture.log(), eventsBefore, sender.events().size());
        String log = fixture.log();
        assertTrue(log, log.contains("put a video in its queue"));
        assertEquals(1, fixture.playback.requests().size());
        assertTrue(log, log.contains("took back the video it had put in its queue"));
    }

    @Test public void aReplacementPlaysSeeksAndTakesTheNewAudioAndSubtitleChoices()
            throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        sender.openEvents();
        sender.handOverAsIphone(CLIP, 0, 42.0, "streaming", false);
        fixture.playback.report(PlaybackStatus.PLAYING);
        sender.removeItem(sender.lastItem());
        assertEquals(200, sender.exchange("POST", "/action", PLIST,
                BplistCodec.write(insert(QUEUED, CLIP))).status());
        sender.scrub(42.583096);
        sender.setProperty("selectedMediaArray", SenderSelections.of("sound:en-US:English"));
        sender.setProperty("selectedMediaArray", SenderSelections.of("sub:fr:French"));
        assertEquals(2, fixture.playback.requests().size());
        assertEquals(QUEUED, fixture.playback.requests().get(1).parameters.get("uuid"));
        List<String> calls = fixture.sink.events();
        assertTrue(calls.toString(), calls.contains("playback seek 42.583"));
        assertTrue(calls.toString(), calls.stream().anyMatch(call ->
                call.contains("soun:") && call.contains("sbtl:")));
        sender.removeItem(QUEUED);
        assertEquals("playback stop", fixture.sink.events().get(fixture.sink.events().size() - 1));
    }

    @Test public void changingTheAudioTrackOfAPausedVideoKeepsItsReplacementPaused()
            throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        sender.openEvents();
        sender.handOverAsIphone(CLIP, 0, 42.0, "streaming", false);
        fixture.playback.report(PlaybackStatus.PAUSED);
        sender.removeItem(sender.lastItem());
        sender.rate(0);
        assertEquals(200, sender.exchange("POST", "/action", PLIST,
                BplistCodec.write(insert(QUEUED, CLIP))).status());
        sender.scrub(42.583096);
        sender.setProperty("selectedMediaArray", SenderSelections.of("sound:en-US:English"));
        assertEquals(2, fixture.playback.requests().size());
        assertEquals(0, fixture.playback.requests().get(1).rate, 0);
        assertTrue(fixture.sink.events().toString(), fixture.sink.events().stream()
                .anyMatch(call -> call.contains("soun:") && call.contains("en-US")));
    }

    /**
     * The sender queues the very video it plays, then takes it off its list: the video on
     * screen ends, as a removal that names it always ended it. The queue was looked at first,
     * and the video stayed on screen for ever.
     */
    @Test public void aRemovalThatNamesTheVideoOnScreenEndsItThoughItWasQueuedToo()
            throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender safari = fixture.sender(new FakeSender.Options()).playback();
        safari.openEvents();
        safari.playAsSafari(MOVIE, 0, 0, "file");
        fixture.playback.report(PlaybackStatus.PLAYING);
        assertEquals(200, safari.exchange("POST", "/action", PLIST,
                BplistCodec.write(insert(safari.lastItem(), MOVIE))).status());

        safari.removeAsSafari();

        assertEquals(fixture.log(), List.of("playback play " + MOVIE, "playback stop"),
                fixture.sink.events());
        assertFalse(fixture.log(), fixture.log().contains("took back"));
    }

    /**
     * The video on screen, queued too, taken off the list: its name is in the queue no
     * longer, and the same name taken off again is not said taken back from it. Nothing held
     * that it was forgotten.
     */
    @Test public void theVideoRemovedFromTheScreenIsInTheQueueNoLonger() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender safari = fixture.sender(new FakeSender.Options()).playback();
        safari.openEvents();
        safari.playAsSafari(MOVIE, 0, 0, "file");
        fixture.playback.report(PlaybackStatus.PLAYING);
        String item = safari.lastItem();
        assertEquals(200, safari.exchange("POST", "/action", PLIST,
                BplistCodec.write(insert(item, MOVIE))).status());
        safari.removeAsSafari();

        safari.removeItem(item);

        assertFalse(fixture.log(), fixture.log().contains("took back"));
    }

    /**
     * The video queued is the one the sender plays next, by its own request: it is in the
     * queue no longer. Taken off the list once another replaced it, it is not said taken back
     * from the queue.
     */
    @Test public void aQueuedVideoPlayedSinceIsNoLongerInTheQueue() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender safari = fixture.sender(new FakeSender.Options()).playback();
        safari.openEvents();
        assertEquals(200, safari.exchange("POST", "/action", PLIST,
                BplistCodec.write(insert(QUEUED, MOVIE))).status());
        assertEquals(200, safari.exchange("POST", "/play", PLIST, BplistCodec.write(
                HandOverBodies.safari(MOVIE, 0, 0, "file", QUEUED))).status());
        fixture.playback.report(PlaybackStatus.PLAYING);
        safari.playAsSafari(CLIP, 0, 0, "streaming");

        safari.removeItem(QUEUED);

        String log = fixture.log();
        assertFalse(log, log.contains("took back"));
        assertTrue(log, log.contains("removed a video that is not on screen"));
        assertEquals(log, List.of("playback play " + MOVIE, "playback play " + CLIP),
                fixture.sink.events());
    }
}
