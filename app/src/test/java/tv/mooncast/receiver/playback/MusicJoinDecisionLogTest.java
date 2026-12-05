package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;

public class MusicJoinDecisionLogTest {
    private static final int RATE = 44100, FRAME = 352;
    private static final AudioFormat FORMAT =
            new AudioFormat(AudioFormat.Codec.PCM, RATE, 2, FRAME);

    @Test public void anAbandonedSecondResumeCannotReportTheFirstCorrection() throws Exception {
        for (boolean close : new boolean[] {false, true}) {
            Fixture f = new Fixture();
            short[] pcm = MusicJoinGainFixtures.pcm(MusicJoinGainTest.analytical(180, 2), 1, false);
            MusicJoinPreparation first = prepare(pcm, 0);
            f.playback.prepareJoin(first);
            f.play(pcm, 0, pcm.length / 2, RATE);
            f.time.pass(300_000_000L);
            f.playback.idle();
            MusicJoinLog.awaitAllForTest(f);
            assertEquals(1, f.lines.size());
            assertTrue(f.lines.get(0), f.lines.get(0).contains("gain correction applied"));

            int base = pcm.length / 2;
            MusicJoinPreparation second = prepare(pcm, base);
            // Like released SoundPieces, the second plan is attached only at its tail.
            f.play(pcm, base, RATE * 300 / 1000, RATE);
            if (close) f.playback.closeDiagnostic();
            else f.playback.discard();
            MusicJoinLog.awaitAllForTest(f);
            assertEquals(2, f.lines.size());
            String line = f.lines.get(1);
            assertTrue(line, line.endsWith(close ? "closed before join" : "discarded before join"));
            assertFalse(line, line.contains("gain correction applied"));
            assertTrue(line, line.contains("held tail not reached"));
            second.cancel();
        }
    }

    private static MusicJoinPreparation prepare(short[] pcm, int base) throws Exception {
        List<SoundPiece> pieces = List.of(
                new SoundPiece(base, RATE, Arrays.copyOf(pcm, RATE * 2), 0, 0).heldAt(base, 0),
                new SoundPiece(base + RATE, pcm.length / 2 - RATE,
                        Arrays.copyOfRange(pcm, RATE * 2, pcm.length), 0, 0));
        MusicJoinPreparation plan = new MusicJoinPreparation(FORMAT,
                new AudioPlayer.Devices() {
                    @Override public AudioDecoder decoder(AudioFormat format) { return new PcmDecoder(); }
                }, pieces, RATE * 280 / 1000, true);
        plan.awaitForTest();
        return plan;
    }

    static final class Fixture implements ReceiverLog {
        final SimulatedOutput.Clock time = new SimulatedOutput.Clock();
        final SimulatedOutput output = new SimulatedOutput(time);
        final List<String> lines = new ArrayList<>();
        final AudioPlayback playback;

        Fixture() {
            SenderClock clock = new SenderClock();
            clock.onExchange(time.now, time.now, time.now, time.now);
            playback = new AudioPlayback(FORMAT, clock, new PlaybackDelay(),
                    new PlaybackStats(false), this, new PcmDecoder(), output,
                    () -> time.now, () -> false);
            playback.reserveHeldDiagnostic(List.of());
        }

        void play(short[] pcm, int base, int frames, int heldFrames) throws Exception {
            long due = time.now + 100_000_000L;
            for (int at = 0; at < frames;) {
                int count = Math.min(FRAME, frames - at);
                if (at < heldFrames) count = Math.min(count, heldFrames - at);
                SoundPiece piece = new SoundPiece(base + at, count,
                        Arrays.copyOfRange(pcm, at * 2, (at + count) * 2),
                        due + at * 1_000_000_000L / RATE, time.now);
                if (at < heldFrames) piece = piece.heldAt(base + at, piece.senderTimeNs);
                else if (at == heldFrames) piece = piece.atResumeJoin();
                playback.play(piece);
                at += count;
            }
        }

        @Override public void info(String line) { if (line.startsWith("Music join:")) lines.add(line); }
        @Override public void warn(String line, Throwable failure) { throw new AssertionError(line, failure); }
    }
}
