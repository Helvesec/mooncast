package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.AirPlayReceiver;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackState;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverConfig;
import tv.mooncast.receiver.airplay.ReceiverIdentity;
import tv.mooncast.receiver.protocol.BplistCodec;

/** A sender hands over the address of a video and drives what the receiver plays by itself. */
public final class PlaybackTest {
    private static final String MOVIE = "http://media.example/movies/trailer.m3u8?token=a&b=2";

    @Rule public final Timeout limit = Timeout.seconds(30);

    private ReceiverFixture fixture;

    @After public void stop() {
        if (fixture != null) fixture.close();
    }

    @Test public void aVideoIsPlayedDrivenReadAndStopped() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();

        Map<String, Object> server = sender.serverInfo();
        assertEquals(0x8004293L, server.get("features"));
        assertEquals(fixture.receiver.info().airPlayTxt().get("deviceid"), server.get("deviceid"));

        sender.openEvents();
        // Before anything plays, a sender that asks is told to wait, and nothing else.
        assertEquals(Map.of("readyToPlay", false), sender.playbackInfo());

        sender.play(MOVIE, 0.25, 30.5);
        assertEquals(List.of("playback play " + MOVIE), fixture.sink.events());
        PlaybackRequest request = fixture.playback.requests().get(0);
        assertEquals(MOVIE, request.location);
        assertEquals(0.25, request.startFraction, 0);
        assertEquals(30.5, request.startSeconds, 0);
        assertEquals(1.0, request.rate, 0);
        assertTrue(request.parameters.containsKey("uuid"));

        fixture.playback.report(PlaybackStatus.LOADING);
        Map<String, Object> loading = sender.awaitEvent(state("loading"), 5_000);
        assertNotNull(fixture.log(), loading);
        assertEquals("POST /event", loading.get("request"));
        assertEquals("text/x-apple-plist+xml", loading.get("contentType"));
        assertEquals(sender.sessionId(), loading.get("session"));
        assertEquals("video", loading.get("category"));
        assertEquals(1L, loading.get("sessionID"));

        fixture.playback.state(PlaybackState.builder().duration(120.5).position(31.25).rate(1)
                .readyToPlay(true).buffer(false, false, true)
                .loaded(30.5, 20).seekable(0, 120.5).build());
        fixture.playback.report(PlaybackStatus.PLAYING);
        assertNotNull(sender.awaitEvent(state("playing"), 5_000));

        Map<String, Object> info = sender.playbackInfo();
        assertEquals(120.5, info.get("duration"));
        assertEquals(31.25, info.get("position"));
        assertEquals(1.0, info.get("rate"));
        assertEquals(true, info.get("readyToPlay"));
        assertEquals(false, info.get("playbackBufferEmpty"));
        assertEquals(false, info.get("playbackBufferFull"));
        assertEquals(true, info.get("playbackLikelyToKeepUp"));
        assertEquals(List.of(Map.of("start", 30.5, "duration", 20.0)),
                info.get("loadedTimeRanges"));
        assertEquals(List.of(Map.of("start", 0.0, "duration", 120.5)),
                info.get("seekableTimeRanges"));
        assertEquals(9, info.size());
        assertArrayEquals(new double[] {120.5, 31.25}, sender.position(), 1e-9);

        sender.scrub(42.125);
        sender.rate(0);
        fixture.playback.report(PlaybackStatus.PAUSED);
        assertNotNull(sender.awaitEvent(state("paused"), 5_000));
        sender.rate(1);
        sender.stop();
        assertEquals(List.of("playback play " + MOVIE, "playback seek 42.125",
                "playback rate 0.0", "playback rate 1.0", "playback stop"),
                fixture.sink.events());

        // The sender asked for the stop: it is told nothing, and nothing plays any more.
        assertEquals(Map.of("readyToPlay", false), sender.playbackInfo());
        sender.scrub(10);
        assertEquals("a seek after the stop reaches no player", 5, fixture.sink.events().size());
        assertEquals(List.of("loading", "playing", "paused"), states(sender));
        assertTrue(fixture.log().contains("video request (an address of "
                + MOVIE.length() + " characters)"));
        assertFalse(fixture.log().contains("media.example"));
        assertFalse(fixture.log(), fixture.log().contains("token=a"));
    }

    @Test public void theEndOfTheVideoIsToldOnceAndNothingFollowsIt() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        sender.openEvents();
        sender.play(MOVIE, 0, -1);
        assertTrue(Double.isNaN(fixture.playback.requests().get(0).startSeconds));
        fixture.playback.report(PlaybackStatus.PLAYING);
        fixture.playback.report(PlaybackStatus.PLAYING);
        fixture.playback.report(PlaybackStatus.ENDED);
        Map<String, Object> ended = sender.awaitEvent(state("stopped"), 5_000);
        assertNotNull(fixture.log(), ended);
        assertEquals("ended", ended.get("reason"));

        // A player that reports late, and a sender that still drives, reach nothing.
        fixture.playback.report(PlaybackStatus.PLAYING);
        fixture.playback.report(PlaybackStatus.ENDED);
        sender.scrub(3);
        sender.stop();
        assertEquals(Map.of("readyToPlay", false), sender.playbackInfo());
        assertEquals("the player that ended is not told to stop",
                List.of("playback play " + MOVIE), fixture.sink.events());

        // The next video gets the next number, and its failure is told as such.
        sender.play(MOVIE + "&next", 0, -1);
        fixture.playback.listener(0).onPlaybackStatus(PlaybackStatus.PAUSED);
        fixture.playback.report(PlaybackStatus.FAILED);
        Map<String, Object> failed = sender.awaitEvent(
                event -> "error".equals(event.get("reason")), 5_000);
        assertNotNull(fixture.log(), failed);
        assertEquals("stopped", failed.get("state"));
        assertEquals(2L, failed.get("sessionID"));
        assertEquals(List.of("playing", "stopped", "stopped"), states(sender));
    }

    @Test public void aPlayRequestIsReadInItsThreeForms() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();

        sender.playWithText(MOVIE, 0.5);
        sender.playWithXml(MOVIE + "&xml", 0.75);
        Map<String, Object> rich = new LinkedHashMap<>();
        rich.put("Content-Location", MOVIE + "&rich");
        rich.put("Start-Position-Seconds", 12L);
        rich.put("rate", 0.0);
        rich.put("startDate", new Date(1_794_659_445_000L));
        rich.put("volume", 0.5f);
        assertEquals(200, sender.exchange("POST", "/play", "application/x-apple-binary-plist",
                BplistCodec.write(rich)).status());

        List<PlaybackRequest> requests = fixture.playback.requests();
        assertEquals(MOVIE, requests.get(0).location);
        assertEquals(0.5, requests.get(0).startFraction, 0);
        assertTrue(Double.isNaN(requests.get(0).startSeconds));
        assertEquals(1.0, requests.get(0).rate, 0);
        assertEquals(MOVIE + "&xml", requests.get(1).location);
        assertEquals(0.75, requests.get(1).startFraction, 0);
        assertEquals(MOVIE + "&rich", requests.get(2).location);
        assertEquals(0.0, requests.get(2).startFraction, 0);
        assertEquals(12.0, requests.get(2).startSeconds, 0);
        assertEquals(0.0, requests.get(2).rate, 0);
        assertEquals(new Date(1_794_659_445_000L), requests.get(2).parameters.get("startDate"));
        // One sender, one video at a time: each replaced the one before without a stop.
        assertEquals(List.of("playback play " + MOVIE, "playback play " + MOVIE + "&xml",
                "playback play " + MOVIE + "&rich"), fixture.sink.events());
    }

    @Test public void requestsThatCannotBeServedAreRefusedAndChangeNothing() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        sender.play(MOVIE, 0, -1);

        assertEquals(400, sender.exchange("POST", "/play", "text/parameters",
                "Start-Position: 0.5\n".getBytes(StandardCharsets.US_ASCII)).status());
        assertEquals(400, sender.exchange("POST", "/play", "application/x-apple-binary-plist",
                "bplist00 and nothing a list is made of".getBytes(StandardCharsets.US_ASCII))
                .status());
        assertEquals(400, sender.exchange("POST", "/scrub?position=soon", null, null).status());
        assertEquals(400, sender.exchange("POST", "/scrub?position=-4", null, null).status());
        assertEquals(400, sender.exchange("POST", "/scrub", null, null).status());
        assertEquals(400, sender.exchange("POST", "/rate?value=NaN", null, null).status());
        assertEquals(400, sender.exchange("PUT", "/photo", "image/jpeg", new byte[0]).status());
        assertEquals(List.of("playback play " + MOVIE), fixture.sink.events());
        // The connection survives a refusal, and the video is still driven.
        sender.rate(0);
        assertEquals(List.of("playback play " + MOVIE, "playback rate 0.0"),
                fixture.sink.events());
    }

    @Test public void anAddressThePlayerMustNotOpenIsRefused() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        String[] refused = {
            "file:///data/data/tv.mooncast/shared_prefs/secrets.xml",
            "content://com.android.contacts/contacts/1",
            "http://127.0.0.1:5555/",
            "javascript:alert(1)",
            "rtsp://10.0.0.1/x",
            "mlhls://localhost/master.m3u8",
            "../relative",
            "http://localhost/film.mp4",
            "https://LocalHost./film.mp4",
            "http://[::1]:8080/film.mp4",
            "http://0.0.0.0/film.mp4",
            "http://169.254.169.254/latest/meta-data",
            "http://[fe80::1]/film.mp4",
            "http://user@127.0.0.1/film.mp4",
            "http:///film.mp4",
        };
        for (String address : refused) {
            assertEquals(address, 400, sender.exchange("POST", "/play", "text/parameters",
                    ("Content-Location: " + address + "\n").getBytes(StandardCharsets.UTF_8))
                    .status());
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("Content-Location", address);
            assertEquals(address, 400, sender.exchange("POST", "/play",
                    "application/x-apple-binary-plist", BplistCodec.write(body)).status());
        }
        assertEquals("no refused address reaches the player", List.of(), fixture.sink.events());
        assertTrue(fixture.log(), fixture.log().contains("scheme \"file\""));

        // A sender serves its own files from its address on the local network.
        String[] played = {
            "http://192.168.7.20:7000/film.mp4",
            "HTTPS://Media.Example/live/master.m3u8?token=a|b",
            "http://[fd00::20]:7000/film.mp4",
        };
        List<String> expected = new ArrayList<>();
        for (String address : played) {
            sender.playWithText(address, 0);
            expected.add("playback play " + address);
        }
        assertEquals(expected, fixture.sink.events());
    }

    @Test public void numbersNoPlayerCanUseNeverReachIt() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();

        // In a play request a number that means nothing is as good as absent: the video
        // is worth more than the number.
        assertEquals(200, sender.exchange("POST", "/play", "text/parameters",
                ("Content-Location: " + MOVIE + "\nStart-Position: NaN\n"
                        + "Start-Position-Seconds: NaN\nrate: NaN\n")
                        .getBytes(StandardCharsets.US_ASCII)).status());
        Map<String, Object> wild = new LinkedHashMap<>();
        wild.put("Content-Location", MOVIE);
        wild.put("Start-Position", -4.0);
        wild.put("Start-Position-Seconds", 1e300);
        wild.put("rate", -7.0);
        assertEquals(200, sender.exchange("POST", "/play", "application/x-apple-binary-plist",
                BplistCodec.write(wild)).status());
        assertEquals(200, sender.exchange("POST", "/play", "text/parameters",
                ("Content-Location: " + MOVIE + "\nStart-Position: 3\n"
                        + "Start-Position-Seconds: Infinity\nrate: 1e9\n")
                        .getBytes(StandardCharsets.US_ASCII)).status());
        List<PlaybackRequest> requests = fixture.playback.requests();
        assertEquals(3, requests.size());
        double[][] expected = {{0, 1}, {0, 0}, {1, 2}};
        for (int i = 0; i < 3; i++) {
            assertEquals("share " + i, expected[i][0], requests.get(i).startFraction, 0);
            assertTrue("seconds " + i, Double.isNaN(requests.get(i).startSeconds));
            assertEquals("rate " + i, expected[i][1], requests.get(i).rate, 0);
        }

        // While it plays, a number that means nothing is refused, and the player hears none.
        int before = fixture.sink.events().size();
        for (String target : new String[] {"/rate?value=NaN", "/rate?value=-5",
                "/rate?value=1e9", "/rate?value=Infinity", "/rate?value=2.5",
                "/scrub?position=1e300", "/scrub?position=NaN", "/scrub?position=Infinity",
                "/scrub?position=-0.5"}) {
            assertEquals(target, 400, sender.exchange("POST", target, null, null).status());
        }
        assertEquals(before, fixture.sink.events().size());
        sender.rate(2);
        sender.scrub(0);
        List<String> events = fixture.sink.events();
        assertEquals(List.of("playback rate 2.0", "playback seek 0.000"),
                events.subList(before, events.size()));
    }

    @Test public void aLiveStreamWithoutADurationIsStillDescribed() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        sender.play(MOVIE, 0, -1);

        // What players answer for a stream without an end: no number, or a number that is
        // a flag. The sender must get its answer every second all the same.
        double[] unknown = {Double.NaN, Double.POSITIVE_INFINITY, -9.223372036854776E15};
        for (double duration : unknown) {
            fixture.playback.state(PlaybackState.builder().duration(duration).position(3)
                    .rate(1).readyToPlay(true).loaded(0, duration).loaded(1, 5)
                    .seekable(Double.NaN, 4).seekable(2, 6).build());
            Map<String, Object> info = sender.playbackInfo();
            assertEquals(0.0, info.get("duration"));
            assertEquals(3.0, info.get("position"));
            assertEquals(true, info.get("readyToPlay"));
            assertEquals(List.of(Map.of("start", 1.0, "duration", 5.0)),
                    info.get("loadedTimeRanges"));
            assertEquals(List.of(Map.of("start", 2.0, "duration", 6.0)),
                    info.get("seekableTimeRanges"));
            assertArrayEquals(new double[] {0, 3}, sender.position(), 0);
        }
        fixture.playback.state(PlaybackState.builder().duration(10).position(Double.NaN)
                .rate(Double.NEGATIVE_INFINITY).build());
        Map<String, Object> info = sender.playbackInfo();
        assertEquals(0.0, info.get("position"));
        assertEquals(0.0, info.get("rate"));
        assertFalse(fixture.log(), fixture.log().contains("Request refused"));
    }

    @Test public void eventsGoToTheEventChannelWhateverOtherChannelIsOpen() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        sender.openChannel("event");
        sender.openChannel("slideshow");
        sender.play(MOVIE, 0, -1);
        fixture.playback.report(PlaybackStatus.PLAYING);
        Map<String, Object> playing = sender.awaitEvent(state("playing"), 5_000);
        assertNotNull(fixture.log(), playing);
        assertEquals("event", playing.get("channel"));

        // The channel opened last closes: the events still have theirs.
        sender.closeChannel("slideshow");
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!fixture.log().contains("(slideshow) closed")) {
            assertTrue(fixture.log(), System.nanoTime() < deadline);
            Thread.sleep(5);
        }
        fixture.playback.report(PlaybackStatus.PAUSED);
        Map<String, Object> paused = sender.awaitEvent(state("paused"), 5_000);
        assertNotNull(fixture.log(), paused);
        assertEquals("event", paused.get("channel"));
        assertFalse(fixture.log(), fixture.log().contains("not sent"));
    }

    @Test public void aSenderIsNotDrivenByTheRequestsOfAnother() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender owner = fixture.sender(new FakeSender.Options()).playback();
        PlaybackSender stranger = fixture.sender(new FakeSender.Options()).playback();
        owner.play(MOVIE, 0, -1);
        fixture.playback.state(PlaybackState.builder().duration(60).readyToPlay(true).build());

        stranger.scrub(5);
        stranger.rate(0);
        stranger.stop();
        assertEquals(Map.of("readyToPlay", false), stranger.playbackInfo());
        assertEquals(List.of("playback play " + MOVIE), fixture.sink.events());
        assertEquals(60.0, owner.playbackInfo().get("duration"));
    }

    @Test public void theSecondaryRequestsOfAVideoAreAnswered() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        sender.play(MOVIE, 0, -1);

        Map<String, Object> time = new LinkedHashMap<>();
        time.put("value", 0L);
        time.put("timescale", 0L);
        Map<String, Object> property = new LinkedHashMap<>();
        property.put("value", time);
        RtspReply set = sender.exchange("PUT", "/setProperty?forwardEndTime",
                "application/x-apple-binary-plist", BplistCodec.write(property));
        assertEquals(200, set.status());
        assertEquals(Map.of("errorCode", 0L), BplistCodec.readDictionary(set.body()));

        RtspReply get = sender.exchange("POST", "/getProperty?playbackAccessLog", null, null);
        assertEquals(200, get.status());
        assertEquals(0L, BplistCodec.readDictionary(get.body()).get("errorCode"));

        Map<String, Object> action = new LinkedHashMap<>();
        action.put("type", "playlistInsert");
        assertEquals(200, sender.exchange("POST", "/action", "application/x-apple-binary-plist",
                BplistCodec.write(action)).status());
        RtspReply themes = sender.exchange("GET", "/slideshow-features", null, null);
        assertEquals(200, themes.status());
        assertEquals(Map.of("themes", List.of(Map.of("key", "Dissolve", "name", "Dissolve"))),
                tv.mooncast.receiver.protocol.XmlPlist.readDictionary(themes.body()));
        assertTrue(fixture.log().contains("Media request PUT /setProperty ("
                + BplistCodec.write(property).length + " bytes)"));
        assertTrue(fixture.log().contains("Media request POST /action ("
                + BplistCodec.write(action).length + " bytes)"));
        assertEquals(List.of("playback play " + MOVIE), fixture.sink.events());
    }

    @Test public void theHostEndsTheVideoAndTheSenderHearsIt() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        sender.openEvents();
        sender.play(MOVIE, 0, -1);
        fixture.playback.report(PlaybackStatus.PLAYING);

        fixture.receiver.stopPlayback();
        assertNotNull(fixture.log(), sender.awaitEvent(state("stopped"), 5_000));
        assertNull(sender.events().get(sender.events().size() - 1).get("reason"));
        assertEquals(List.of("playback play " + MOVIE, "playback stop"), fixture.sink.events());
        fixture.receiver.stopPlayback();
        assertEquals(2, fixture.sink.events().size());
    }

    @Test public void aVideoStopsWhenItsSenderClosesItsChannel() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        FakeSender device = fixture.sender(new FakeSender.Options());
        PlaybackSender sender = device.playback();
        sender.openEvents();
        sender.play(MOVIE, 0, -1);
        device.close();
        assertTrue(sender.awaitEventsClosed(5_000));
        assertEquals("threads left by the sender that went away", new TreeSet<>(),
                ReceiverFixture.awaitOnlyThreads(5_000, "airplay-accept"));
        // Safari takes a video back this way, without a stop: it closes its channel and
        // plays on locally. The video must not go on here as well.
        assertEquals(List.of("playback play " + MOVIE, "playback stop"),
                fixture.sink.awaitEvents(2, 5_000));

        fixture.receiver.close();
        assertEquals(List.of("playback play " + MOVIE, "playback stop"), fixture.sink.events());
        assertEquals("threads left after the receiver", new TreeSet<>(),
                ReceiverFixture.awaitOnlyThreads(5_000));
    }

    @Test public void closingTheReceiverStopsTheVideoAndTheEventChannel() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        sender.openEvents();
        sender.play(MOVIE, 0, -1);

        fixture.receiver.close();
        assertTrue(sender.awaitEventsClosed(5_000));
        assertEquals(List.of("playback play " + MOVIE, "playback stop"), fixture.sink.events());
        assertEquals("threads left after the receiver", new TreeSet<>(),
                ReceiverFixture.awaitOnlyThreads(5_000));
    }

    @Test public void nothingIsShownByARequestThatTheClosingOfTheReceiverOvertakes()
            throws Exception {
        for (String target : new String[] {"POST /play", "PUT /photo"}) {
            fixture = ReceiverFixture.withPlayback();
            ReceiverFixture closing = fixture;
            PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
            // The receiver closes, from another thread and all the way, at the moment the
            // request was read and before it reaches the screen.
            fixture.onLog(line -> {
                if (!line.startsWith("Media request " + target)) return;
                Thread closer = new Thread(closing.receiver::close, "test-closer");
                closer.start();
                try {
                    closer.join();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            assertThrows(target, java.io.IOException.class, () -> {
                if (target.endsWith("play")) {
                    sender.play(MOVIE, 0, -1);
                } else {
                    sender.photo(new byte[] {(byte) 0xff, (byte) 0xd8}, "late", null);
                }
            });
            assertEquals("threads left after the receiver", new TreeSet<>(),
                    ReceiverFixture.awaitOnlyThreads(5_000));
            // Nothing would ever stop a video, or clear a photo, shown after the close.
            assertEquals(fixture.log(), List.of(), fixture.sink.events());
            fixture.close();
        }
    }

    @Test public void withoutAPlaybackSinkNoMediaRequestIsServedAndEachIsLogged()
            throws Exception {
        fixture = new ReceiverFixture();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        assertEquals(501, sender.exchange("GET", "/server-info", null, null).status());
        assertEquals(501, sender.exchange("POST", "/play", "text/parameters",
                ("Content-Location: " + MOVIE + "\n").getBytes(StandardCharsets.US_ASCII))
                .status());
        assertEquals(501, sender.exchange("PUT", "/photo", "image/jpeg", new byte[1234]).status());
        assertEquals(501, sender.exchange("POST", "/reverse", null, null).status());
        assertTrue(fixture.log(), fixture.log().contains(
                "Not served: control request (0 bytes)"));
        assertTrue(fixture.log(), fixture.log().contains(
                "Not served: control request (1234 bytes)"));
        assertEquals(List.of(), fixture.sink.events());
        FakeSender mirroring = fixture.sender(new FakeSender.Options());
        mirroring.connect();
        assertEquals(0x8004280L, mirroring.info().get("features"));
    }

    @Test public void theMethodsAnnouncedAreThoseServed() throws Exception {
        String mirroring = "SETUP, RECORD, FLUSH, TEARDOWN, OPTIONS, "
                + "GET_PARAMETER, SET_PARAMETER, POST, GET";
        fixture = new ReceiverFixture();
        PlaybackSender plain = fixture.sender(new FakeSender.Options()).playback();
        RtspReply options = plain.exchange("OPTIONS", "*", null, null);
        assertEquals(200, options.status());
        // A receiver that only mirrors takes no PUT, and does not name it.
        assertEquals(mirroring, options.header("Public"));
        assertEquals(501, plain.exchange("PUT", "/photo", "image/jpeg", new byte[9]).status());
        fixture.close();

        fixture = ReceiverFixture.withPlayback();
        PlaybackSender media = fixture.sender(new FakeSender.Options()).playback();
        assertEquals(mirroring + ", PUT",
                media.exchange("OPTIONS", "*", null, null).header("Public"));
    }

    @Test public void aRequestNobodyKnowsIsLoggedWithItsBodySize() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender sender = fixture.sender(new FakeSender.Options()).playback();
        assertEquals(501, sender.exchange("POST", "/authorize?kind=fresh",
                "application/octet-stream", new byte[77]).status());
        assertTrue(fixture.log(), fixture.log().contains(
                "Not served: control request (77 bytes)"));
        // A known path asked for in a way nobody described is no better known.
        assertEquals(501, sender.exchange("DELETE", "/play", null, null).status());
        assertTrue(fixture.log(), fixture.log().contains("Not served: control request (0 bytes)"));
    }

    @Test public void announcingPlaybackWithoutASinkToServeItIsRefused() {
        ReceiverConfig config = ReceiverConfig.builder("Fixture", ReceiverIdentity.generate())
                .mediaPlayback(true).build();
        assertThrows(IllegalArgumentException.class,
                () -> new AirPlayReceiver(config, new CollectingSink()));
        assertThrows(IllegalArgumentException.class,
                () -> new AirPlayReceiver(config, new CollectingSink(), null));
        assertFalse(ReceiverConfig.builder("Fixture", ReceiverIdentity.generate()).build()
                .mediaPlayback);
    }

    static java.util.function.Predicate<Map<String, Object>> state(String state) {
        return event -> state.equals(event.get("state"));
    }

    static List<Object> states(PlaybackSender sender) {
        List<Object> states = new ArrayList<>();
        for (Map<String, Object> event : sender.events()) states.add(event.get("state"));
        return states;
    }
}
