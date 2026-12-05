package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;
import tv.mooncast.receiver.airplay.TrackProgress;

/** The resume correction and the temporary seek gain share the actual PCM output path. */
public class MusicJoinSeekGainTest {
    private static final int RATE = MusicJoinTestInput.RATE, JOIN = MusicJoinTestInput.JOIN;
    private static final int FRAME = MusicJoinTestInput.FRAME;
    private static final int MUTE = JOIN - RATE * 80 / 1000;
    private static final int ANCHOR = JOIN + RATE * 30 / 1000;
    private static final int FADE = RATE * SeekOutputGain.FADE_MS / 1000;
    private enum Control { ABSENT, IDLE, SEEK, MUTED }

    @Test public void idleSeekControlPreservesCorrectedPcmAndPresentation() throws Exception {
        Run original = play(false, Control.ABSENT);
        Run corrected = play(true, Control.ABSENT);
        Run installed = play(true, Control.IDLE);
        assertTrue("the fixture must exercise the correction", corrected.changedFrom(original));
        assertArrayEquals(corrected.pcm, installed.pcm);
        samePresentation(original, corrected);
        samePresentation(corrected, installed);
    }

    @Test public void confirmedSeekCutsAndReopensCorrectedSamplesWithoutChangingPresentation()
            throws Exception {
        Run original = play(false, Control.ABSENT);
        Run corrected = play(true, Control.IDLE);
        Run seeking = play(true, Control.SEEK);
        assertTrue("correction remains active after the seek opens",
                different(original.pcm, corrected.pcm, ANCHOR + FADE, JOIN + RATE / 10));
        samePresentation(corrected, seeking);
        assertTrue(seeking.reached);
        for (int frame = 0; frame < corrected.pcm.length / 2; frame++) {
            double gain = frame < MUTE ? 1
                    : frame < MUTE + FADE ? 1 - (frame - MUTE + 1.0) / FADE
                    : frame < ANCHOR ? 0
                    : frame < ANCHOR + FADE ? (frame - ANCHOR + 1.0) / FADE : 1;
            for (int channel = 0; channel < 2; channel++) {
                int at = frame * 2 + channel;
                assertEquals("corrected sample under seek envelope at " + at,
                        Math.round(corrected.pcm[at] * gain), seeking.pcm[at], 1.0);
                if (gain == 0 || gain == 1)
                    assertEquals("exact endpoint at " + at, gain == 0 ? 0 : corrected.pcm[at],
                            seeking.pcm[at]);
            }
        }
    }

    @Test public void joinDiagnosticKeepsCorrectedLevelsWhileSeekOutputIsMuted()
            throws Exception {
        Run corrected = play(true, Control.IDLE);
        Run muted = play(true, Control.MUTED);
        for (short sample : muted.pcm) assertEquals(0, sample);
        assertEquals(1, corrected.logs.size());
        assertEquals(1, muted.logs.size());
        String line = muted.logs.get(0);
        assertTrue(line, line.contains("gain correction applied"));
        assertEquals("seek attenuation must not conceal the corrected join levels",
                withoutWorkerTiming(corrected.logs.get(0)), withoutWorkerTiming(line));
        samePresentation(corrected, muted);
    }

    private static String withoutWorkerTiming(String line) {
        // Separate preparations finish at different wall-clock times, outside the PCM clock.
        return line.replaceAll("estimate ready [+-]\\d+\\.\\d+ ms after first held-tail write",
                "estimate ready before first held-tail write");
    }

    private static boolean different(short[] first, short[] second, int from, int end) {
        for (int at = from * 2; at < end * 2; at++) if (first[at] != second[at]) return true;
        return false;
    }

    private static void samePresentation(Run first, Run second) {
        assertEquals(first.pcm.length, second.pcm.length);
        assertEquals(first.priming, second.priming);
        assertEquals(first.heard.size(), second.heard.size());
        assertEquals(first.pcm.length / 2, second.heard.size());
        for (int frame = 0; frame < first.heard.size(); frame++)
            assertEquals("presentation at frame " + frame,
                    first.heard.get(frame).atNs, second.heard.get(frame).atNs);
    }

    private static Run play(boolean correct, Control mode) throws Exception {
        MusicJoinTestInput input = new MusicJoinTestInput();
        short[] original = input.pcm.clone();
        MusicJoinPreparation preparation = correct ? input.complete() : null;
        SimulatedOutput.Clock time = new SimulatedOutput.Clock();
        CapturedOutput output = new CapturedOutput(time, input.pcm.length + RATE * 2);
        List<String> logs = new ArrayList<>();
        ReceiverLog log = new ReceiverLog() {
            @Override public void info(String line) { if (line.startsWith("Music join:")) logs.add(line); }
            @Override public void warn(String line, Throwable failure) { throw new AssertionError(line, failure); }
        };
        SenderClock clock = new SenderClock();
        clock.onExchange(time.now, time.now, time.now, time.now);
        AudioPlayback playback = new AudioPlayback(MusicJoinTestInput.FORMAT, clock,
                new PlaybackDelay(), new PlaybackStats(false), log, new PcmDecoder(), output,
                () -> time.now, () -> false);
        SeekOutputGain control = new SeekOutputGain();
        Object gesture = new Object();
        if (mode == Control.MUTED) control.mute(gesture);
        if (mode != Control.ABSENT) playback.seekGain(control);
        playback.reserveHeldDiagnostic(List.of());
        playback.prepareJoin(preparation);
        long start = time.now, due = start + 100_000_000L;
        int priming = 0;
        for (int at = 0; at < input.pcm.length / 2;) {
            if (at == MUTE && mode == Control.SEEK) {
                control.mute(gesture);
                control.at(gesture, new TrackProgress(90_000, 240_000, 0, ANCHOR, RATE));
            }
            int count = Math.min(FRAME, input.pcm.length / 2 - at);
            for (int boundary : new int[] {MUTE, JOIN, ANCHOR})
                if (at < boundary) count = Math.min(count, boundary - at);
            short[] samples = Arrays.copyOfRange(input.pcm, at * 2, (at + count) * 2);
            short[] before = samples.clone();
            SoundPiece piece = new SoundPiece(at, count, samples,
                    due + at * 1_000_000_000L / RATE, start);
            if (at < JOIN) piece = piece.heldAt(at, piece.senderTimeNs);
            else if (at == JOIN) piece = piece.atResumeJoin();
            playback.play(piece);
            assertArrayEquals("retained source PCM stays unchanged", before, samples);
            if (at == 0) priming = output.count / 2 - count;
            at += count;
        }
        assertEquals("no inserted or discarded source frames", input.pcm.length,
                output.count - priming * 2);
        assertEquals("no underrun while feeding", 0, output.sink.underruns());
        assertArrayEquals(original, input.pcm);
        time.now += 300_000_000L;
        output.sink.advance();
        playback.closeDiagnostic();
        MusicJoinLog.awaitAllForTest(log);
        if (correct) assertTrue(preparation.summary(), preparation.summary().contains("applied"));
        return new Run(Arrays.copyOfRange(output.accepted, priming * 2, output.count),
                new ArrayList<>(output.sink.presented.subList(priming, output.sink.presented.size())),
                priming, control.reached(gesture), logs);
    }

    private record Run(short[] pcm, List<SimulatedOutput.Heard> heard, int priming,
            boolean reached, List<String> logs) {
        boolean changedFrom(Run other) { return !Arrays.equals(pcm, other.pcm); }
    }

    /** Partial writes include zero samples and retain their presentation dates. */
    private static final class CapturedOutput implements PcmOutput {
        final SimulatedOutput sink;
        final short[] accepted;
        int count;
        CapturedOutput(SimulatedOutput.Clock time, int capacity) {
            sink = new SimulatedOutput(time);
            sink.presented = new ArrayList<>();
            accepted = new short[capacity];
        }
        @Override public int write(short[] samples, int offset, int length) {
            int taken = sink.write(samples, offset, Math.min(length, 146));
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
