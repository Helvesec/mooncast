package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.SenderClock;

public class MusicJoinCarryTest {
    private static final int RATE = 44100, FRAME = 352;
    private static final AudioFormat FORMAT = new AudioFormat(AudioFormat.Codec.PCM, RATE, 2, FRAME);
    private final AudioPlayer.Devices devices = new AudioPlayer.Devices() {
        @Override public AudioDecoder decoder(AudioFormat format) { return new PcmDecoder(); }
    };

    @Test public void partialUnheardCorrectionRetainsItsOriginalCoordinatesAfterRetiming() throws Exception {
        short[] pcm = MusicJoinGainFixtures.pcm(MusicJoinGainTest.analytical(180, 2), 1, false);
        List<SoundPiece> pieces = List.of(
                new SoundPiece(0, RATE, Arrays.copyOf(pcm, RATE * 2), 0, 0).heldAt(0, 0),
                new SoundPiece(RATE, pcm.length / 2 - RATE,
                        Arrays.copyOfRange(pcm, RATE * 2, pcm.length), 0, 0));
        MusicJoinPreparation plan = new MusicJoinPreparation(FORMAT, devices, pieces, RATE * 280 / 1000, true);
        plan.awaitForTest();
        int position = RATE - RATE / 10;
        short[] block = Arrays.copyOfRange(pcm, position * 2, position * 2 + FRAME * 2);
        short[] expected = new short[FRAME * 2];
        assertNotNull(plan.copy(block, 0, block.length, position, expected));
        SoundPiece part = new SoundPiece(position, FRAME, block, 100, 50)
                .prepared(plan, position).part(10, FRAME, RATE).heldAt(900_000, 1234).setApart().atResumeJoin();
        assertSame(plan, part.preparation);
        assertEquals(position + 10, part.preparationPosition);
        SoundTrail trail = new SoundTrail(2, RATE);
        trail.add(part.samples, 0, part.samples.length, part.position, 0, true,
                part.preparation, part.preparationPosition);
        SoundPiece left = trail.beyond(20).get(0).heldAt(2_000_000, 5678);
        assertSame(plan, left.preparation);
        assertEquals(position + 30, left.preparationPosition);
        short[] actual = new short[left.samples.length];
        assertNotNull(left.preparation.copy(left.samples, 0, actual.length,
                left.preparationPosition, actual));
        assertArrayEquals(Arrays.copyOfRange(expected, 60, expected.length), actual);
        assertFalse(left.resumeJoin);
    }

    @Test public void pausedAgainUsesTheSamePreparedReleaseAndRetainsTheInnerJoin() throws Exception {
        short[] pcm = MusicJoinGainFixtures.pcm(MusicJoinGainTest.analytical(180, 2), 1, false);
        HeldSound direct = held(pcm);
        List<SoundPiece> released = direct.release();
        MusicJoinPreparation directPlan = direct.preparation();
        directPlan.awaitForTest();
        HeldSound twice = held(pcm);
        MusicJoinPreparation innerPlan = twice.preparation();
        twice.pausedAgain(true);
        innerPlan.awaitForTest();
        // No new accepted order: this outer boundary must not alter the inner correction.
        SenderClock clock = new SenderClock();
        clock.onExchange(0, 0, 0, 0);
        twice.nextOrderedPause(Long.MIN_VALUE, clock, devices);
        int firstNew = RATE * 3 / 2;
        int next = firstNew + pcm.length / 2 - RATE;
        for (int f = 0; f < RATE / 2; f += FRAME) {
            int n = Math.min(FRAME, RATE / 2 - f);
            twice.take(SentFrames.frame(new byte[n * 4], next + f,
                    nanos(next + f)), nanos(next + f) - 1_750_000_000L, true, false);
        }
        int again = next + RATE / 2;
        short[] steady = Arrays.copyOfRange(pcm, RATE * 3, pcm.length);
        twice.take(SentFrames.frame(bytes(steady), again, nanos(again)),
                nanos(again) - 1_750_000_000L, true, true);
        List<SoundPiece> nested = twice.release();
        short[] wanted = render(released, pcm.length / 2);
        short[] actual = render(nested, pcm.length / 2);
        assertArrayEquals(wanted, actual);
        assertTrue(nested.stream().anyMatch(p -> p.held && p.resumeJoin));
        assertTrue(innerPlan.summary(), innerPlan.summary().contains("gain correction applied"));
    }

    @Test public void unmarkedRtpJumpsCannotReplayOldCorrectedSamples() throws Exception {
        for (boolean decoded : new boolean[] {false, true}) {
            short[] pcm = MusicJoinGainFixtures.pcm(MusicJoinGainTest.analytical(180, 2), 1, false);
            List<SoundPiece> pieces = List.of(
                    new SoundPiece(0, RATE, Arrays.copyOf(pcm, RATE * 2), 0, 0).heldAt(0, 0),
                    new SoundPiece(RATE, pcm.length / 2 - RATE,
                            Arrays.copyOfRange(pcm, RATE * 2, pcm.length), 0, 0));
            MusicJoinPreparation plan = new MusicJoinPreparation(FORMAT, devices, pieces, RATE * 280 / 1000, true);
            plan.awaitForTest();
            SimulatedOutput.Clock time = new SimulatedOutput.Clock();
            SimulatedOutput output = new SimulatedOutput(time);
            SenderClock clock = new SenderClock();
            clock.onExchange(time.now, time.now, time.now, time.now);
            AudioPlayback playback = new AudioPlayback(FORMAT, clock, new PlaybackDelay(),
                    new PlaybackStats(false), tv.mooncast.receiver.airplay.ReceiverLog.NONE,
                    new PcmDecoder(), output, () -> time.now, () -> false);
            long start = time.now + 100_000_000L;
            playback.reserveHeldDiagnostic(List.of());
            playback.prepareJoin(plan);
            int until = RATE + RATE / 20;
            for (int from = 0; from < until;) {
                int n = Math.min(FRAME, until - from);
                if (from < RATE) n = Math.min(n, RATE - from);
                SoundPiece piece = new SoundPiece(from, n, Arrays.copyOfRange(pcm, from * 2, (from + n) * 2),
                        start + nanos(from), time.now);
                if (from < RATE) piece = piece.heldAt(from, piece.senderTimeNs);
                playback.play(piece);
                from += n;
            }
            int startIndex = until;
            short[] different = new short[RATE / 10 * 2];
            Arrays.fill(different, (short) 1234);
            if (decoded) playback.play(new SoundPiece(RATE, different.length / 2, different,
                    start + nanos(until), time.now));
            else playback.play(bytes(different), RATE, start + nanos(until), time.now, false);
            time.now += 400_000_000L;
            output.advance();
            assertTrue(output.heard.size() > startIndex + RATE / 50);
            for (int i = startIndex + RATE / 50; i < output.heard.size(); i++) {
                assertEquals("jumped payload remains its own sound", 1234, output.heard.get(i).left);
            }
            playback.closeDiagnostic();
        }
    }

    @Test public void anIncompletePrefixDoesNotBlockAnotherPreparedPair() throws Exception {
        short[] pcm = MusicJoinGainFixtures.pcm(MusicJoinGainTest.analytical(180, 2), 1, false);
        SoundPiece held = new SoundPiece(0, RATE, Arrays.copyOf(pcm, RATE * 2), 0, 0).heldAt(0, 0);
        SoundPiece first = new SoundPiece(RATE, FRAME, Arrays.copyOfRange(pcm, RATE * 2, RATE * 2 + FRAME * 2), 0, 0);
        java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch proceed = new java.util.concurrent.CountDownLatch(1);
        AudioPlayer.Devices incompleteDevices = new AudioPlayer.Devices() {
            @Override public AudioDecoder decoder(AudioFormat format) {
                entered.countDown();
                try { assertTrue(proceed.await(2, java.util.concurrent.TimeUnit.SECONDS)); }
                catch (InterruptedException interrupted) { throw new AssertionError(interrupted); }
                return new PcmDecoder();
            }
        };
        MusicJoinPreparation incomplete = new MusicJoinPreparation(FORMAT, incompleteDevices,
                List.of(held, first), RATE * 280 / 1000, true);
        try {
            // Establish worker order independently of the incoming queue and startup warmup.
            assertTrue(entered.await(2, java.util.concurrent.TimeUnit.SECONDS));
            SoundPiece fresh = new SoundPiece(RATE, pcm.length / 2 - RATE,
                    Arrays.copyOfRange(pcm, RATE * 2, pcm.length), 0, 0);
            MusicJoinPreparation complete = new MusicJoinPreparation(FORMAT, devices,
                    List.of(held, fresh), RATE * 280 / 1000, true);
            long began = System.nanoTime();
            proceed.countDown();
            complete.awaitForTest();
            assertTrue("another prefix must not occupy the worker for its three-second timeout",
                    System.nanoTime() - began < 1_000_000_000L);
            short[] scratch = new short[FRAME * 2];
            assertNotNull(complete.copy(pcm, (RATE - FRAME) * 2, FRAME * 2, RATE - FRAME, scratch));
        } finally {
            proceed.countDown();
            incomplete.cancel();
        }
    }

    @Test public void completePcmWithoutAReadyFitKeepsBothSidesOriginal() throws Exception {
        short[] pcm = MusicJoinGainFixtures.pcm(MusicJoinGainTest.analytical(180, 2), 1, false);
        java.util.concurrent.CountDownLatch copied = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch proceed = new java.util.concurrent.CountDownLatch(1);
        AudioPlayer.Devices stalled = new AudioPlayer.Devices() {
            @Override public AudioDecoder decoder(AudioFormat format) {
                copied.countDown();
                try { assertTrue(proceed.await(2, java.util.concurrent.TimeUnit.SECONDS)); }
                catch (InterruptedException interrupted) { throw new AssertionError(interrupted); }
                return new PcmDecoder();
            }
        };
        List<SoundPiece> pieces = List.of(
                new SoundPiece(0, RATE, Arrays.copyOf(pcm, RATE * 2), 0, 0).heldAt(0, 0),
                new SoundPiece(RATE, pcm.length / 2 - RATE,
                        Arrays.copyOfRange(pcm, RATE * 2, pcm.length), 0, 0));
        MusicJoinPreparation plan = new MusicJoinPreparation(FORMAT, stalled, pieces, RATE * 280 / 1000, true);
        try {
            assertTrue(copied.await(2, java.util.concurrent.TimeUnit.SECONDS));
            short[] scratch = new short[FRAME * 2];
            assertNull(plan.copy(pcm, (RATE - FRAME) * 2, FRAME * 2, RATE - FRAME, scratch));
            assertTrue(plan.summary(), plan.summary().contains("estimate not ready"));
            proceed.countDown();
            plan.awaitForTest();
            assertNull(plan.copy(pcm, RATE * 2, FRAME * 2, RATE, scratch));
            assertTrue(plan.summary(), plan.summary().contains("estimate not ready"));
        } finally { proceed.countDown(); }
    }

    private HeldSound held(short[] pcm) {
        HeldSound held = new HeldSound(FORMAT, new PcmDecoder());
        List<SoundPiece> before = new ArrayList<>();
        for (int at = 0; at < RATE; at += FRAME) {
            int n = Math.min(FRAME, RATE - at);
            before.add(new SoundPiece(at, n, Arrays.copyOfRange(pcm, at * 2, (at + n) * 2),
                    nanos(at), nanos(at) - 1_750_000_000L));
        }
        SenderClock clock = new SenderClock();
        clock.onExchange(0, 0, 0, 0);
        held.orderedPause(nanos(RATE) - 1_750_000_000L - 280_000_000L, clock, before);
        held.prepareWith(devices);
        held.begin(before, 0);
        for (int at = RATE; at < RATE * 3 / 2; at += FRAME) {
            int n = Math.min(FRAME, RATE * 3 / 2 - at);
            held.take(SentFrames.frame(new byte[n * 4], at, nanos(at)),
                    nanos(at) - 1_750_000_000L, true, false);
        }
        for (int at = RATE; at < pcm.length / 2; at += FRAME) {
            int n = Math.min(FRAME, pcm.length / 2 - at);
            int position = at + RATE / 2;
            held.take(SentFrames.frame(bytes(Arrays.copyOfRange(pcm, at * 2, (at + n) * 2)),
                    position, nanos(position)), nanos(position) - 1_750_000_000L, true, true);
        }
        return held;
    }

    private short[] render(List<SoundPiece> pieces, int frames) {
        short[] result = new short[frames * 2];
        int count = 0;
        for (SoundPiece piece : pieces) {
            int n = Math.min(piece.frames, frames - count);
            if (n == 0) break;
            short[] source = piece.samples;
            int offset = 0;
            if (piece.preparation != null) {
                short[] scratch = new short[n * 2];
                short[] corrected = piece.preparation.copy(source, 0, n * 2,
                        piece.preparationPosition, scratch);
                if (corrected != null) source = corrected;
            }
            System.arraycopy(source, offset, result, count * 2, n * 2);
            count += n;
        }
        assertEquals(frames, count);
        return result;
    }

    private static long nanos(long frames) { return frames * 1_000_000_000L / RATE; }
    private static byte[] bytes(short[] pcm) {
        byte[] bytes = new byte[pcm.length * 2];
        for (int i = 0; i < pcm.length; i++) { bytes[2 * i] = (byte) (pcm[i] >> 8); bytes[2 * i + 1] = (byte) pcm[i]; }
        return bytes;
    }
}
