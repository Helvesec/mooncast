package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import tv.mooncast.receiver.airplay.AudioFormat;

/** A preview failure must preserve both original sides and retain its specific reason. */
public class MusicJoinPreparationFailuresTest {
    private static final int RATE = 44100, FRAME = 352;
    private static final AudioFormat FORMAT = new AudioFormat(AudioFormat.Codec.PCM, RATE, 2, FRAME);

    @Test public void aMissingQueuedPayloadRefusesTheCompletePair() throws Exception {
        Input input = new Input();
        input.queue.add(new AudioPlayer.Arrival(SentFrames.frame(null, RATE + FRAME, 0), 0));
        MusicJoinPreparation plan = input.start(false, true);
        input.prepare(plan);
        input.assertOriginal(plan, "new prefix packet missing");
    }

    @Test public void aGapInTheQueuedPrefixRefusesTheCompletePair() throws Exception {
        Input input = new Input();
        input.queue.add(new AudioPlayer.Arrival(SentFrames.frame(input.payload(), RATE + 2 * FRAME, 0), 0));
        MusicJoinPreparation plan = input.start(false, true);
        input.prepare(plan);
        input.assertOriginal(plan, "new prefix is discontinuous");
    }

    @Test public void missingHeldPcmInsideTheFitWindowRefusesTheCompletePair() throws Exception {
        Input input = new Input();
        input.pieces.remove(0);
        input.pieces.add(0, new SoundPiece(RATE - FRAME, FRAME, null, 0, 0).heldAt(RATE - FRAME, 0));
        input.pieces.add(0, new SoundPiece(0, RATE - FRAME,
                Arrays.copyOf(input.pcm, (RATE - FRAME) * 2), 0, 0).heldAt(0, 0));
        MusicJoinPreparation plan = input.start(false, true);
        plan.awaitForTest();
        input.assertOriginal(plan, "missing PCM around join");
    }

    @Test public void anExpiredPrefixDeadlineRefusesTheCompletePair() throws Exception {
        Input input = new Input();
        MusicJoinPreparation plan = input.start(false, true);
        Field timeout = MusicJoinPreparation.class.getDeclaredField("timeoutNs");
        timeout.setAccessible(true);
        timeout.setLong(plan, 0);
        input.prepare(plan);
        input.assertOriginal(plan, "new prefix unavailable");
    }

    @Test public void aDecoderExceptionRefusesTheCompletePairAndReleasesTheDecoder() throws Exception {
        Input input = new Input();
        input.queue.add(new AudioPlayer.Arrival(SentFrames.frame(input.payload(), RATE + FRAME, 0), 0));
        MusicJoinPreparation plan = input.start(true, true);
        input.prepare(plan);
        input.assertOriginal(plan, "preview decode or estimate failed");
        long until = System.nanoTime() + 1_000_000_000L;
        while (input.released.get() == 0 && System.nanoTime() < until) Thread.sleep(1);
        assertEquals(1, input.released.get());
    }

    @Test public void thePreparationItselfRequiresAnAcceptedTelevisionPause() throws Exception {
        Input input = new Input();
        input.pieces.set(1, new SoundPiece(RATE, input.pcm.length / 2 - RATE,
                Arrays.copyOfRange(input.pcm, RATE * 2, input.pcm.length), 0, 0).atResumeJoin());
        MusicJoinPreparation plan = input.start(false, false);
        plan.awaitForTest();
        input.assertOriginal(plan, "no accepted television PAUSE");
        assertEquals("a rejected order never opens a preview decoder", 0, input.opened.get());
    }

    @Test public void aCompletePrefixPublishedAfterTheFirstPassStillGetsPrepared() throws Exception {
        Input input = new Input();
        MusicJoinPreparation plan = input.start(false, true);
        Field passes = MusicJoinPreparation.class.getDeclaredField("completedPasses");
        passes.setAccessible(true);
        long until = System.nanoTime() + 1_000_000_000L;
        while (passes.getLong(plan) == 0 && System.nanoTime() < until) Thread.sleep(1);
        assertTrue("the first pass finished with an incomplete prefix", passes.getLong(plan) > 0);
        int end = RATE + RATE * 400 / 1000;
        for (int at = RATE + FRAME; at < end; at += FRAME) {
            int frames = Math.min(FRAME, end - at);
            byte[] bytes = new byte[frames * 4];
            for (int i = 0; i < frames; i++) SimulatedOutput.sample(bytes, i,
                    input.pcm[(at + i) * 2], input.pcm[(at + i) * 2 + 1]);
            input.queue.add(new AudioPlayer.Arrival(SentFrames.frame(bytes, at, 0), 0));
        }
        input.prepare(plan);
        short[] scratch = new short[FRAME * 2];
        assertNotNull(plan.summary(), plan.copy(input.pcm, (RATE - FRAME) * 2,
                scratch.length, RATE - FRAME, scratch));
        assertTrue(plan.summary(), plan.summary().contains("gain correction applied"));
        assertArrayEquals(input.original, input.pcm);
    }

    private static final class Input {
        final short[] pcm = MusicJoinGainFixtures.pcm(MusicJoinGainTest.analytical(180, 2), 1, false);
        final short[] original = pcm.clone();
        final List<SoundPiece> pieces = new ArrayList<>();
        final AudioQueue<AudioPlayer.Arrival> queue = new AudioQueue<>(FORMAT);
        final AtomicInteger opened = new AtomicInteger();
        final AtomicInteger released = new AtomicInteger();

        Input() {
            pieces.add(new SoundPiece(0, RATE, Arrays.copyOf(pcm, RATE * 2), 0, 0).heldAt(0, 0));
            pieces.add(new SoundPiece(RATE, FRAME,
                    Arrays.copyOfRange(pcm, RATE * 2, (RATE + FRAME) * 2), 0, 0).atResumeJoin());
        }

        MusicJoinPreparation start(boolean failDecode, boolean accepted) {
            AudioPlayer.Devices devices = new AudioPlayer.Devices() {
                @Override public AudioDecoder decoder(AudioFormat format) {
                    opened.incrementAndGet();
                    return new AudioDecoder() {
                        final PcmDecoder decoder = new PcmDecoder();
                        @Override public void decode(byte[] bytes, long tag, Output output) throws AudioDecoderException {
                            if (failDecode) throw new AudioDecoderException("synthetic preview failure", null);
                            decoder.decode(bytes, tag, output);
                        }
                        @Override public void reset() { decoder.reset(); }
                        @Override public void release() { released.incrementAndGet(); decoder.release(); }
                    };
                }
            };
            return new MusicJoinPreparation(FORMAT, devices, pieces, RATE * 280 / 1000, accepted);
        }

        byte[] payload() {
            byte[] bytes = new byte[FRAME * 4];
            for (int i = 0; i < FRAME; i++) SimulatedOutput.sample(bytes, i,
                    pcm[(RATE + FRAME + i) * 2], pcm[(RATE + FRAME + i) * 2 + 1]);
            return bytes;
        }

        void prepare(MusicJoinPreparation plan) throws Exception {
            Field finished = MusicJoinPreparation.class.getDeclaredField("finished");
            finished.setAccessible(true);
            long until = System.nanoTime() + 1_000_000_000L;
            while (!finished.getBoolean(plan) && System.nanoTime() < until) {
                // preview may skip a contended pass; the simulated producer keeps trying.
                plan.preview(queue);
                Thread.sleep(1);
            }
            plan.awaitForTest();
        }

        void assertOriginal(MusicJoinPreparation plan, String reason) {
            short[] scratch = new short[FRAME * 2];
            assertNull(plan.copy(pcm, (RATE - FRAME) * 2, scratch.length, RATE - FRAME, scratch));
            assertNull(plan.copy(pcm, RATE * 2, scratch.length, RATE, scratch));
            assertTrue(plan.summary(), plan.summary().contains(reason));
            assertArrayEquals(original, pcm);
        }
    }
}
