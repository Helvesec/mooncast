package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.PlaybackState;
import tv.mooncast.receiver.airplay.PlaybackStatus;

/**
 * One screen, several ways to ask for it. The rule is the same between mirroring and media
 * requests as between two mirroring senders: whoever asked last has the screen, and whoever
 * had it hears that it is over before the newcomer shows anything.
 */
public final class ScreenArbitrationTest {
    private static final String MOVIE = "http://media.example/movie.mp4";

    @Rule public final Timeout limit = Timeout.seconds(30);

    private ReceiverFixture fixture;

    @After public void stop() {
        if (fixture != null) fixture.close();
    }

    @Test public void aVideoTakesTheScreenFromAMirroringSessionThatFlows() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        fixture.sink.discardVideoFrames();
        FakeSender mirroring = fixture.streamingSender(new FakeSender.Options().name("Mirror"));
        mirroring.startScreen(TestClip.load(), 60, 100_000);
        mirroring.startAudio(100_000);
        assertTrue(fixture.sink.await(() -> fixture.sink.videoFrameCount() >= 10
                && fixture.sink.audioFrameCount() >= 10, 5_000));

        PlaybackSender video = fixture.sender(new FakeSender.Options()).playback();
        video.play(MOVIE, 0, -1);

        List<String> events = fixture.sink.events();
        assertEquals(fixture.log(), "playback play " + MOVIE, events.get(events.size() - 1));
        assertEquals(fixture.log(), "closed Mirror", events.get(events.size() - 2));
        assertTrue(events.toString(), events.contains("videoClosed"));
        assertTrue(events.toString(), events.contains("audioClosed"));
        int framesAtTakeover = fixture.sink.videoFrameCount();
        assertTrue("the mirroring sender sees its connection close",
                mirroring.awaitClosedByReceiver(5_000));
        assertEquals("threads left by the mirroring session", new TreeSet<>(),
                ReceiverFixture.awaitOnlyThreads(5_000, "airplay-accept", "airplay-control"));
        assertEquals("no frame reaches the sink once the video has the screen",
                framesAtTakeover, fixture.sink.videoFrameCount());
        assertEquals(events.size(), fixture.sink.events().size());
    }

    @Test public void aMirroringSessionTakesTheScreenFromAVideo() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender video = fixture.sender(new FakeSender.Options()).playback();
        video.openEvents();
        video.play(MOVIE, 0, -1);
        fixture.playback.report(PlaybackStatus.PLAYING);
        fixture.playback.state(PlaybackState.builder().duration(90).readyToPlay(true).build());
        assertNotNull(video.awaitEvent(PlaybackTest.state("playing"), 5_000));

        FakeSender mirroring = fixture.streamingSender(new FakeSender.Options().name("Mirror"));
        mirroring.startScreen(TestClip.load(), 60, 20);
        assertTrue(fixture.sink.await(() -> fixture.sink.videoFrameCount() == 20, 5_000));

        // The player is stopped before the sink hears of the session that replaces it.
        assertEquals(fixture.log(), List.of("playback play " + MOVIE, "playback stop",
                "opened Mirror"), fixture.sink.events().subList(0, 3));
        Map<String, Object> stopped = video.awaitEvent(PlaybackTest.state("stopped"), 5_000);
        assertNotNull(fixture.log(), stopped);
        assertEquals("video", stopped.get("category"));
        assertEquals(List.of("playing", "stopped"), PlaybackTest.states(video));
        // The video is gone for its sender, whose requests no longer reach the player.
        assertEquals(Map.of("readyToPlay", false), video.playbackInfo());
        video.rate(0);
        fixture.playback.report(PlaybackStatus.PAUSED);
        assertTrue(mirroring.teardownSession(5_000));
        assertEquals(1, fixture.sink.events().stream()
                .filter(event -> event.startsWith("playback") && !event.contains("play "))
                .count());
        assertEquals(List.of("playing", "stopped"), PlaybackTest.states(video));
    }

    @Test public void aPhotoAndAMirroringSessionReplaceEachOther() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender photos = fixture.sender(new FakeSender.Options()).playback();
        photos.openEvents();
        photos.photo(new byte[] {(byte) 0xff, (byte) 0xd8, 1}, "one", null);

        FakeSender mirroring = fixture.streamingSender(new FakeSender.Options().name("Mirror"));
        // The photo goes when the session asks for the screen, with its screen stream,
        // and before anything of that stream reaches the sink.
        assertEquals(fixture.log(), List.of("playback photo one", "opened Mirror",
                "playback photoCleared"), fixture.sink.events().subList(0, 3));
        Map<String, Object> stopped = photos.awaitEvent(PlaybackTest.state("stopped"), 5_000);
        assertNotNull(fixture.log(), stopped);
        assertEquals("photo", stopped.get("category"));

        photos.photo(new byte[] {(byte) 0xff, (byte) 0xd8, 2}, "two", null);
        List<String> events = fixture.sink.events();
        assertEquals(fixture.log(), List.of("closed Mirror", "playback photo two"),
                events.subList(events.size() - 2, events.size()));
        assertTrue(mirroring.awaitClosedByReceiver(5_000));
    }

    @Test public void aPhotoLeavesTheSoundOfASessionWithoutAScreenAlone() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        FakeSender music = soundOnly("Music");
        music.startAudio(100_000);
        assertTrue(fixture.sink.await(() -> fixture.sink.audioFrameCount() >= 10, 5_000));

        PlaybackSender photos = fixture.sender(new FakeSender.Options()).playback();
        photos.openEvents();
        photos.photo(new byte[] {(byte) 0xff, (byte) 0xd8, 1}, "one", null);
        // The photo has the screen, the music keeps the sound: neither asked for the other's.
        int heard = fixture.sink.audioFrameCount();
        assertTrue(fixture.log(),
                fixture.sink.await(() -> fixture.sink.audioFrameCount() >= heard + 20, 5_000));
        music.feedback();
        List<String> events = fixture.sink.events();
        assertEquals(fixture.log(), "playback photo one", events.get(events.size() - 1));
        assertEquals(fixture.log(), "opened Music", events.get(0));
        assertTrue(events.toString(), events.stream().noneMatch(
                event -> event.startsWith("closed") || event.startsWith("audioClosed")));

        // A video brings its own sound: it takes the screen and the sound.
        PlaybackSender video = fixture.sender(new FakeSender.Options()).playback();
        video.play(MOVIE, 0, -1);
        events = fixture.sink.events();
        assertEquals(fixture.log(), List.of("closed Music", "playback photoCleared",
                "playback play " + MOVIE), events.subList(events.size() - 3, events.size()));
        assertTrue(music.awaitClosedByReceiver(5_000));
    }

    @Test public void aSessionWithoutAScreenLeavesAPhotoAloneAndStopsAVideo() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender photos = fixture.sender(new FakeSender.Options()).playback();
        photos.openEvents();
        photos.photo(new byte[] {(byte) 0xff, (byte) 0xd8, 1}, "one", null);

        FakeSender music = soundOnly("Music");
        music.startAudio(30);
        assertTrue(fixture.sink.await(() -> fixture.sink.audioFrameCount() >= 30, 5_000));
        assertEquals(fixture.log(), List.of("playback photo one", "opened Music"),
                fixture.sink.events().subList(0, 2));
        assertFalse(fixture.log(), fixture.sink.saw("playback photoCleared"));
        assertEquals("the sender of the photo is told nothing", List.of(), photos.events());
        // The photo is still its sender's to replace and to take away.
        photos.photo(new byte[] {(byte) 0xff, (byte) 0xd8, 2}, "two", null);
        photos.stop();
        assertTrue(fixture.log(), fixture.sink.saw("playback photoCleared"));
        assertFalse(fixture.log(), fixture.sink.saw("closed Music"));
        assertTrue(music.teardownSession(5_000));

        // A video is heard as well as seen: the session that brings sound stops it.
        PlaybackSender video = fixture.sender(new FakeSender.Options()).playback();
        video.openEvents();
        video.play(MOVIE, 0, -1);
        soundOnly("Radio");
        List<String> events = fixture.sink.events();
        assertEquals(fixture.log(), List.of("playback play " + MOVIE, "playback stop",
                "opened Radio"), events.subList(events.size() - 4, events.size() - 1));
        assertNotNull(fixture.log(), video.awaitEvent(PlaybackTest.state("stopped"), 5_000));
    }

    @Test public void aPhotoIsClearedWhenASessionSetsUpItsScreenNotBefore() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender photos = fixture.sender(new FakeSender.Options()).playback();
        photos.openEvents();
        photos.photo(new byte[] {(byte) 0xff, (byte) 0xd8, 1}, "one", null);

        FakeSender sender = soundOnly("Late screen");
        assertFalse(fixture.log(), fixture.sink.saw("playback photoCleared"));
        sender.setupScreen();
        List<String> events = fixture.sink.events();
        assertEquals(fixture.log(), "playback photoCleared", events.get(events.size() - 1));
        assertNotNull(fixture.log(), photos.awaitEvent(PlaybackTest.state("stopped"), 5_000));
        // From here on the session shows the screen, and a photo closes it whole.
        photos.photo(new byte[] {(byte) 0xff, (byte) 0xd8, 2}, "two", null);
        events = fixture.sink.events();
        assertEquals(fixture.log(), List.of("closed Late screen", "playback photo two"),
                events.subList(events.size() - 2, events.size()));
        assertTrue(sender.awaitClosedByReceiver(5_000));
    }

    /** A sender of sound and no screen, as a computer that takes the receiver for speakers. */
    private FakeSender soundOnly(String name) throws Exception {
        FakeSender sender = fixture.sender(new FakeSender.Options().name(name));
        sender.connect();
        sender.info();
        sender.pair();
        sender.setupSession();
        sender.setupAudio();
        sender.record();
        return sender;
    }

    @Test public void aVideoFromAnotherSenderReplacesTheVideoAndItsSenderHearsIt()
            throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender first = fixture.sender(new FakeSender.Options()).playback();
        PlaybackSender second = fixture.sender(new FakeSender.Options()).playback();
        first.openEvents();
        second.openEvents();
        first.play(MOVIE, 0, -1);
        fixture.playback.state(PlaybackState.builder().duration(90).readyToPlay(true).build());

        second.play(MOVIE + "?second", 0, -1);
        assertNotNull(fixture.log(), first.awaitEvent(PlaybackTest.state("stopped"), 5_000));
        // The first sender has nothing left to stop; the video of the second plays on.
        first.stop();
        assertEquals(Map.of("readyToPlay", false), first.playbackInfo());
        assertEquals(90.0, second.playbackInfo().get("duration"));
        assertEquals(List.of("playback play " + MOVIE, "playback play " + MOVIE + "?second"),
                fixture.sink.events());
        // A late report of the player that was replaced is not taken for the new video's.
        fixture.playback.listener(0).onPlaybackStatus(PlaybackStatus.ENDED);
        fixture.playback.listener(1).onPlaybackStatus(PlaybackStatus.PLAYING);
        assertNotNull(second.awaitEvent(PlaybackTest.state("playing"), 5_000));
        assertEquals(List.of("playing"), PlaybackTest.states(second));
        assertEquals(List.of("stopped"), PlaybackTest.states(first));
    }

    @Test public void theScreenChangesHandsManyTimesWithoutLeavingAnything() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender video = fixture.sender(new FakeSender.Options()).playback();
        video.openEvents();
        for (int round = 0; round < 5; round++) {
            video.play(MOVIE + "?round=" + round, 0, -1);
            FakeSender mirroring = fixture.streamingSender(
                    new FakeSender.Options().name("Mirror " + round));
            mirroring.startScreen(TestClip.load(), 120, 5);
            int frames = 5 * (round + 1);
            assertTrue(fixture.log(),
                    fixture.sink.await(() -> fixture.sink.videoFrameCount() == frames, 5_000));
        }
        video.play(MOVIE + "?last", 0, -1);
        video.stop();
        video.close();

        int plays = 0;
        int stops = 0;
        int opened = 0;
        int closed = 0;
        for (String event : fixture.sink.events()) {
            if (event.startsWith("playback play")) plays++;
            if (event.equals("playback stop")) stops++;
            if (event.startsWith("opened")) opened++;
            if (event.startsWith("closed")) closed++;
        }
        assertEquals(fixture.log(), List.of(6, 6, 5, 5), List.of(plays, stops, opened, closed));
        assertEquals("threads left once every sender is gone", new TreeSet<>(),
                ReceiverFixture.awaitOnlyThreads(5_000, "airplay-accept"));
    }
}
