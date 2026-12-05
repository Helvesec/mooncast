package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import tv.mooncast.receiver.airplay.AudioFormat;

public class MusicJoinLateDiagnosticTest {
    @Test public void aSnapshotSeesAnEstimateThatFinishesThreeHundredMillisecondsAfterTheDecision()
            throws Exception {
        MusicJoinTestInput input = new MusicJoinTestInput();
        CountDownLatch decoded = new CountDownLatch(1), resume = new CountDownLatch(1);
        int rate = MusicJoinTestInput.RATE, frame = MusicJoinTestInput.FRAME;
        AudioPlayer.Devices devices = new AudioPlayer.Devices() {
            @Override public AudioDecoder decoder(AudioFormat format) {
                return new AudioDecoder() {
                    final PcmDecoder delegate = new PcmDecoder();
                    @Override public void decode(byte[] bytes, long tag, Output output)
                            throws AudioDecoderException {
                        delegate.decode(bytes, tag, output);
                        decoded.countDown();
                        try {
                            if (!resume.await(3, TimeUnit.SECONDS)) throw new AssertionError("test release missing");
                        } catch (InterruptedException e) { throw new AssertionError(e); }
                    }
                    @Override public void reset() { delegate.reset(); }
                    @Override public void release() { delegate.release(); }
                };
            }
        };
        int prefix = rate * 400 / 1000;
        MusicJoinPreparation plan = new MusicJoinPreparation(MusicJoinTestInput.FORMAT,
                devices, input.pieces(frame), rate * 280 / 1000, true);
        AudioQueue<AudioPlayer.Arrival> queue = new AudioQueue<>(MusicJoinTestInput.FORMAT);
        queue.add(input.packet(rate + frame, rate + frame, prefix - frame));
        long limit = System.nanoTime() + 1_000_000_000L;
        while (decoded.getCount() != 0 && System.nanoTime() < limit) {
            plan.preview(queue);
            Thread.sleep(1);
        }
        assertTrue("the prefix was decoded before its worker was released", decoded.await(1, TimeUnit.SECONDS));
        short[] scratch = new short[frame * 2];
        long started = System.nanoTime();
        assertNull(plan.copy(input.pcm, (rate - frame) * 2, scratch.length, rate - frame, scratch));
        assertTrue("audio must not await the worker", System.nanoTime() - started < 50_000_000L);
        MusicJoinDetails snapshot = new MusicJoinDetails();
        plan.detailsInto(snapshot);
        assertFalse(snapshot.applied);
        try { Thread.sleep(300); } finally { resume.countDown(); }
        limit = System.nanoTime() + 2_000_000_000L;
        String line;
        do {
            line = snapshot.summary();
            if (line.contains("estimate ready +")) break;
            Thread.sleep(1);
        } while (System.nanoTime() < limit);
        assertTrue(line, line.contains("estimate ready +"));
        double delay = Double.parseDouble(line.split("estimate ready ")[1].split(" ms")[0]);
        assertTrue(line, delay >= 290 && delay < 1500);
        assertFalse(line, line.contains("gain correction applied"));
        assertNull("a late fit never changes the original decision",
                plan.copy(input.pcm, rate * 2, scratch.length, rate, scratch));
        System.out.println("D10 " + line);
    }

    @Test public void anEarlySignatureRefusalNeverClaimsThatAnEstimateIsNotReady() {
        MusicJoinTestInput input = new MusicJoinTestInput();
        MusicJoinPreparation plan = new MusicJoinPreparation(MusicJoinTestInput.FORMAT,
                MusicJoinTestInput.DEVICES, input.pieces(352), MusicJoinTestInput.RATE * 120 / 1000, true);
        MusicJoinDetails details = new MusicJoinDetails();
        plan.detailsInto(details);
        String line = details.summary();
        assertTrue(line, line.contains("ordered tail outside 150..400 ms"));
        assertTrue(line, line.contains("estimate not started"));
        assertFalse(line, line.contains("not ready"));
    }
}
