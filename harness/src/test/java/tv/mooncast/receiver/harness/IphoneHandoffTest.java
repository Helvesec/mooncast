package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackState;
import tv.mooncast.receiver.airplay.PlaybackStatus;

/**
 * What an iPhone 18 on iOS 27.2 was seen to do when a video of a page of Safari is sent to
 * the receiver, replayed in its order: an event channel turned around, the play request,
 * then at once the properties and the speed. Whether it reads the state of the video the
 * log of that trial could not tell: no reading left a line in it.
 */
public final class IphoneHandoffTest {
    private static final String STREAM = "http://192.0.2.10:8642/hls/clip.m3u8";

    @Rule public final Timeout limit = Timeout.seconds(30);

    private ReceiverFixture fixture;

    @After public void stop() {
        if (fixture != null) fixture.close();
    }

    /**
     * A video the page played without sound is handed over as muted, and the silence is
     * taken off 15 ms later with a property. The receiver read the silence of the play
     * request only: the video played to its end without a sound.
     */
    @Test public void theSilenceOfThePlayRequestIsTakenOffByTheProperty() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender iphone = fixture.sender(new FakeSender.Options()).playback();
        iphone.openEvents();
        iphone.handOverAsIphone(STREAM, 0.2514970004558563, 11.317365709, "streaming", true);

        PlaybackRequest request = fixture.playback.requests().get(0);
        assertEquals(Boolean.TRUE, request.parameters.get("muted"));
        assertEquals(11.317365709, request.startSeconds, 0);
        assertEquals(fixture.log(), List.of("playback play " + STREAM, "playback muted false",
                "playback rate 1.0"), fixture.sink.events());
        assertEquals(Map.of("errorCode", 0L), iphone.setProperty("muted", Boolean.TRUE));
        assertEquals(fixture.log(), "playback muted true",
                fixture.sink.events().get(fixture.sink.events().size() - 1));
    }

    /**
     * The video ended and its sender plays it again, with a seek to the start and the speed
     * 1: it starts with the sound as the sender left it, not with the silence of the play
     * request of long ago.
     */
    @Test public void aVideoPlayedAgainKeepsTheSoundItsSenderGaveIt() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender iphone = fixture.sender(new FakeSender.Options()).playback();
        iphone.openEvents();
        iphone.handOverAsIphone(STREAM, 0.2514970004558563, 11.317365709, "streaming", true);
        fixture.playback.report(PlaybackStatus.PLAYING);
        fixture.playback.report(PlaybackStatus.ENDED);
        assertNotNull(fixture.log(), iphone.awaitEvent(PlaybackTest.state("stopped"), 5_000));

        iphone.scrub(0);
        iphone.rate(1);
        PlaybackRequest again = fixture.playback.requests().get(1);
        assertEquals(Boolean.FALSE, again.parameters.get("muted"));
        assertEquals(0.0, again.startSeconds, 0);

        // Silenced after its end, and played once more: silent.
        fixture.playback.report(PlaybackStatus.ENDED);
        iphone.setProperty("muted", Boolean.TRUE);
        iphone.scrub(0);
        iphone.rate(1);
        assertEquals(Boolean.TRUE, fixture.playback.requests().get(2).parameters.get("muted"));
        assertEquals(fixture.log(), List.of("playback play " + STREAM, "playback muted false",
                "playback rate 1.0", "playback play " + STREAM, "playback play " + STREAM),
                fixture.sink.events());
    }

    /**
     * The trial with the iPhone left no line of any reading of the state, so nobody could
     * tell whether it reads it; and the clock of its page stood still, which is what a
     * sender that knows no position shows. The readings that tell something new are in the
     * log: the one right after the hand-over, the first of a loaded video, the one right
     * after a move, the first after its end, with their number and the time since the one
     * before.
     */
    @Test public void whatTheSenderReadsOfTheStateIsInTheLog() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender iphone = fixture.sender(new FakeSender.Options()).playback();
        iphone.openEvents();
        fixture.playback.state(PlaybackState.builder().build());
        iphone.handOverAsIphone(STREAM, 0, 0, "file", false);
        iphone.playbackInfo();
        iphone.playbackInfo();
        fixture.playback.state(PlaybackState.builder().duration(45).position(0.9).rate(1)
                .readyToPlay(true).buffer(false, false, true).build());
        iphone.playbackInfo();
        iphone.playbackInfo();
        // What it reads right after a move it asked for is what it keeps.
        fixture.playback.report(PlaybackStatus.PLAYING);
        iphone.scrub(10);
        iphone.playbackInfo();
        fixture.playback.report(PlaybackStatus.ENDED);
        assertNotNull(fixture.log(), iphone.awaitEvent(PlaybackTest.state("stopped"), 5_000));
        iphone.playbackInfo();
        iphone.playbackInfo();

        List<String> read = new ArrayList<>();
        for (String line : fixture.log().split("\n")) {
            if (!line.startsWith("State read")) continue;
            // Without the time since the reading before, which no test can foretell.
            read.add(line.replaceAll(", \\d+ ms after the one before", ""));
        }
        String by = "State read by session (present) (GET /playback-info): ";
        assertEquals(fixture.log(), List.of(by + "loading, at 0.000 s (reading 1)",
                by + "ready, rate 1.0, at 0.900 s of 45.000, loaded to 0.000 s (reading 3)",
                by + "ready, rate 1.0, at 0.900 s of 45.000, loaded to 0.000 s (reading 5)",
                by + "no video (reading 6)"),
                read);
    }

    /**
     * A host that holds a video on "loading" counts the times its state is asked for
     * meanwhile, to say what its sender has seen of the loading. That count is the
     * sender's readings and nothing else: the hand-over itself asks for none, each
     * reading asks once, by either of the two requests that read, and a sender without a
     * video asks for none.
     */
    @Test public void theStateIsAskedOfTheHostOncePerReadingOfTheVideosSender()
            throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender iphone = fixture.sender(new FakeSender.Options()).playback();
        PlaybackSender other = fixture.sender(new FakeSender.Options()).playback();
        iphone.openEvents();
        // Before its video, a sender reads nothing of the host.
        iphone.playbackInfo();
        assertEquals(fixture.log(), 0, fixture.playback.reads());

        iphone.handOverAsIphone(STREAM, 0, 0, "file", false);
        assertEquals(fixture.log(), 0, fixture.playback.reads());
        iphone.playbackInfo();
        assertEquals(fixture.log(), 1, fixture.playback.reads());
        iphone.playbackInfo();
        assertEquals(fixture.log(), 2, fixture.playback.reads());
        // GET /scrub reads the position, from the same state.
        iphone.position();
        assertEquals(fixture.log(), 3, fixture.playback.reads());

        other.playbackInfo();
        other.position();
        iphone.scrub(10);
        iphone.rate(0);
        iphone.setProperty("muted", Boolean.TRUE);
        assertEquals(fixture.log(), 3, fixture.playback.reads());
    }

    @Test public void theSilenceOfAnotherSendersVideoIsLeftAlone() throws Exception {
        fixture = ReceiverFixture.withPlayback();
        PlaybackSender iphone = fixture.sender(new FakeSender.Options()).playback();
        PlaybackSender other = fixture.sender(new FakeSender.Options()).playback();
        iphone.handOverAsIphone(STREAM, 0, 0, "streaming", false);
        // A sender without a video, and a value that is not a yes or a no, change nothing.
        assertEquals(Map.of("errorCode", 0L), other.setProperty("muted", Boolean.TRUE));
        assertEquals(Map.of("errorCode", 0L), iphone.setProperty("muted", "no"));
        assertEquals(fixture.log(), List.of("playback play " + STREAM, "playback rate 1.0"),
                fixture.sink.events());
    }
}
