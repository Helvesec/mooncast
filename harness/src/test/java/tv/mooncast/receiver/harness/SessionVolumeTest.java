package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.PlaybackState;
import tv.mooncast.receiver.airplay.PlaybackStatus;

/**
 * The volume keys of an iPhone set the volume of the session it opened before it handed a
 * video over, by a SET_PARAMETER on the connection of that session; nothing else carries
 * them. The video of that same sender hears them, and the
 * video of anybody else does not.
 */
public final class SessionVolumeTest {
    private static final String MOVIE = "http://media.example/movie.mp4";
    private static final String NEXT = "http://media.example/next.mp4";
    private static final String PHONE = "02:00:00:00:0A:01";
    private static final String OTHER_PHONE = "02:00:00:00:0A:02";

    @Rule public final Timeout limit = Timeout.seconds(30);

    private ReceiverFixture fixture;

    @After public void stop() {
        if (fixture != null) fixture.close();
    }

    /** A session taken up to RECORD with no stream: what an iPhone opens before its video. */
    private FakeSender session(String name, String device) throws Exception {
        FakeSender.Options options = new FakeSender.Options().name(name);
        if (device != null) options.device(device);
        FakeSender sender = fixture.sender(options);
        sender.connect();
        sender.info();
        sender.pair();
        sender.setupSession();
        sender.record();
        return sender;
    }

    /** The side that hands videos over of a sender that says it is {@code device}. */
    private PlaybackSender videoOf(String device) throws Exception {
        PlaybackSender video = fixture.sender(new FakeSender.Options().device(device)).playback();
        video.openEvents();
        return video;
    }

    private boolean sawPlaybackVolume() {
        return fixture.sink.events().stream().anyMatch(event -> event.startsWith("playback volume"));
    }

    private List<String> lastEvents(int count) {
        List<String> events = fixture.sink.events();
        return events.subList(Math.max(0, events.size() - count), events.size());
    }

    @Test public void theVolumeOfASessionGoesToTheVideoOfItsOwnSender() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        FakeSender phone = session("Phone", PHONE);
        PlaybackSender video = phone.playback();
        video.openEvents();
        video.handOverAsIphone(MOVIE, 0, 0, "file", false);

        phone.setVolume(-1.875);
        phone.setVolume(-3.75);
        phone.setVolume(-144);

        assertEquals(fixture.log(), List.of("opened Phone", "playback play " + MOVIE,
                "playback rate 1.0", "volume", "playback volume -1.875", "volume",
                "playback volume -3.75", "volume", "playback volume -144.0"),
                fixture.sink.events());
    }

    @Test public void theVolumeOfAnotherSenderLeavesTheVideoAlone() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        FakeSender other = session("Other", OTHER_PHONE);
        PlaybackSender theirs = videoOf(PHONE);
        theirs.play(MOVIE, 0, -1);

        other.setVolume(-20);

        // The session of the other, which set up no stream, stays open beside the video
        // and hears its volume; the video hears nothing.
        assertEquals(fixture.log(), List.of("opened Other", "playback play " + MOVIE, "volume"),
                fixture.sink.events());
    }

    @Test public void withoutADeviceNamedOnBothSidesTheVideoKeepsItsVolume() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        FakeSender nameless = session("Phone", null);
        videoOf(PHONE).play(MOVIE, 0, -1);
        nameless.setVolume(-20);
        assertTrue(fixture.log(), fixture.sink.events().contains("volume"));
        assertFalse(fixture.log(), sawPlaybackVolume());
        fixture.close();

        fixture = ReceiverFixture.withPlayback();
        FakeSender named = session("Phone", PHONE);
        PlaybackSender video = fixture.sender(new FakeSender.Options()).playback();
        video.openEvents();
        video.play(MOVIE, 0, -1);
        named.setVolume(-20);
        assertTrue(fixture.log(), fixture.sink.events().contains("volume"));
        assertFalse(fixture.log(), sawPlaybackVolume());
    }

    @Test public void theSessionMirroredUnderAVideoPassesItsVolumeOnAndHearsItToo()
            throws Exception {
        fixture = ReceiverFixture.withPlayback();
        fixture.sink.keepSessionsUnder(true);
        fixture.sink.discardVideoFrames();
        FakeSender phone = fixture.streamingSender(new FakeSender.Options().name("Phone")
                .device(PHONE));
        phone.startScreen(TestClip.load(), 60, 100_000);
        phone.startAudio(100_000);
        assertTrue(fixture.sink.await(() -> fixture.sink.videoFrameCount() >= 10
                && fixture.sink.audioFrameCount() >= 10, 5_000));
        PlaybackSender video = phone.playback();
        video.openEvents();
        video.play(MOVIE, 0, -1);
        fixture.playback.report(PlaybackStatus.PLAYING);
        fixture.playback.state(PlaybackState.builder().duration(90).readyToPlay(true)
                .position(12).rate(1).build());
        assertNotNull(fixture.log(), video.awaitEvent(PlaybackTest.state("playing"), 5_000));

        phone.setVolume(-12);

        assertEquals(fixture.log(), List.of("volume", "playback volume -12.0"), lastEvents(2));
    }

    @Test public void theSessionThatOnlyPlaysSoundUnderAVideoPassesItsVolumeOn()
            throws Exception {
        fixture = ReceiverFixture.withPlayback();
        fixture.sink.keepSessionsUnder(true);
        FakeSender phone = session("Phone", PHONE);
        phone.setupAudio();
        phone.startAudio(100_000);
        assertTrue(fixture.sink.await(() -> fixture.sink.audioFrameCount() >= 10, 5_000));
        PlaybackSender video = phone.playback();
        video.openEvents();
        video.play(MOVIE, 0, -1);
        assertTrue(fixture.log(), fixture.sink.saw("covered Phone with its sound"));

        phone.setVolume(-12);

        assertEquals(fixture.log(), List.of("volume", "playback volume -12.0"), lastEvents(2));
    }

    @Test public void aPhotoAndAVideoThatEndedHearNoVolume() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        FakeSender phone = session("Phone", PHONE);
        PlaybackSender video = phone.playback();
        video.openEvents();
        video.handOverAsIphone(MOVIE, 0, 0, "file", false);
        fixture.playback.report(PlaybackStatus.PLAYING);
        fixture.playback.report(PlaybackStatus.ENDED);
        assertNotNull(fixture.log(), video.awaitEvent(PlaybackTest.state("stopped"), 5_000));

        phone.setVolume(-9);
        assertFalse(fixture.log(), sawPlaybackVolume());

        video.photo(new byte[] {(byte) 0xff, (byte) 0xd8, 1}, "one", null);
        phone.setVolume(-12);
        assertFalse(fixture.log(), sawPlaybackVolume());
    }

    @Test public void aVideoStartsAtTheVolumeItsSenderSetOnItsSessionBefore() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        FakeSender phone = session("Phone", PHONE);
        phone.setVolume(-15);
        PlaybackSender video = phone.playback();
        video.openEvents();
        video.handOverAsIphone(MOVIE, 0, 0, "file", false);

        // The host hears the volume right after the video, before the play request is answered.
        assertEquals(fixture.log(), List.of("opened Phone", "volume", "playback play " + MOVIE,
                "playback volume -15.0", "playback rate 1.0"), fixture.sink.events());
    }

    @Test public void theNextVideoAndTheVideoPlayedAgainTakeTheLastVolume() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        FakeSender phone = session("Phone", PHONE);
        phone.setVolume(-15);
        PlaybackSender video = phone.playback();
        video.openEvents();
        video.handOverAsIphone(MOVIE, 0, 0, "file", false);
        phone.setVolume(-7.5);
        assertEquals(fixture.log(), List.of("volume", "playback volume -7.5"), lastEvents(2));

        video.play(NEXT, 0, -1);
        assertEquals(fixture.log(), List.of("playback play " + NEXT, "playback volume -7.5"),
                lastEvents(2));

        fixture.playback.report(PlaybackStatus.PLAYING);
        fixture.playback.report(PlaybackStatus.ENDED);
        assertNotNull(fixture.log(), video.awaitEvent(PlaybackTest.state("stopped"), 5_000));
        phone.setVolume(-9);
        assertEquals(fixture.log(), List.of("volume"), lastEvents(1));

        // Played again after its end, the video starts anew at the volume set meanwhile.
        video.scrub(0);
        video.rate(1);
        assertEquals(fixture.log(), List.of("playback play " + NEXT, "playback volume -9.0"),
                lastEvents(2));
    }

    @Test public void aVideoWhoseSenderSetNoVolumeStartsAsBefore() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        FakeSender phone = session("Phone", PHONE);
        PlaybackSender video = phone.playback();
        video.openEvents();
        video.handOverAsIphone(MOVIE, 0, 0, "file", false);

        assertEquals(fixture.log(), List.of("opened Phone", "playback play " + MOVIE,
                "playback rate 1.0"), fixture.sink.events());
    }

    @Test public void aVolumeSetBeforeTheSessionOpensIsItsOwn() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        // A Mac sets its volume before it opens its session.
        FakeSender phone = fixture.sender(new FakeSender.Options().name("Phone").device(PHONE));
        phone.connect();
        phone.info();
        phone.pair();
        phone.setVolume(-17.25);
        phone.setupSession();
        phone.record();
        PlaybackSender video = phone.playback();
        video.openEvents();
        video.play(MOVIE, 0, -1);

        assertEquals(fixture.log(), List.of("opened Phone", "volume", "playback play " + MOVIE,
                "playback volume -17.25"), fixture.sink.events());
    }

    @Test public void theVolumeOfASessionThatClosedIsNotTaken() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        FakeSender phone = session("Phone", PHONE);
        phone.setVolume(-15);
        assertTrue(phone.teardownSession(5_000));
        PlaybackSender video = videoOf(PHONE);
        video.play(MOVIE, 0, -1);

        assertEquals(fixture.log(), List.of("playback play " + MOVIE), lastEvents(1));
        assertFalse(fixture.log(), sawPlaybackVolume());
    }

    @Test public void theVolumeOfTheSessionOfAnotherSenderIsNotTaken() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        FakeSender other = session("Other", OTHER_PHONE);
        other.setVolume(-20);
        videoOf(PHONE).play(MOVIE, 0, -1);

        assertEquals(fixture.log(), List.of("playback play " + MOVIE), lastEvents(1));
        assertFalse(fixture.log(), sawPlaybackVolume());
    }

    @Test public void theVideoKeepsItsVolumeWhenTheSessionOfItsSenderCloses() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        FakeSender phone = session("Phone", PHONE);
        phone.setVolume(-15);
        PlaybackSender video = phone.playback();
        video.openEvents();
        video.play(MOVIE, 0, -1);
        assertEquals(fixture.log(), List.of("playback play " + MOVIE, "playback volume -15.0"),
                lastEvents(2));

        assertTrue(phone.teardownSession(5_000));

        // Nothing goes to the video once the session is closed: not a volume, not a stop.
        List<String> events = fixture.sink.events();
        List<String> after = events.subList(events.indexOf("closed Phone") + 1, events.size());
        assertTrue(fixture.log(), events.contains("closed Phone"));
        assertFalse(fixture.log(), after.stream().anyMatch(event ->
                event.startsWith("playback volume") || event.equals("playback stop")));
    }

    @Test public void aSenderReadsBackTheVolumeItLastSet() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        FakeSender phone = session("Phone", PHONE);
        // What an iPhone reads when its session opens: the gain the video gets then.
        assertEquals("volume: 0.000000\r\n", phone.readVolume());
        PlaybackSender video = phone.playback();
        video.openEvents();
        video.handOverAsIphone(MOVIE, 0, 0, "file", false);

        phone.setVolume(-1.875);
        assertEquals("volume: -1.875000\r\n", phone.readVolume());
        phone.setVolume(-144);
        assertEquals("volume: -144.000000\r\n", phone.readVolume());
        phone.setParameter("text/parameters",
                "volume: loud\r\n".getBytes(StandardCharsets.US_ASCII));
        assertEquals("volume: -144.000000\r\n", phone.readVolume());

        // Another connection, with no session so that the first stays open, reads its own.
        FakeSender other = fixture.sender(new FakeSender.Options());
        other.connect();
        assertEquals("volume: 0.000000\r\n", other.readVolume());
    }
}
