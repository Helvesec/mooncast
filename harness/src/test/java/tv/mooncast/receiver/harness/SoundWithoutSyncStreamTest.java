package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.airplay.SenderClock;

/** A sender of music that sends no synchronisation packet, from its SETUP to the sink. */
public final class SoundWithoutSyncStreamTest {
    private static final long MS = 1_000_000L;
    private static final long FRAME_NS = AudioTone.SAMPLES_PER_FRAME * 1_000_000_000L
            / AudioTone.SAMPLE_RATE;
    private static final Pattern TOLD = Pattern.compile("Audio stream: no synchronisation came"
            + " in (\\d+) ms; the sound is timed by its arrival, (\\d+) ms after it");

    @Rule public final Timeout limit = Timeout.seconds(60);

    private ReceiverFixture fixture;

    @Before public void start() throws Exception { fixture = new ReceiverFixture(); }

    @After public void stop() { fixture.close(); }

    /**
     * As an iPhone did after a video played in the middle of its music: the sound of the same
     * session opens again, with a FLUSH and another audio mode, and no packet comes any more.
     */
    @Test public void theSecondStreamOfASessionIsTimedWithTheLeadOfTheFirst() throws Exception {
        FakeSender.Options options = new FakeSender.Options().audioAlac(true)
                .audioLatencyMs(1_600);
        FakeSender sender = soundSender(options);
        sender.audioMode("default");
        play(sender, 250, 250);
        assertFalse(fixture.log(), TOLD.matcher(fixture.log()).find());
        sender.teardownStreams();

        options.audioWithoutSync().audioLatencyMs(1_000);
        sender.setupAudio();
        sender.flush();
        sender.audioMode("moviePlayback");
        play(sender, 250, 500);

        Matcher told = TOLD.matcher(fixture.log());
        assertTrue(fixture.log(), told.find());
        assertEquals(fixture.log(), 1_600, Integer.parseInt(told.group(2)), 100);
        assertEquals("half a second before its first frame is due", told.group(2),
                String.valueOf(Integer.parseInt(told.group(1)) + 500));
        assertFalse("said once", told.find());
        assertTimed(sender, 250, 500);
    }

    @Test public void theFirstStreamOfASessionIsTimedWithTheLeadOfItsOffer() throws Exception {
        FakeSender sender = soundSender(new FakeSender.Options().audioAlac(true)
                .audioLatencyMs(1_000).audioWithoutSync());
        play(sender, 250, 250);
        Matcher told = TOLD.matcher(fixture.log());
        assertTrue(fixture.log(), told.find());
        assertEquals("500", told.group(1));
        assertEquals("1000", told.group(2));
        assertTimed(sender, 0, 250);
    }

    /** Asked for where the SETUP said, the frames that were lost come again. */
    @Test public void oneFrameLostInAHundredIsSentAgain() throws Exception {
        FakeSender sender = soundSender(new FakeSender.Options().audioAlac(true)
                .audioLatencyMs(1_750).audioWithoutSync()
                .audioLoss(AudioLoss.everyNth(100, true)));
        play(sender, 450, 450);
        assertEquals(4, sender.audio().framesLost());
        for (AudioFrame frame : fixture.sink.audioFrames()) assertFalse(frame.lost());
        assertTimed(sender, 0, 450);
    }

    /** With the pictures of a screen, only the sender says when its sound is due. */
    @Test public void withAScreenNoSoundIsTimedByItsArrival() throws Exception {
        FakeSender sender = fixture.streamingSender(new FakeSender.Options().audioAlac(true)
                .audioLatencyMs(1_750).audioWithoutSync());
        sender.startAudio(300);
        assertTrue(sender.audio().awaitFinished(20_000));
        // Past the frames kept for a packet, the oldest go out without a time, as ever.
        assertTrue(fixture.sink.await(() -> fixture.sink.audioFrameCount() >= 44, 5_000));
        for (AudioFrame frame : fixture.sink.audioFrames()) {
            assertEquals(Long.MIN_VALUE, frame.senderTimeNs);
        }
        assertFalse(fixture.log(), TOLD.matcher(fixture.log()).find());
    }

    private FakeSender soundSender(FakeSender.Options options) throws Exception {
        FakeSender sender = fixture.sender(options);
        sender.connect();
        sender.info();
        sender.pair();
        sender.setupSession();
        sender.setupAudio();
        sender.record();
        return sender;
    }

    /** Sends {@code count} frames and waits until the sink has {@code total}. */
    private void play(FakeSender sender, int count, int total) throws Exception {
        sender.startAudio(count);
        assertTrue("sender finished", sender.audio().awaitFinished(20_000));
        assertTrue("got " + fixture.sink.audioFrameCount() + "\n" + fixture.log(),
                fixture.sink.await(() -> fixture.sink.audioFrameCount() >= total, 10_000));
    }

    /**
     * The frames are whole, each due one frame after the one before: within what a busy host
     * does to the measure of the sender's clock meanwhile. The tests of the core are closer.
     */
    private void assertTimed(FakeSender sender, int from, int to) {
        SenderClock clock = fixture.sink.sessions().get(0).clock;
        List<AudioFrame> frames = fixture.sink.audioFrames();
        long firstDue = clock.toLocalNanoTime(frames.get(from).senderTimeNs);
        for (int i = from; i < to; i++) {
            AudioFrame frame = frames.get(i);
            assertEquals("frame " + i, sender.audio().positionOfFrame(i - from),
                    frame.samplePosition);
            assertTrue("frame " + i + " has a time", frame.senderTimeNs != Long.MIN_VALUE);
            assertEquals("frame " + i, firstDue + (i - from) * FRAME_NS,
                    clock.toLocalNanoTime(frame.senderTimeNs), 150 * MS);
        }
    }
}
