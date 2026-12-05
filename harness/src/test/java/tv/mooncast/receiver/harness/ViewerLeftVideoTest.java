package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.PlaybackStatus;

/**
 * A video its viewer left ({@link tv.mooncast.receiver.airplay.AirPlayReceiver#stopPlayback})
 * ends, and so does the session its sender opened for it alone: a session that carries
 * nothing keeps the phone on a screen that shows nothing, and the phone sends there what it
 * plays next (the sound of a video of its gallery, 18 November 2026). The session of another
 * device, one that names none, one that carried sound, and the end of a video by its sender
 * or by itself end no session.
 */
public class ViewerLeftVideoTest {
    private static final String CLIP = "http://media.example/clip/master.m3u8";
    private static final String PHONE = "02:00:00:00:0A:01";
    private static final String OTHER = "02:00:00:00:0A:02";

    @Rule public final Timeout limit = Timeout.seconds(40);
    private ReceiverFixture fixture;

    @After public void stop() {
        if (fixture != null) fixture.close();
    }

    /** A session that sets up no stream, as a phone opens to hand over a video. */
    private FakeSender session(String device) throws Exception {
        FakeSender.Options options = new FakeSender.Options().name("Phone");
        if (device != null) options.device(device);
        FakeSender phone = fixture.sender(options);
        phone.connect();
        phone.info();
        phone.pair();
        phone.setupSession();
        phone.record();
        return phone;
    }

    private PlaybackSender handOver(FakeSender sender) throws Exception {
        PlaybackSender video = sender.playback();
        video.openEvents();
        video.handOverAsIphone(CLIP, 0, 55.0, "streaming", false);
        fixture.playback.report(PlaybackStatus.PLAYING);
        assertNotNull(fixture.log(), video.awaitEvent(PlaybackTest.state("playing"), 5_000));
        return video;
    }

    private boolean closed() {
        return fixture.sink.events().stream().anyMatch(event -> event.startsWith("closed"));
    }

    /** Lets a close that would come arrive, then asks the session to answer. */
    private void stillOpen(FakeSender phone) throws Exception {
        Thread.sleep(400);
        phone.feedback();
        assertFalse(fixture.log(), closed());
        assertFalse(fixture.log(), phone.sessionLost());
    }

    @Test public void aVideoAloneLeftByItsViewerEndsTheSessionOpenedForIt() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        fixture.sink.keepSessionsUnder(true);
        FakeSender phone = session(PHONE);
        PlaybackSender video = handOver(phone);
        assertFalse(fixture.log(), fixture.sink.events().stream()
                .anyMatch(event -> event.startsWith("covered")));

        fixture.receiver.stopPlayback();

        assertNotNull(fixture.log(), video.awaitEvent(PlaybackTest.state("stopped"), 5_000));
        assertTrue(fixture.log(), fixture.sink.awaitEvent("closed Phone", 5_000));
        assertTrue(fixture.log(), phone.awaitClosedByReceiver(5_000));
        List<String> events = fixture.sink.events();
        assertTrue(fixture.log(), events.indexOf("playback stop") < events.indexOf("closed Phone"));
        String journal = fixture.log();
        assertTrue("the journal records why the idle session ended", journal.contains(
                "The session carried nothing but the video its viewer left: it ends as well"));
        assertFalse("the idle session message omits the sender name",
                journal.contains("The session of Phone carried nothing"));
    }

    @Test public void aSessionThatNamesNoDeviceStays() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        FakeSender phone = session(null);
        PlaybackSender video = handOver(phone);

        fixture.receiver.stopPlayback();

        assertNotNull(fixture.log(), video.awaitEvent(PlaybackTest.state("stopped"), 5_000));
        stillOpen(phone);
    }

    @Test public void theSessionOfAnotherDeviceStays() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        FakeSender phone = session(PHONE);
        FakeSender other = fixture.sender(new FakeSender.Options().name("Other").device(OTHER));
        PlaybackSender video = handOver(other);

        fixture.receiver.stopPlayback();

        assertNotNull(fixture.log(), video.awaitEvent(PlaybackTest.state("stopped"), 5_000));
        stillOpen(phone);
    }

    /** A clip over the music of its phone, stopped by its viewer: the session has the screen back. */
    @Test public void aSessionThatPlayedSoundStaysAndHasTheScreenBack() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        fixture.sink.keepSessionsUnder(true);
        FakeSender phone = session(PHONE);
        phone.setupAudio();
        phone.startAudio(50);
        assertTrue(fixture.sink.await(() -> fixture.sink.audioFrameCount() >= 10, 5_000));
        PlaybackSender video = handOver(phone);
        assertTrue(fixture.log(), fixture.sink.saw("covered Phone with its sound"));
        // As the phone does: its sound closed under the video.
        phone.teardownStreams();

        fixture.receiver.stopPlayback();

        assertNotNull(fixture.log(), video.awaitEvent(PlaybackTest.state("stopped"), 5_000));
        assertTrue(fixture.log(), fixture.sink.awaitEvent("uncovered Phone", 5_000));
        stillOpen(phone);
    }

    @Test public void theStopOfTheSenderAndTheEndByItselfEndNoSession() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        FakeSender phone = session(PHONE);
        PlaybackSender video = handOver(phone);
        video.stop();
        stillOpen(phone);

        video.handOverAsIphone(CLIP, 0, 5.0, "streaming", false);
        fixture.playback.report(PlaybackStatus.PLAYING);
        fixture.playback.report(PlaybackStatus.ENDED);
        assertNotNull(fixture.log(), video.awaitEvent(PlaybackTest.state("stopped"), 5_000));
        // Nothing is on screen any more: the host has nothing to stop, and nothing closes.
        fixture.receiver.stopPlayback();
        stillOpen(phone);
    }

    @Test public void stoppingTheRetainedBubbleDisconnectsItsSenderBetweenTracks() throws Exception {
        for (boolean music : new boolean[] {false, true}) {
            for (boolean natural : new boolean[] {false, true}) {
                fixture = ReceiverFixture.withPlayback();
                fixture.sink.keepSessionsUnder(true);
                FakeSender phone = session(PHONE);
                if (music) {
                    phone.setupAudio();
                    phone.startAudio(50);
                    assertTrue(fixture.sink.await(() -> fixture.sink.audioFrameCount() >= 10, 5_000));
                }
                PlaybackSender video = handOver(phone);
                if (music) phone.teardownStreams();
                var captured = fixture.sink.sessions().get(0);
                String device = fixture.playback.requests().get(0).senderDevice;
                if (natural) {
                    fixture.playback.report(PlaybackStatus.ENDED);
                    assertNotNull(video.awaitEvent(PlaybackTest.state("stopped"), 5_000));
                } else video.stop();
                fixture.receiver.stopPlayback(captured, device);
                assertTrue(fixture.log(), fixture.sink.awaitEvent("closed Phone", 5_000));
                assertTrue(fixture.log(), phone.awaitClosedByReceiver(5_000));
                assertTrue(captured.over());
                assertTrue(fixture.log(), fixture.log().contains("The viewer ended the retained clip:"
                        + " its sender session ends as well"));
                assertFalse("the retained-clip line names no sender", fixture.log()
                        .contains("carried nothing but the video its viewer left"));
                fixture.close();
                fixture = null;
            }
        }
    }

    @Test public void aPhotoLeftEndsNoSession() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        FakeSender phone = session(PHONE);
        PlaybackSender photos = phone.playback();
        photos.openEvents();
        photos.photo(new byte[] {(byte) 0xff, (byte) 0xd8, 1}, "shown", null);

        fixture.receiver.stopPlayback();

        assertNotNull(fixture.log(), photos.awaitEvent(PlaybackTest.state("stopped"), 5_000));
        stillOpen(phone);
    }
}
