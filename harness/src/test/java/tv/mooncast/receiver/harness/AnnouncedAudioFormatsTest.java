package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.media.AlacDecoder;

/**
 * The audio formats the receiver names in {@code /info} are formats it takes: a sender that
 * chooses any one of them has its stream opened in that encoding and at that rate, and its
 * frames passed on with their due times counted at that rate.
 */
public final class AnnouncedAudioFormatsTest {
    @Rule public final Timeout limit = Timeout.seconds(60);

    private ReceiverFixture fixture;

    @After public void stop() {
        if (fixture != null) fixture.close();
    }

    @Test public void everyFormatNamedInInfoIsTakenWhenASenderChoosesIt() throws Exception {
        fixture = new ReceiverFixture();
        FakeSender asker = fixture.sender(new FakeSender.Options());
        asker.connect();
        Map<String, Object> info = asker.info();
        asker.close();

        long streamed = 0;
        Map<?, ?> supported = (Map<?, ?>) info.get("supportedFormats");
        for (Object formats : supported.values()) streamed |= (Long) formats;
        long decoded = 0;
        for (Object entry : (List<?>) info.get("audioFormats")) {
            decoded |= (Long) ((Map<?, ?>) entry).get("audioInputFormats");
            decoded |= (Long) ((Map<?, ?>) entry).get("audioOutputFormats");
        }
        assertTrue("some format is named", streamed != 0);
        assertEquals("a format a session may use is one the receiver says it decodes",
                0, streamed & ~decoded);

        int tried = 0;
        for (int bit = 0; bit < 63; bit++) {
            if ((decoded >>> bit & 1) == 0) continue;
            Choice choice = choiceFor(1L << bit);
            assertNotNull("/info names the audio format bit " + bit
                    + ", which the test sender cannot choose", choice);
            fixture.close();
            fixture = new ReceiverFixture();
            passesOn(choice);
            tried++;
        }
        // Four encodings at two rates.
        assertEquals(8, tried);
    }

    @Test public void toneAt48000HzIsPacedAndDueAtThatRate() throws Exception {
        for (boolean lossless : new boolean[] {false, true}) {
            fixture = new ReceiverFixture();
            int frames = 300;
            FakeSender sender = fixture.streamingSender(new FakeSender.Options()
                    .audioAlac(lossless).audioSampleRate(48_000));
            assertTrue(fixture.sink.saw("audioFormat " + (lossless ? "ALAC" : "PCM")
                    + " 48000 352"));
            sender.startAudio(frames);
            assertTrue(sender.audio().awaitFinished(10_000));
            assertTrue("all frames received\n" + fixture.log(),
                    fixture.sink.await(() -> fixture.sink.audioFrameCount() == frames, 10_000));

            List<AudioFrame> heard = fixture.sink.audioFrames();
            AlacDecoder decoder = new AlacDecoder(AlacDecoder.standard(
                    AudioTone.SAMPLES_PER_FRAME, AudioTone.CHANNELS, 48_000));
            short[] pcm = new short[AudioTone.SAMPLES_PER_FRAME * AudioTone.CHANNELS];
            for (int i = 0; i < frames; i++) {
                AudioFrame frame = heard.get(i);
                assertEquals("position of frame " + i, sender.audio().positionOfFrame(i),
                        frame.samplePosition);
                byte[] tone = AudioTone.frame(frame.samplePosition, 48_000);
                if (lossless) {
                    assertEquals(AudioTone.SAMPLES_PER_FRAME,
                            decoder.decode(frame.payload, 0, frame.payload.length, pcm));
                    for (int s = 0; s < pcm.length; s++) {
                        assertEquals("sample " + s + " of frame " + i,
                                (short) (tone[2 * s] << 8 | tone[2 * s + 1] & 0xff), pcm[s]);
                    }
                } else {
                    assertArrayEquals("frame " + i, tone, frame.payload);
                }
            }
            // The tone of 44100 Hz is another sound: 48000 samples of this one hold 440
            // periods, as a second of it does.
            assertFalse(java.util.Arrays.equals(AudioTone.frame(4_800, 48_000),
                    AudioTone.frame(4_800)));
            assertArrayEquals(AudioTone.frame(0, 48_000), AudioTone.frame(48_000, 48_000));
            // The frames behind the second synchronisation packet are due a 48000th of a
            // second apart for each sample: 200 frames of 352 samples take 1466.667 ms.
            long apartNs = heard.get(frames - 1).senderTimeNs
                    - heard.get(frames - 201).senderTimeNs;
            assertEquals("200 frames due " + apartNs + " ns apart", 200 * 352 * 1e9 / 48_000,
                    apartNs, 2_000_000);
            long error = heard.get(frames - 1).senderTimeNs
                    - sender.audio().dueSenderNs(heard.get(frames - 1).samplePosition);
            assertTrue("due time of the last frame off by " + error + " ns",
                    Math.abs(error) < 2_000_000L);
            fixture.close();
        }
    }

    /** An encoding and a rate the test sender announces. */
    private static final class Choice {
        final SenderAudioFormat format;
        final int sampleRate;

        Choice(SenderAudioFormat format, int sampleRate) {
            this.format = format;
            this.sampleRate = sampleRate;
        }

        @Override public String toString() { return format + " at " + sampleRate + " Hz"; }
    }

    /** What a sender announces to choose the format of {@code bit}, or null. */
    private static Choice choiceFor(long bit) {
        List<Choice> found = new ArrayList<>();
        for (SenderAudioFormat format : SenderAudioFormat.values()) {
            for (int rate : new int[] {SenderAudioFormat.RATE_44100,
                    SenderAudioFormat.RATE_48000}) {
                if (format.formatBit(rate) == bit) found.add(new Choice(format, rate));
            }
        }
        assertTrue("one bit, one format: " + found, found.size() <= 1);
        return found.isEmpty() ? null : found.get(0);
    }

    /**
     * Opens a session with the sound announced as {@code choice} and hands over four frames
     * behind one synchronisation packet: the stream opens in that format, the frames come
     * out as they went in, and each is due one frame length, at that rate, after the one
     * before.
     */
    private void passesOn(Choice choice) throws Exception {
        FakeSender sender = fixture.sender(new FakeSender.Options()
                .audioFormat(choice.format).audioSampleRate(choice.sampleRate));
        sender.connect();
        sender.info();
        sender.pair();
        sender.setupSession();
        sender.setupAudio();
        sender.record();
        int samples = choice.format.samplesPerFrame;
        assertTrue(choice + ": " + fixture.sink.events() + "\n" + fixture.log(),
                fixture.sink.saw("audioFormat " + choice.format + " " + choice.sampleRate + " "
                        + samples));

        long first = 123_456;
        long dueNs = sender.clock().nowNs() + 200_000_000L;
        sender.audio().sendSync(first, dueNs, true);
        for (int i = 0; i < 4; i++) {
            sender.audio().sendFrame(700 + i, first + (long) i * samples, payload(i), i == 0);
        }
        assertTrue(choice + ": all frames received\n" + fixture.log(),
                fixture.sink.await(() -> fixture.sink.audioFrameCount() == 4, 10_000));
        List<AudioFrame> heard = fixture.sink.audioFrames();
        for (int i = 0; i < 4; i++) {
            assertEquals(choice + ": position of frame " + i, first + (long) i * samples,
                    heard.get(i).samplePosition);
            assertArrayEquals(choice + ": frame " + i, payload(i), heard.get(i).payload);
            long expected = dueNs + (long) i * samples * 1_000_000_000L / choice.sampleRate;
            assertTrue(choice + ": frame " + i + " due " + heard.get(i).senderTimeNs
                    + ", not " + expected, Math.abs(heard.get(i).senderTimeNs - expected) <= 2);
        }
        assertTrue(sender.teardownSession(5_000));
    }

    /** Bytes that are no sound at all: the receiver passes a frame on without reading it. */
    private static byte[] payload(int index) {
        byte[] frame = new byte[48 + index];
        for (int i = 0; i < frame.length; i++) frame[i] = (byte) (index * 29 + i);
        return frame;
    }
}
