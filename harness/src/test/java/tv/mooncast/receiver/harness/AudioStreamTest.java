package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.media.AlacDecoder;

public final class AudioStreamTest {
    private static final int FRAMES = 100;

    @Rule public final Timeout limit = Timeout.seconds(20);

    private ReceiverFixture fixture;

    @Before public void start() throws Exception {
        fixture = new ReceiverFixture();
    }

    @After public void stop() {
        fixture.close();
    }

    @Test public void everyFrameArrivesInOrderWithItsDueTime() throws Exception {
        FakeSender sender = play(new FakeSender.Options());

        List<AudioFrame> frames = fixture.sink.audioFrames();
        for (int i = 0; i < FRAMES; i++) {
            AudioFrame frame = frames.get(i);
            assertEquals("position of frame " + i, sender.audio().positionOfFrame(i),
                    frame.samplePosition);
            assertArrayEquals("frame " + i, AudioTone.frame(frame.samplePosition), frame.payload);
        }
        // The first frames may precede the first synchronisation packet; the last ones cannot.
        AudioFrame last = frames.get(FRAMES - 1);
        long error = last.senderTimeNs - sender.audio().dueSenderNs(last.samplePosition);
        assertTrue("due time of the last frame off by " + error + " ns",
                Math.abs(error) < 2_000_000L);
        assertEquals(0, sender.audio().resendRequests());
    }

    @Test public void lostFramesAreRecoveredWhenTheSenderSendsThemAgain() throws Exception {
        FakeSender sender = play(new FakeSender.Options()
                .audioLoss(AudioLoss.ofFrames(true, 10, 11, 40)));

        List<AudioFrame> frames = fixture.sink.audioFrames();
        for (int i = 0; i < FRAMES; i++) {
            AudioFrame frame = frames.get(i);
            assertEquals("position of frame " + i, sender.audio().positionOfFrame(i),
                    frame.samplePosition);
            assertFalse("frame " + i + " recovered", frame.lost());
            assertArrayEquals("frame " + i, AudioTone.frame(frame.samplePosition), frame.payload);
        }
        assertEquals(3, sender.audio().framesLost());
        assertEquals(3, sender.audio().framesResent());
    }

    @Test public void frameThatWasOnlyLateIsNotHandedOverTwiceOnceItWasSentAgain()
            throws Exception {
        // Each of the three is missed, asked for and sent again, and four frames later
        // (32 ms) its original arrives as well.
        FakeSender sender = play(new FakeSender.Options().audioLoss(AudioLoss.late(4, 10, 11, 40)));
        assertEquals(3, sender.audio().framesResent());
        assertEquals(3, sender.audio().framesLate());

        List<AudioFrame> frames = fixture.sink.audioFrames();
        for (int i = 0; i < FRAMES; i++) {
            AudioFrame frame = frames.get(i);
            assertEquals("position of frame " + i, sender.audio().positionOfFrame(i),
                    frame.samplePosition);
            assertFalse("frame " + i + " present", frame.lost());
        }
        // Closing the stream ends the hand-over: what the sink has now is all it gets, and
        // the receiver's own count says the late originals were not taken in again.
        sender.teardownStreams();
        assertEquals(FRAMES, fixture.sink.audioFrameCount());
        assertTrue(fixture.log(), fixture.log().matches(
                "(?s).*Audio stream closed: " + FRAMES + " frames, [0-3] recovered, 0 lost.*"));
    }

    @Test public void framesWhoseFirstRequestBroughtNothingAreAskedForAgainAndNoneIsMissing()
            throws Exception {
        // A telephone that plays music, on a network that loses one frame in seven and,
        // with each, the first request the receiver makes for it.
        FakeSender sender = play(new FakeSender.Options().audioLatencyMs(1_740)
                .audioLoss(AudioLoss.everyNth(7, true).losingFirstRequests()));

        List<AudioFrame> frames = fixture.sink.audioFrames();
        for (int i = 0; i < FRAMES; i++) {
            AudioFrame frame = frames.get(i);
            assertEquals("position of frame " + i, sender.audio().positionOfFrame(i),
                    frame.samplePosition);
            assertFalse("frame " + i + " is missing", frame.lost());
            assertArrayEquals("frame " + i, AudioTone.frame(frame.samplePosition), frame.payload);
        }
        assertEquals(14, sender.audio().framesLost());
        assertEquals("the first request for each brought nothing", 14,
                sender.audio().requestsUnanswered());
        assertTrue(sender.audio().framesResent() >= 14);
        sender.teardownStreams();
        assertTrue(fixture.log(), fixture.log().matches("(?s).*Audio stream closed: " + FRAMES
                + " frames, 14 recovered, 0 lost; 14 recovered after more than one request, "
                + "\\d+ requests, \\d+ sent again to no use.*"));
    }

    @Test public void framesNeverSentAgainLeaveEmptyPlacesInOrder() throws Exception {
        FakeSender sender = play(new FakeSender.Options()
                .audioLoss(AudioLoss.ofFrames(false, 20, 21, 50)));

        List<AudioFrame> frames = fixture.sink.audioFrames();
        for (int i = 0; i < FRAMES; i++) {
            AudioFrame frame = frames.get(i);
            assertEquals("position of frame " + i, sender.audio().positionOfFrame(i),
                    frame.samplePosition);
            boolean withheld = i == 20 || i == 21 || i == 50;
            assertEquals("frame " + i + " lost", withheld, frame.lost());
            if (!withheld) {
                assertArrayEquals("frame " + i, AudioTone.frame(frame.samplePosition),
                        frame.payload);
            }
        }
        assertTrue("the receiver asked for the missing frames",
                sender.audio().resendRequests() >= 2);
        assertEquals(0, sender.audio().framesResent());
    }

    @Test public void orderHoldsAcrossTheWrapOfSequenceNumbersAndTimestamps() throws Exception {
        long firstTimestamp = 0xffffffffL - 10 * AudioTone.SAMPLES_PER_FRAME;
        FakeSender sender = play(new FakeSender.Options()
                .audioStart(65_530, firstTimestamp)
                .audioLoss(AudioLoss.ofFrames(true, 5, 6)));

        List<AudioFrame> frames = fixture.sink.audioFrames();
        for (int i = 0; i < FRAMES; i++) {
            AudioFrame frame = frames.get(i);
            assertEquals("position of frame " + i,
                    firstTimestamp + (long) i * AudioTone.SAMPLES_PER_FRAME, frame.samplePosition);
            assertFalse("frame " + i + " present", frame.lost());
        }
        assertTrue("positions went past 32 bits",
                frames.get(FRAMES - 1).samplePosition > 0xffffffffL);
        assertEquals(2, sender.audio().framesResent());
    }

    @Test public void appleLosslessFramesDecodeToTheTone() throws Exception {
        play(new FakeSender.Options().audioAlac(true));

        assertTrue(fixture.sink.saw("audioFormat ALAC 44100 352"));
        AlacDecoder decoder = new AlacDecoder(AlacDecoder.standard(
                AudioTone.SAMPLES_PER_FRAME, AudioTone.CHANNELS, AudioTone.SAMPLE_RATE));
        short[] pcm = new short[AudioTone.SAMPLES_PER_FRAME * AudioTone.CHANNELS];
        List<AudioFrame> frames = fixture.sink.audioFrames();
        for (int i = 0; i < FRAMES; i++) {
            AudioFrame frame = frames.get(i);
            assertEquals(AudioTone.SAMPLES_PER_FRAME,
                    decoder.decode(frame.payload, 0, frame.payload.length, pcm));
            byte[] tone = AudioTone.frame(frame.samplePosition);
            for (int sample = 0; sample < pcm.length; sample++) {
                short expected = (short) ((tone[2 * sample] & 0xff) << 8
                        | (tone[2 * sample + 1] & 0xff));
                assertEquals("frame " + i + ", sample " + sample, expected, pcm[sample]);
            }
        }
    }

    @Test public void burstsBehindALateFirstSyncArriveInOrderEachWithItsDueTime()
            throws Exception {
        // Sixteen frames at a time, and nothing says when they are due before the fortieth:
        // the receiver keeps the first ones and hands them over timed like the others.
        FakeSender sender = play(new FakeSender.Options().audioBursts(16, 40)
                .audioLatencyMs(1_740));

        List<AudioFrame> frames = fixture.sink.audioFrames();
        for (int i = 0; i < FRAMES; i++) {
            AudioFrame frame = frames.get(i);
            assertEquals("position of frame " + i, sender.audio().positionOfFrame(i),
                    frame.samplePosition);
            long error = frame.senderTimeNs - sender.audio().dueSenderNs(frame.samplePosition);
            assertTrue("due time of frame " + i + " off by " + error + " ns",
                    Math.abs(error) < 2_000_000L);
        }
        // A frame of a burst arrives ahead of its pace, never behind: the first forty came
        // with the fortieth, and each was due 1.74 s after its turn to be sent.
        AudioFrame first = frames.get(0);
        long aheadNs = fixture.sink.sessions().get(0).clock.toLocalNanoTime(first.senderTimeNs)
                - System.nanoTime();
        assertTrue("first frame due " + aheadNs + " ns from now", aheadNs < 1_740_000_000L);
    }

    @Test public void volumeAndFlushReachTheSink() throws Exception {
        FakeSender sender = fixture.streamingSender(new FakeSender.Options());
        sender.setVolume(-12.5);
        sender.flush();

        assertEquals(List.of(-12.5), fixture.sink.volumes());
        assertEquals(List.of("opened Fake Sender", "audioFormat PCM 44100 352", "volume",
                "audioFlush"), fixture.sink.events());
    }

    @Test public void volumeSetBeforeTheSessionOpensReachesTheSinkWhenItDoes() throws Exception {
        FakeSender sender = fixture.sender(new FakeSender.Options());
        sender.connect();
        sender.pair();
        // A Mac sets the volume of its sound output before it opens the session.
        sender.setVolume(-17.25);
        assertEquals(List.of(), fixture.sink.events());
        sender.setupSession();

        // Told right after the opening: a sink sets its own volume when a session opens.
        assertEquals(List.of("opened Fake Sender", "volume"), fixture.sink.events());
        assertEquals(List.of(-17.25), fixture.sink.volumes());
    }

    @Test public void sessionWithoutAVolumeSetBeforeItTellsTheSinkNone() throws Exception {
        FakeSender sender = fixture.sender(new FakeSender.Options());
        sender.connect();
        sender.pair();
        sender.setupSession();
        assertEquals(List.of("opened Fake Sender"), fixture.sink.events());
    }

    /**
     * A FLUSH in the middle of the sound names where the sound goes on, as an iPhone's does: the
     * receiver reads that point from its request, and the packet before the FLUSH times the
     * frames after it instead of leaving them to wait for the next packet.
     */
    @Test public void theFlushPointTheSenderNamesLetsThePacketBeforeItTimeWhatFollows()
            throws Exception {
        FakeSender sender = fixture.streamingSender(new FakeSender.Options());
        sender.startAudio(200);
        // Past the first packet, well before the second, which comes with frame 125.
        assertTrue(fixture.sink.await(() -> fixture.sink.audioFrameCount() >= 40, 5_000));
        sender.flush();
        assertTrue("sender finished", sender.audio().awaitFinished(10_000));
        assertTrue(fixture.sink.await(() -> fixture.log().contains("Audio after a flush"), 5_000));
        assertTrue(fixture.log(), fixture.log().contains(
                "Audio after a flush: the first frame is"));
        assertTrue(fixture.log(), fixture.log().contains("that sync still holds"));
    }

    /** Streams {@link #FRAMES} audio frames and waits until the sink has as many. */
    private FakeSender play(FakeSender.Options options) throws Exception {
        FakeSender sender = fixture.streamingSender(options);
        sender.startAudio(FRAMES);
        assertTrue("sender finished", sender.audio().awaitFinished(10_000));
        assertTrue("all frames delivered, got " + fixture.sink.audioFrameCount() + "\n"
                + fixture.log(),
                fixture.sink.await(() -> fixture.sink.audioFrameCount() >= FRAMES, 5_000));
        assertEquals(FRAMES, fixture.sink.audioFrameCount());
        return sender;
    }
}
