package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.PlaybackState;
import tv.mooncast.receiver.airplay.PlaybackStatus;

/**
 * A sender that mirrors its screen and hands over, on other connections, the video its page
 * plays: an iPhone does, and ended everything when the receiver closed its session for the
 * video. The session stays open under the video of its own
 * sender, its streams go on arriving, and the screen is its own again when the video is
 * over, whatever ended it. For anybody else's video the rule is the one it was.
 */
public final class MirroringUnderVideoTest {
    private static final String MOVIE = "http://media.example/movie.mp4";
    private static final String PHONE = "02:00:00:00:0A:01";
    private static final String OTHER_PHONE = "02:00:00:00:0A:02";

    @Rule public final Timeout limit = Timeout.seconds(30);

    private ReceiverFixture fixture;
    private FakeSender phone;
    private PlaybackSender video;

    @After public void stop() {
        if (fixture != null) fixture.close();
    }

    /** A phone that mirrors, pictures and sound flowing, and the side of it that hands over. */
    private void mirror(String device) throws Exception {
        fixture = ReceiverFixture.withPlayback();
        fixture.sink.keepSessionsUnder(true);
        fixture.sink.discardVideoFrames();
        FakeSender.Options options = new FakeSender.Options().name("Phone");
        if (device != null) options.device(device);
        phone = fixture.streamingSender(options);
        phone.startScreen(TestClip.load(), 60, 100_000);
        phone.startAudio(100_000);
        assertTrue(fixture.sink.await(() -> fixture.sink.videoFrameCount() >= 10
                && fixture.sink.audioFrameCount() >= 10, 5_000));
        video = phone.playback();
        video.openEvents();
    }

    private void handOver() throws Exception {
        video.play(MOVIE, 0, -1);
        fixture.playback.report(PlaybackStatus.PLAYING);
        fixture.playback.state(PlaybackState.builder().duration(90).readyToPlay(true)
                .position(12).rate(1).build());
        assertNotNull(fixture.log(), video.awaitEvent(PlaybackTest.state("playing"), 5_000));
    }

    /** The streams of the session flow: so many more pictures and frames of sound arrive. */
    private void assertStreamsFlow() throws Exception {
        int pictures = fixture.sink.videoFrameCount();
        int sound = fixture.sink.audioFrameCount();
        assertTrue(fixture.log(), fixture.sink.await(
                () -> fixture.sink.videoFrameCount() >= pictures + 20
                        && fixture.sink.audioFrameCount() >= sound + 20, 5_000));
    }

    private void assertSessionOpen() throws Exception {
        // A request on the connection of the session is served, and the session was
        // told closed to nobody.
        phone.feedback();
        assertFalse(fixture.log(), fixture.sink.events().stream()
                .anyMatch(event -> event.startsWith("closed")));
        assertFalse(phone.sessionLost());
    }

    private List<String> lastEvents(int count) {
        List<String> events = fixture.sink.events();
        return events.subList(Math.max(0, events.size() - count), events.size());
    }

    @Test public void theSessionStaysOpenUnderTheVideoOfItsOwnSender() throws Exception {
        mirror(PHONE);
        handOver();

        // The host hears that the session is covered before it hears of the video.
        assertEquals(fixture.log(), List.of("covered Phone with its sound",
                "playback play " + MOVIE), lastEvents(2));
        assertFalse(fixture.log(), fixture.sink.saw("videoClosed"));
        assertFalse(fixture.log(), fixture.sink.saw("audioClosed"));
        int underBefore = fixture.sink.videoFramesUnder();
        assertStreamsFlow();
        assertTrue("its pictures arrive as pictures of a covered session",
                fixture.sink.videoFramesUnder() >= underBefore + 20);
        assertTrue(fixture.sink.audioFramesUnder() >= 20);
        assertSessionOpen();

        // What the sender reads is true of both: the video plays, the session is open.
        Map<String, Object> read = video.playbackInfo();
        assertEquals(Boolean.TRUE, read.get("readyToPlay"));
        assertEquals(1.0, read.get("rate"));
        assertEquals(12.0, read.get("position"));
        assertEquals(List.of("playing"), PlaybackTest.states(video));
        phone.setVolume(-12);
        assertTrue(fixture.sink.awaitEvent("volume", 5_000));
    }

    @Test public void theScreenReturnsWhenTheSenderStopsItsVideo() throws Exception {
        mirror(PHONE);
        handOver();

        video.stop();

        assertEquals(fixture.log(), List.of("playback stop", "uncovered Phone"), lastEvents(2));
        int under = fixture.sink.videoFramesUnder();
        assertStreamsFlow();
        assertEquals("pictures are shown again", under, fixture.sink.videoFramesUnder());
        assertSessionOpen();
    }

    @Test public void theScreenReturnsWhenTheVideoReachesItsEnd() throws Exception {
        mirror(PHONE);
        handOver();

        fixture.playback.report(PlaybackStatus.ENDED);

        assertTrue(fixture.log(), fixture.sink.awaitEvent("uncovered Phone", 5_000));
        assertStreamsFlow();
        assertSessionOpen();
        // Its sender plays it again, as Safari does with a seek and a speed: covered again.
        video.scrub(0);
        video.rate(1);
        assertEquals(fixture.log(), List.of("covered Phone with its sound",
                "playback play " + MOVIE), lastEvents(2));
        video.stop();
        assertEquals(fixture.log(), List.of("playback stop", "uncovered Phone"), lastEvents(2));
    }

    @Test public void theEndOfAVideoOvertakenByItsReplayGivesTheScreenBackToNobody()
            throws Exception {
        mirror(PHONE);
        handOver();
        CountDownLatch ending = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        fixture.sink.uncoverHook(() -> {
            fixture.sink.uncoverHook(null);
            ending.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        // The video ends on a thread of the host, which is overtaken on its way to say so:
        // its sender plays it again meanwhile, and the host hears of that first.
        Thread player = new Thread(() -> fixture.playback.report(PlaybackStatus.ENDED));
        player.start();
        assertTrue(ending.await(5, TimeUnit.SECONDS));
        video.scrub(0);
        video.rate(1);
        release.countDown();
        player.join(5_000);

        assertEquals(fixture.log(), List.of("covered Phone with its sound",
                "playback play " + MOVIE, "uncovered Phone, late: cover 1 after cover 2"),
                lastEvents(3));
        assertTrue("the session stays under the video played again", fixture.sink.covered());
        video.stop();
        assertEquals(fixture.log(), List.of("playback stop", "uncovered Phone"), lastEvents(2));
        assertFalse(fixture.sink.covered());
    }

    @Test public void theScreenReturnsWhenTheVideoFails() throws Exception {
        mirror(PHONE);
        handOver();

        fixture.playback.report(PlaybackStatus.FAILED);

        assertTrue(fixture.log(), fixture.sink.awaitEvent("uncovered Phone", 5_000));
        assertStreamsFlow();
        assertSessionOpen();
    }

    @Test public void theScreenReturnsWhenTheSenderRemovesItsVideo() throws Exception {
        mirror(PHONE);
        video.playAsSafari(MOVIE, 0, 5, "streaming");
        assertTrue(fixture.log(), fixture.sink.saw("covered Phone with its sound"));

        video.removeAsSafari();

        assertEquals(fixture.log(), List.of("playback stop", "uncovered Phone"), lastEvents(2));
        assertStreamsFlow();
        assertSessionOpen();
    }

    @Test public void theScreenReturnsWhenTheViewerStopsTheVideoOnTheReceiver()
            throws Exception {
        mirror(PHONE);
        handOver();

        fixture.receiver.stopPlayback();

        assertEquals(fixture.log(), List.of("playback stop", "uncovered Phone"), lastEvents(2));
        assertNotNull(fixture.log(), video.awaitEvent(PlaybackTest.state("stopped"), 5_000));
        assertStreamsFlow();
        assertSessionOpen();
    }

    @Test public void theScreenReturnsWhenTheSenderClosesTheChannelOfItsVideo()
            throws Exception {
        mirror(PHONE);
        handOver();

        video.closeEvents();

        assertTrue(fixture.log(), fixture.sink.awaitEvent("uncovered Phone", 5_000));
        assertTrue(fixture.log(), fixture.sink.saw("playback stop"));
        assertStreamsFlow();
        assertSessionOpen();
    }

    @Test public void aVideoThatReplacesTheVideoKeepsTheSessionUnderUntilItsOwnEnd()
            throws Exception {
        mirror(PHONE);
        handOver();
        video.play(MOVIE + "?next", 0, -1);

        // The player of the first reports its end late: the screen is not its own to give.
        fixture.playback.listener(0).onPlaybackStatus(PlaybackStatus.ENDED);
        assertFalse(fixture.log(), fixture.sink.saw("uncovered Phone"));
        assertStreamsFlow();

        video.stop();
        assertEquals(fixture.log(), List.of("playback stop", "uncovered Phone"), lastEvents(2));
        assertEquals(1, fixture.sink.events().stream()
                .filter(event -> event.equals("uncovered Phone")).count());
    }

    @Test public void aPhotoOfItsOwnSenderCoversTheScreenAndLeavesTheSound() throws Exception {
        mirror(PHONE);

        video.photo(new byte[] {(byte) 0xff, (byte) 0xd8, 1}, "one", null);

        assertEquals(fixture.log(), List.of("covered Phone", "playback photo one"),
                lastEvents(2));
        assertStreamsFlow();
        video.stop();
        assertEquals(fixture.log(), List.of("playback photoCleared", "uncovered Phone"),
                lastEvents(2));
        assertSessionOpen();
    }

    @Test public void theVideoPlaysOnWhenTheSessionUnderItCloses() throws Exception {
        mirror(PHONE);
        handOver();

        assertTrue(phone.teardownSession(5_000));

        assertTrue(fixture.log(), fixture.sink.saw("closed Phone"));
        assertFalse(fixture.log(), fixture.sink.saw("playback stop"));
        assertEquals(Boolean.TRUE, video.playbackInfo().get("readyToPlay"));
        // At its end the screen is nobody's: no session is told that it has it back.
        video.stop();
        assertEquals(fixture.log(), "playback stop", lastEvents(1).get(0));
        assertFalse(fixture.log(), fixture.sink.saw("uncovered Phone"));
    }

    @Test public void theVideoOfAnotherSenderClosesTheSession() throws Exception {
        mirror(PHONE);
        PlaybackSender other = fixture.sender(new FakeSender.Options().device(OTHER_PHONE))
                .playback();

        other.play(MOVIE, 0, -1);

        assertEquals(fixture.log(), List.of("closed Phone", "playback play " + MOVIE),
                lastEvents(2));
        assertTrue(phone.awaitClosedByReceiver(5_000));
        assertFalse(fixture.log(), fixture.sink.events().stream()
                .anyMatch(event -> event.startsWith("covered")));
    }

    @Test public void aVideoOfAnotherSenderOverTheVideoClosesTheSessionUnderIt()
            throws Exception {
        mirror(PHONE);
        handOver();
        PlaybackSender other = fixture.sender(new FakeSender.Options().device(OTHER_PHONE))
                .playback();

        other.play(MOVIE + "?theirs", 0, -1);

        assertEquals(fixture.log(), List.of("closed Phone", "playback play " + MOVIE
                + "?theirs"), lastEvents(2));
        assertTrue(phone.awaitClosedByReceiver(5_000));
        assertNotNull(fixture.log(), video.awaitEvent(PlaybackTest.state("stopped"), 5_000));
        other.stop();
        assertFalse(fixture.log(), fixture.sink.saw("uncovered Phone"));
    }

    @Test public void withoutADeviceNamedOnBothSidesTheSessionIsClosedAsBefore()
            throws Exception {
        // The session names no device: nothing says the video is its own sender's.
        mirror(null);
        PlaybackSender named = fixture.sender(new FakeSender.Options().device(PHONE)).playback();
        named.play(MOVIE, 0, -1);
        assertEquals(fixture.log(), List.of("closed Phone", "playback play " + MOVIE),
                lastEvents(2));
        fixture.close();

        // The session names one, the request that hands the video over none.
        mirror(PHONE);
        PlaybackSender unnamed = fixture.sender(new FakeSender.Options()).playback();
        unnamed.play(MOVIE, 0, -1);
        assertEquals(fixture.log(), List.of("closed Phone", "playback play " + MOVIE),
                lastEvents(2));
        assertTrue(phone.awaitClosedByReceiver(5_000));
    }

    @Test public void aHostThatKeepsNoSessionUnderHasItClosedAsBefore() throws Exception {
        mirror(PHONE);
        fixture.sink.keepSessionsUnder(false);

        video.play(MOVIE, 0, -1);

        assertEquals(fixture.log(), List.of("closed Phone", "playback play " + MOVIE),
                lastEvents(2));
        assertTrue(phone.awaitClosedByReceiver(5_000));
    }

    /** A phone that plays its sound here and shows no screen, and its side that hands over. */
    private void playSoundOnly() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        fixture.sink.keepSessionsUnder(true);
        phone = fixture.sender(new FakeSender.Options().name("Phone").device(PHONE));
        phone.connect();
        phone.info();
        phone.pair();
        phone.setupSession();
        phone.setupAudio();
        phone.record();
        phone.startAudio(100_000);
        assertTrue(fixture.sink.await(() -> fixture.sink.audioFrameCount() >= 10, 5_000));
        video = phone.playback();
        video.openEvents();
    }

    /** The sound of the session flows: so many more frames of it arrive. */
    private void assertSoundFlows() throws Exception {
        int sound = fixture.sink.audioFrameCount();
        assertTrue(fixture.log(), fixture.sink.await(
                () -> fixture.sink.audioFrameCount() >= sound + 20, 5_000));
    }

    @Test public void aSessionThatOnlyPlaysSoundStaysOpenUnderTheVideoOfItsOwnSender()
            throws Exception {
        // A music app on an iPhone that goes from the cover of its track to the video of
        // it hands the video over from the session that plays its sound, and ended
        // everything when the receiver closed that session.
        playSoundOnly();

        handOver();

        assertEquals(fixture.log(), List.of("covered Phone with its sound",
                "playback play " + MOVIE), lastEvents(2));
        assertFalse(fixture.log(), fixture.sink.saw("audioClosed"));
        int underBefore = fixture.sink.audioFramesUnder();
        assertSoundFlows();
        assertTrue("its sound arrives as the sound of a covered session",
                fixture.sink.audioFramesUnder() >= underBefore + 20);
        assertSessionOpen();

        video.stop();

        assertEquals(fixture.log(), List.of("playback stop", "uncovered Phone"), lastEvents(2));
        int under = fixture.sink.audioFramesUnder();
        assertSoundFlows();
        assertEquals("its sound is heard again", under, fixture.sink.audioFramesUnder());
        assertSessionOpen();
    }

    @Test public void aPhotoAfterTheVideoGivesTheSoundBackToASessionThatOnlyPlaysSound()
            throws Exception {
        playSoundOnly();
        handOver();

        // The photo takes the screen alone, which the session does not use.
        video.photo(new byte[] {(byte) 0xff, (byte) 0xd8, 1}, "one", null);

        List<String> events = fixture.sink.events();
        int photo = events.indexOf("playback photo one");
        assertTrue(fixture.log(), photo > 0);
        assertEquals(fixture.log(), "uncovered Phone", events.get(events.size() - 1));
        assertEquals(1, events.stream().filter(event -> event.equals("uncovered Phone")).count());
        int under = fixture.sink.audioFramesUnder();
        assertSoundFlows();
        assertEquals("its sound is heard beside the photo", under,
                fixture.sink.audioFramesUnder());
        assertSessionOpen();
    }

    @Test public void theVideoOfAnotherSenderClosesASessionThatOnlyPlaysSound()
            throws Exception {
        playSoundOnly();
        PlaybackSender other = fixture.sender(new FakeSender.Options().device(OTHER_PHONE))
                .playback();

        other.play(MOVIE, 0, -1);

        assertEquals(fixture.log(), List.of("closed Phone", "playback play " + MOVIE),
                lastEvents(2));
        assertTrue(phone.awaitClosedByReceiver(5_000));
        assertFalse(fixture.log(), fixture.sink.events().stream()
                .anyMatch(event -> event.startsWith("covered")));
    }

    @Test public void aPhotoOfItsOwnSenderLeavesASessionThatOnlyPlaysSoundAlone()
            throws Exception {
        playSoundOnly();

        video.photo(new byte[] {(byte) 0xff, (byte) 0xd8, 1}, "one", null);

        assertEquals(fixture.log(), "playback photo one", lastEvents(1).get(0));
        int sound = fixture.sink.audioFrameCount();
        assertTrue(fixture.sink.await(() -> fixture.sink.audioFrameCount() >= sound + 20,
                5_000));
        assertEquals("its sound is not taken by the photo", 0,
                fixture.sink.audioFramesUnder());
        assertSessionOpen();
        assertFalse(fixture.log(), fixture.sink.events().stream()
                .anyMatch(event -> event.startsWith("covered")));
    }

    @Test public void aSessionOpenedOverTheVideoOfItsSenderStopsItAndIsCoveredByTheNext()
            throws Exception {
        fixture = ReceiverFixture.withPlayback();
        fixture.sink.keepSessionsUnder(true);
        fixture.sink.discardVideoFrames();
        FakeSender.Options options = new FakeSender.Options().name("Phone").device(PHONE);
        phone = fixture.sender(options);
        video = phone.playback();
        video.openEvents();
        video.play(MOVIE, 0, -1);

        // The order an iPhone was seen to follow: it opens its mirroring over the video it
        // had handed over, is told that the video stopped, and hands it over again.
        phone.connect();
        phone.info();
        phone.pair();
        phone.setupSession();
        phone.setupScreen();
        phone.record();
        assertEquals(fixture.log(), List.of("playback play " + MOVIE, "playback stop",
                "opened Phone"), fixture.sink.events().subList(0, 3));
        assertNotNull(fixture.log(), video.awaitEvent(PlaybackTest.state("stopped"), 5_000));
        phone.startScreen(TestClip.load(), 60, 100_000);
        assertTrue(fixture.sink.await(() -> fixture.sink.videoFrameCount() >= 10, 5_000));

        video.play(MOVIE, 0, 40);

        assertEquals(fixture.log(), List.of("covered Phone with its sound",
                "playback play " + MOVIE), lastEvents(2));
        assertSessionOpen();
    }

    @Test public void aStreamTheSessionSetsUpUnderTheVideoTakesTheSoundBack() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        fixture.sink.keepSessionsUnder(true);
        fixture.sink.discardVideoFrames();
        phone = fixture.sender(new FakeSender.Options().name("Phone").device(PHONE));
        phone.connect();
        phone.info();
        phone.pair();
        phone.setupSession();
        phone.setupScreen();
        phone.record();
        phone.startScreen(TestClip.load(), 60, 100_000);
        assertTrue(fixture.sink.await(() -> fixture.sink.videoFrameCount() >= 10, 5_000));
        video = phone.playback();
        video.openEvents();
        handOver();

        // The rule of every session holds for the one under a video: whoever asked last
        // has the sound. An iPhone that takes its video back was seen to say so in no
        // other way than by setting up the stream of its sound.
        phone.setupAudio();

        List<String> events = fixture.sink.events();
        int stopped = events.indexOf("playback stop");
        assertTrue(fixture.log(), stopped > 0);
        assertEquals(fixture.log(), "uncovered Phone", events.get(stopped + 1));
        assertNotNull(fixture.log(), video.awaitEvent(PlaybackTest.state("stopped"), 5_000));
        assertSessionOpen();
    }
}
