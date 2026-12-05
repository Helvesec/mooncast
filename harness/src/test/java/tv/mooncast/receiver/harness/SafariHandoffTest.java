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
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackState;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.protocol.BplistCodec;

/**
 * What Safari 26.5 on macOS 26.5 was seen to do when a video of a page is sent to the
 * receiver, replayed in its order: a description fetched, an event channel turned around
 * before anything is asked, a play request that carries both forms of the start position,
 * then a property set without a name in its address.
 */
public final class SafariHandoffTest {
    private static final String MOVIE = "http://192.0.2.10:8000/movie.mp4";
    private static final String PLIST = "application/x-apple-binary-plist";

    @Rule public final Timeout limit = Timeout.seconds(30);

    private ReceiverFixture fixture;

    @After public void stop() {
        if (fixture != null) fixture.close();
    }

    @Test public void theRequestsSafariSendsAreServedInItsOrder() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender safari = fixture.sender(new FakeSender.Options()).playback();

        assertEquals(0x8004293L, safari.serverInfo().get("features"));
        // The channel for events is open before the video is asked for.
        safari.openEvents();
        safari.playAsSafari(MOVIE, 0.6029115319252014, 14.469877633, "file");

        // Both forms of the start position reach the player, which chooses.
        PlaybackRequest request = fixture.playback.requests().get(0);
        assertEquals(MOVIE, request.location);
        assertEquals(14.469877633, request.startSeconds, 0);
        assertEquals(0.6029115319252014, request.startFraction, 0);
        assertEquals(1.0, request.rate, 0);
        assertEquals("file", request.parameters.get("mediaType"));
        assertEquals(25, request.parameters.size());

        // Four properties follow at once, each named in the address, then the speed.
        Map<String, Object> time = new LinkedHashMap<>();
        time.put("flags", 0L);
        time.put("value", 0L);
        time.put("epoch", 0L);
        time.put("timescale", 0L);
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("selectedMediaArray", new java.util.ArrayList<>());
        values.put("actionAtItemEnd", 1L);
        values.put("forwardEndTime", time);
        values.put("reverseEndTime", time);
        String propertyEvent = "Media request PUT /setProperty (";
        List<String> sent = new ArrayList<>();
        for (Map.Entry<String, Object> property : values.entrySet()) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("value", property.getValue());
            byte[] payload = BplistCodec.write(body);
            RtspReply set = safari.exchange("PUT", "/setProperty?" + property.getKey(), PLIST,
                    payload);
            assertEquals(fixture.log(), 200, set.status());
            assertEquals(Map.of("errorCode", 0L), BplistCodec.readDictionary(set.body()));
            sent.add(propertyEvent + payload.length + " bytes)");
        }
        safari.rate(1);
        assertEquals(sent, fixture.log().lines().filter(line -> line.startsWith(propertyEvent))
                .collect(java.util.stream.Collectors.toList()));

        fixture.playback.report(PlaybackStatus.LOADING);
        fixture.playback.report(PlaybackStatus.PLAYING);
        Map<String, Object> playing = safari.awaitEvent(PlaybackTest.state("playing"), 5_000);
        assertNotNull(fixture.log(), playing);
        assertEquals(List.of("loading", "playing"), PlaybackTest.states(safari));
        // Each event names the session of the requests it answers.
        assertEquals(safari.sessionId(), playing.get("session"));
        assertEquals("video", playing.get("category"));
        assertEquals(fixture.log(), List.of("playback play " + MOVIE, "playback rate 1.0"),
                fixture.sink.events());
    }

    /**
     * Safari reads the state a few milliseconds after its play request. While the video
     * loads it is told where the video will start and no length: told a length of 0, it
     * asked the receiver to move to second 0.
     */
    @Test public void aVideoThatLoadsStatesItsStartAndNoLength() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender safari = fixture.sender(new FakeSender.Options()).playback();
        safari.playAsSafari(MOVIE, 0.8746033310890198, 39.357152132, "file");
        fixture.playback.state(PlaybackState.builder().position(39.357152132).build());
        assertEquals(Map.of("position", 39.357152132, "rate", 0.0, "readyToPlay", false),
                safari.playbackInfo());

        // Loaded: everything is stated, the length first of all.
        fixture.playback.state(PlaybackState.builder().duration(45).position(39.5).rate(1)
                .readyToPlay(true).buffer(false, false, true).seekable(0, 45).build());
        Map<String, Object> loaded = safari.playbackInfo();
        assertEquals(9, loaded.size());
        assertEquals(45.0, loaded.get("duration"));
        assertEquals(39.5, loaded.get("position"));

        // A move asked for is answered at once with where the video goes.
        PlaybackState moved = PlaybackState.builder().duration(45).position(12).rate(1)
                .readyToPlay(true).seekable(0, 45).build().at(27);
        assertEquals(27.0, moved.positionSeconds, 0);
        assertEquals(45.0, moved.durationSeconds, 0);
        assertEquals(1.0, moved.rate, 0);
        assertTrue(moved.readyToPlay);
        assertEquals(1, moved.seekableRanges.size());
    }

    /**
     * For Safari a video that reached its end is still there: asked to play it again, it
     * sends a seek to the start, then the speed 1, and shows the video as playing.
     */
    @Test public void anEndedVideoPlaysAgainWhenItsSenderAsks() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender safari = fixture.sender(new FakeSender.Options()).playback();
        safari.openEvents();
        safari.playAsSafari(MOVIE, 0.6029115319252014, 14.469877633, "file");
        fixture.playback.report(PlaybackStatus.PLAYING);
        fixture.playback.report(PlaybackStatus.ENDED);
        assertNotNull(fixture.log(), safari.awaitEvent(PlaybackTest.state("stopped"), 5_000));

        safari.scrub(0);
        safari.rate(1);
        assertEquals(fixture.log(), List.of("playback play " + MOVIE, "playback play " + MOVIE),
                fixture.sink.events());
        PlaybackRequest again = fixture.playback.requests().get(1);
        assertEquals(0.0, again.startSeconds, 0);
        assertEquals(0.0, again.startFraction, 0);
        assertEquals(1.0, again.rate, 0);
        assertEquals("file", again.parameters.get("mediaType"));
        // It is a video like any other from here on: reported, driven, read.
        fixture.playback.state(PlaybackState.builder().duration(24).readyToPlay(true).build());
        fixture.playback.report(PlaybackStatus.PLAYING);
        assertEquals(List.of("playing", "stopped", "playing"), awaitStates(safari, 3));
        assertEquals(24.0, safari.playbackInfo().get("duration"));

        // Ended once more, and asked again from the middle.
        fixture.playback.report(PlaybackStatus.ENDED);
        assertEquals(4, awaitStates(safari, 4).size());
        safari.scrub(12.5);
        safari.rate(1);
        assertEquals(12.5, fixture.playback.requests().get(2).startSeconds, 0);
    }

    @Test public void anEndedVideoStaysEndedUnlessItsOwnSenderPlaysIt() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender safari = fixture.sender(new FakeSender.Options()).playback();
        PlaybackSender other = fixture.sender(new FakeSender.Options()).playback();
        safari.playAsSafari(MOVIE, 0, 0, "file");
        fixture.playback.report(PlaybackStatus.ENDED);

        // A pause, a seek alone, or the speed of another sender start nothing.
        safari.rate(0);
        safari.scrub(3);
        other.rate(1);
        assertEquals(fixture.log(), List.of("playback play " + MOVIE), fixture.sink.events());

        // What Safari sends when its page goes away: the video is off its list.
        safari.removeAsSafari();
        safari.rate(1);
        assertEquals(fixture.log(), List.of("playback play " + MOVIE), fixture.sink.events());
    }

    /**
     * When its page goes away Safari pauses the video and takes it off its list, and
     * sends no stop: the video stayed on the screen of the receiver, paused, for ever.
     */
    @Test public void aVideoItsSenderRemovesEndsThoughNoStopFollows() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender safari = fixture.sender(new FakeSender.Options()).playback();
        safari.openEvents();
        safari.playAsSafari(MOVIE, 0, 0, "file");
        fixture.playback.report(PlaybackStatus.PLAYING);

        // A removal that names a video of before changes nothing.
        safari.removeItem("AC1969E3-ACA7-443C-B526-4A21406AF982");
        assertEquals(fixture.log(), List.of("playback play " + MOVIE), fixture.sink.events());

        safari.rate(0);
        safari.removeAsSafari();
        assertEquals(fixture.log(), List.of("playback play " + MOVIE, "playback rate 0.0",
                "playback stop"), fixture.sink.events());
        assertEquals(Map.of("readyToPlay", false), safari.playbackInfo());
        // Its sender asked: it is told nothing of the end. Its events reach it in their order,
        // on a thread of the channel: what the removal told would come before the event of
        // its next video.
        safari.playAsSafari(MOVIE, 0, 0, "file");
        fixture.playback.report(PlaybackStatus.PLAYING);
        assertEquals(fixture.log(), List.of("playing", "playing"), awaitStates(safari, 2));
    }

    @Test public void theVideoOfAnotherSenderIsNotRemoved() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender safari = fixture.sender(new FakeSender.Options()).playback();
        PlaybackSender other = fixture.sender(new FakeSender.Options()).playback();
        safari.playAsSafari(MOVIE, 0, 0, "file");
        other.playAsSafari(MOVIE + "?other", 0, 0, "file");
        // The first sender takes its own video off its list after it was replaced.
        safari.removeAsSafari();
        // And no sender takes away the video of another, whatever name it gives.
        safari.removeItem(other.lastItem());
        assertEquals(fixture.log(), List.of("playback play " + MOVIE,
                "playback play " + MOVIE + "?other"), fixture.sink.events());
    }

    @Test public void aVideoThatFailedDoesNotPlayAgain() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender safari = fixture.sender(new FakeSender.Options()).playback();
        safari.playAsSafari(MOVIE, 0, 0, "file");
        fixture.playback.report(PlaybackStatus.FAILED);
        safari.scrub(0);
        safari.rate(1);
        assertEquals(fixture.log(), List.of("playback play " + MOVIE), fixture.sink.events());
    }

    @Test public void aStopForgetsTheEndedVideo() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender safari = fixture.sender(new FakeSender.Options()).playback();
        safari.playAsSafari(MOVIE, 0, 0, "file");
        fixture.playback.report(PlaybackStatus.ENDED);
        safari.stop();
        safari.rate(1);
        assertEquals(fixture.log(), List.of("playback play " + MOVIE), fixture.sink.events());
    }

    @Test public void aSessionThatTakesTheSoundForgetsTheEndedVideo() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender safari = fixture.sender(new FakeSender.Options()).playback();
        safari.playAsSafari(MOVIE, 0, 0, "file");
        fixture.playback.report(PlaybackStatus.ENDED);
        FakeSender music = companionSession("Music");
        music.setupAudio();
        safari.rate(1);
        List<String> events = fixture.sink.events();
        assertEquals(fixture.log(), List.of("playback play " + MOVIE, "opened Music"),
                events.subList(0, 2));
        assertFalse(fixture.log(),
                events.subList(1, events.size()).contains("playback play " + MOVIE));
    }

    /** The states of the events received, once there are {@code count} of them. */
    private static List<Object> awaitStates(PlaybackSender sender, int count) throws Exception {
        for (int i = 0; i < 500 && PlaybackTest.states(sender).size() < count; i++) {
            Thread.sleep(10);
        }
        return PlaybackTest.states(sender);
    }

    /**
     * Before the play request Safari opens, on a connection of its own, a session with
     * every step of a mirroring one and no stream. The receiver used to close it for the
     * video; it must stay, for Safari keeps talking on it.
     */
    @Test public void theSessionSafariOpensFirstOutlivesItsPlayRequest() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        FakeSender mac = companionSession("Mac");

        PlaybackSender safari = mac.playback();
        safari.serverInfo();
        safari.openEvents();
        safari.playAsSafari(MOVIE, 0.6029115319252014, 14.469877633, "file");
        fixture.playback.state(PlaybackState.builder().duration(24).readyToPlay(true).build());
        fixture.playback.report(PlaybackStatus.PLAYING);
        assertNotNull(fixture.log(), safari.awaitEvent(PlaybackTest.state("playing"), 5_000));

        // The session answers as before, and its sink never heard that it closed.
        mac.feedback();
        assertEquals(fixture.log(), List.of("opened Mac", "playback play " + MOVIE),
                fixture.sink.events());
        assertFalse(fixture.log(), mac.sessionLost());
        assertEquals(24.0, safari.playbackInfo().get("duration"));

        // The sender ends both itself.
        safari.stop();
        assertTrue(mac.teardownSession(5_000));
        assertEquals(fixture.log(), List.of("opened Mac", "playback play " + MOVIE,
                "playback stop", "closed Mac"), fixture.sink.events());
    }

    @Test public void aSessionThatSetsUpSoundBesideAVideoStopsIt() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        FakeSender mac = companionSession("Mac");
        PlaybackSender safari = mac.playback();
        safari.openEvents();
        safari.playAsSafari(MOVIE, 0, 0, "file");

        // Whoever asks last for the sound has it: the session, from its audio stream on.
        mac.setupAudio();
        List<String> events = fixture.sink.events();
        assertEquals(fixture.log(), List.of("opened Mac", "playback play " + MOVIE,
                "playback stop"), events.subList(0, 3));
        assertNotNull(fixture.log(), safari.awaitEvent(PlaybackTest.state("stopped"), 5_000));
        // From here on it plays sound, and the next video closes it.
        safari.playAsSafari(MOVIE, 0, 0, "file");
        assertTrue(fixture.log(), fixture.sink.saw("closed Mac"));
    }

    /** A session taken through every step up to RECORD, with no stream set up. */
    private FakeSender companionSession(String name) throws Exception {
        FakeSender sender = fixture.sender(new FakeSender.Options().name(name));
        sender.connect();
        sender.info();
        sender.pair();
        sender.setupSession();
        sender.info();
        sender.record();
        return sender;
    }
}
