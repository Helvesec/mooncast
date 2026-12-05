package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.junit.Test;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;

/** Complete measured pairs through the preparation queue and the actual PCM output feed. */
public class MusicJoinMeasuredPipelineTest {
    private static final int RATE = MusicJoinMeasuredFixtures.RATE, FRAME = 352;
    private static final AudioFormat FORMAT = new AudioFormat(AudioFormat.Codec.PCM, RATE, 2, FRAME);
    private static final AudioPlayer.Devices DEVICES = new AudioPlayer.Devices() {
        @Override public AudioDecoder decoder(AudioFormat format) { return new PcmDecoder(); }
    };

    @Test public void allTwentyMeasuredPairsPreserveEveryOutputFrameAndItsDeadline() throws Exception {
        for (int fixture = 0; fixture < 5; fixture++) for (int carrier = 0; carrier < 4; carrier++) {
            short[] measured = MusicJoinMeasuredFixtures.pcm(MusicJoinMeasuredFixtures.ORDERED[fixture], carrier);
            // The first observation lacks 100 ms. It supplies neither source PCM nor silence.
            int unknown = fixture == 0 ? RATE / 10 : 0;
            short[] pcm = Arrays.copyOfRange(measured, unknown * 2, measured.length);
            int join = MusicJoinMeasuredFixtures.JOIN - unknown;
            int tailMs = MusicJoinMeasuredFixtures.TAIL_MS[fixture];
            MusicJoinPreparation preparation = prepare(pcm, join, tailMs);
            Run before = play(pcm, join, null), after = play(pcm, join, preparation);
            String context = "J" + MusicJoinMeasuredFixtures.IDS[fixture] + " carrier=" + carrier;
            assertTrue(context + ": " + preparation.summary(), preparation.summary().contains("applied"));
            assertEquals(context + " frame count", before.pcm.length, after.pcm.length);
            assertEquals(context + " no music removed", pcm.length, after.pcm.length);
            assertEquals(context + " initial priming", before.primingFrames, after.primingFrames);
            assertEquals(context + " silence inserted after priming", 0, after.insertedFrames);
            assertEquals(context + " original feed underruns", 0, before.underruns);
            assertEquals(context + " corrected feed underruns", 0, after.underruns);
            assertEquals(context + " heard count", before.heard.size(), after.heard.size());
            assertEquals(context + " every source frame presented", pcm.length / 2, after.heard.size());
            for (int i = 0; i < before.pcm.length; i++) {
                assertTrue(context + " attenuation at sample " + i,
                        Math.abs((int) after.pcm[i]) >= Math.abs((int) before.pcm[i]));
            }
            for (int i = 0; i < before.heard.size(); i++) {
                assertEquals(context + " date at frame " + i,
                        before.heard.get(i).atNs, after.heard.get(i).atNs);
            }
            assertEquals(context + " resume in milliseconds", before.resumeMs, after.resumeMs);
            short[] output = measured.clone();
            System.arraycopy(after.pcm, 0, output, unknown * 2, after.pcm.length);
            double reference = MusicJoinMeasuredFixtures.reference(measured, tailMs);
            double[] bounds = MusicJoinMeasuredFixtures.bounds(output, 20);
            assertTrue(context + " minimum=" + (bounds[0] - reference), bounds[0] >= reference - 6);
            assertTrue(context + " maximum=" + (bounds[1] - reference), bounds[1] <= reference + 3);
            System.out.printf(Locale.ROOT,
                    "Measured pipeline J%d carrier=%d tail=%d ms applied; frames=%d resume=%d ms added=0 ms inserted=0 underruns=0 levels=[%.3f,%.3f] dB%n",
                    MusicJoinMeasuredFixtures.IDS[fixture], carrier, tailMs, after.pcm.length / 2,
                    after.resumeMs, bounds[0] - reference, bounds[1] - reference);
        }
    }

    private static MusicJoinPreparation prepare(short[] pcm, int join, int tailMs) throws Exception {
        List<SoundPiece> pieces = List.of(
                new SoundPiece(0, join, Arrays.copyOf(pcm, join * 2), 0, 0).heldAt(0, 0),
                new SoundPiece(join, FRAME, Arrays.copyOfRange(pcm, join * 2, (join + FRAME) * 2), 0, 0));
        AudioQueue<AudioPlayer.Arrival> queue = new AudioQueue<>(FORMAT);
        for (int at = join + FRAME; at < pcm.length / 2; at += FRAME) {
            int count = Math.min(FRAME, pcm.length / 2 - at);
            byte[] bytes = new byte[count * 4];
            for (int f = 0; f < count; f++) SimulatedOutput.sample(bytes, f, pcm[(at + f) * 2], pcm[(at + f) * 2 + 1]);
            queue.add(new AudioPlayer.Arrival(SentFrames.frame(bytes, at, 0), 0));
        }
        int packets = queue.size();
        MusicJoinPreparation preparation = new MusicJoinPreparation(FORMAT, DEVICES, pieces,
                RATE * tailMs / 1000, true);
        long limit = System.nanoTime() + 2_000_000_000L;
        do {
            preparation.preview(queue);
            if ((Long) MusicJoinTestInput.field(preparation, "revision") != 0
                    || (Boolean) MusicJoinTestInput.field(preparation, "finished")) break;
            Thread.sleep(1);
        } while (System.nanoTime() < limit);
        preparation.awaitForTest();
        assertEquals("preview must not consume the playback packets", packets, queue.size());
        return preparation;
    }

    private static Run play(short[] pcm, int join, MusicJoinPreparation preparation) throws Exception {
        SimulatedOutput.Clock time = new SimulatedOutput.Clock();
        long start = time.now;
        RecordedOutput output = new RecordedOutput(time, pcm.length + RATE * 2);
        SenderClock clock = new SenderClock();
        clock.onExchange(time.now, time.now, time.now, time.now);
        AudioPlayback playback = new AudioPlayback(FORMAT, clock, new PlaybackDelay(),
                new PlaybackStats(false), ReceiverLog.NONE, new PcmDecoder(), output, () -> time.now, () -> false);
        reserveIfAvailable(playback);
        playback.prepareJoin(preparation);
        long due = time.now + 100_000_000L;
        int priming = 0;
        for (int at = 0; at < pcm.length / 2;) {
            int count = Math.min(FRAME, pcm.length / 2 - at);
            if (at < join) count = Math.min(count, join - at);
            SoundPiece piece = new SoundPiece(at, count, Arrays.copyOfRange(pcm, at * 2, (at + count) * 2),
                    due + at * 1_000_000_000L / RATE, start);
            if (at < join) piece = piece.heldAt(at, piece.senderTimeNs);
            else if (at == join) piece = piece.atResumeJoin();
            playback.play(piece);
            if (at == 0) priming = output.count / 2 - count;
            at += count;
        }
        int underruns = output.underruns();
        int inserted = output.count / 2 - priming - pcm.length / 2;
        time.now += 300_000_000L;
        output.sink.advance();
        playback.closeDiagnostic();
        List<SimulatedOutput.Heard> played = new ArrayList<>(output.sink.presented.subList(
                priming, output.sink.presented.size()));
        return new Run(Arrays.copyOfRange(output.accepted, priming * 2, output.count),
                played, priming, inserted, underruns,
                Math.round((played.get(0).atNs - start) / 1e6));
    }

    /** Keeps this measured regression runnable against releases predating pause reservation. */
    private static void reserveIfAvailable(AudioPlayback playback) throws Exception {
        try {
            Method reserve = AudioPlayback.class.getDeclaredMethod("reserveHeldDiagnostic", List.class);
            reserve.setAccessible(true);
            reserve.invoke(playback, List.of());
        } catch (NoSuchMethodException eagerReservation) {
            // Earlier output feeds reserved these buffers when their stream opened.
        }
    }

    private record Run(short[] pcm, List<SimulatedOutput.Heard> heard, int primingFrames,
            int insertedFrames, int underruns, long resumeMs) {}

    /** Includes zero crossings, which SimulatedOutput's audible-sample list deliberately omits. */
    private static final class RecordedOutput implements PcmOutput {
        final SimulatedOutput sink;
        final short[] accepted;
        int count;
        RecordedOutput(SimulatedOutput.Clock time, int samples) {
            sink = new SimulatedOutput(time);
            sink.presented = new ArrayList<>();
            accepted = new short[samples];
        }
        @Override public int write(short[] samples, int offset, int length) {
            int taken = sink.write(samples, offset, length);
            System.arraycopy(samples, offset, accepted, count, taken);
            count += taken;
            return taken;
        }
        @Override public long writeWaitNs() { return sink.writeWaitNs(); }
        @Override public void reopen() { sink.reopen(); }
        @Override public long consumedFrames() { return sink.consumedFrames(); }
        @Override public boolean presentation(Presentation into) { return sink.presentation(into); }
        @Override public boolean setSpeed(double factor) { return sink.setSpeed(factor); }
        @Override public void setGain(float gain) { sink.setGain(gain); }
        @Override public void discard() { sink.discard(); }
        @Override public int underruns() { return sink.underruns(); }
        @Override public void release() { sink.release(); }
    }
}
