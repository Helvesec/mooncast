package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

/** Drives the real player: the new prefix still waits in its compressed input queue. */
public class OrderedMusicJoinTest {
    private static final int RATE = SimulatedOutput.RATE;
    private static final long MS = SimulatedOutput.MS;
    private static final double REFERENCE = 20 * Math.log10(8000 / Math.sqrt(2) / 32768.0);

    @Test public void aTelevisionPauseDecodesAheadAndRestoresBothFadesBeforeTheirWrites()
            throws Exception {
        Result result = run(true);
        assertTrue(result.line, result.line.contains("gain correction applied"));
        double[] held = levels(result.line, "held");
        double[] after = levels(result.line, "new");
        assertLevels(held, held.length - 10, held.length);
        assertLevels(after, 0, 10);
        assertTrue(result.line, result.line.contains("silence written 0.000 ms"));
        Matcher counters = Pattern.compile("underruns (\\d+) at estimated join.*?, (\\d+) after 400 ms")
                .matcher(result.line);
        assertTrue(result.line, counters.find());
        assertEquals("the simulated sink stayed fed across the join", counters.group(1),
                counters.group(2));
    }

    @Test public void theSameFadesWithoutAnAcceptedPauseKeepTheirOriginalLevelAndTiming()
            throws Exception {
        Result original = run(false);
        Result corrected = run(true);
        assertTrue(original.line, original.line.contains("gain correction none"));
        double[] held = levels(original.line, "held");
        double[] after = levels(original.line, "new");
        assertTrue(original.line, held[held.length - 1] < REFERENCE - 18);
        assertTrue(original.line, after[0] < REFERENCE - 18);
        assertEquals("first resumed sample, rounded to milliseconds", original.resumeMs,
                corrected.resumeMs);
        assertEquals("same number of frames through the same simulated deadline",
                original.frames, corrected.frames);
        assertEquals("unchanged priming before the first resumed sound", original.silence,
                corrected.silence);
        assertEquals("unchanged cumulative output counter", original.underruns, corrected.underruns);
    }

    @Test public void commonPresentationDelayDoesNotMoveTheSenderPauseBoundary() throws Exception {
        Result delayed = run(true, 240 * MS);
        assertTrue(delayed.line, delayed.line.contains("gain correction applied"));
        double[] held = levels(delayed.line, "held");
        assertLevels(held, held.length - 10, held.length);
        assertLevels(levels(delayed.line, "new"), 0, 10);
    }

    private static Result run(boolean accepted) throws Exception { return run(accepted, 0); }

    private static Result run(boolean accepted, long delay) throws Exception {
        return run(accepted, delay, 0);
    }

    @Test public void aDelayedPreparationDoesNotRaceTheSimulatedTailDeadline() throws Exception {
        Result delayed = run(true, 0, 100);
        assertTrue(delayed.line, delayed.line.contains("gain correction applied"));
        Result normal = run(true, 0, 0);
        assertEquals(normal.resumeMs, delayed.resumeMs);
        assertEquals(normal.silence, delayed.silence);
        assertEquals(normal.underruns, delayed.underruns);
        assertEquals(normal.frames, delayed.frames);
    }

    private static Result run(boolean accepted, long delay, int workerDelay) throws Exception {
        PausedMusicRig rig = new PausedMusicRig();
        rig.previewDelayMs = workerDelay;
        if (delay > 0) rig.delay.requireForAudio(delay, 80 * MS);
        long[] boundary = {Long.MAX_VALUE};
        rig.musicSample = place -> sample(place, boundary[0]);
        rig.playFor(4000, true);
        boundary[0] = rig.musicHead() + RATE * 260L / 1000;
        if (accepted) rig.ordered(MusicCommand.PAUSE);
        rig.in(260, rig::appPauses);
        rig.in(335, () -> rig.caps(false));
        rig.in(359, () -> rig.caps(true));
        advance(rig, 1700);
        MusicJoinLog.awaitAllForTest(rig.lines);
        rig.log.clear();
        long resumed = rig.time.now;
        int oldFrames = rig.heard().size();
        int oldSilence = rig.outputs.stream().mapToInt(output -> output.silentFramesWritten).sum();
        int oldUnderruns = rig.outputs.stream().mapToInt(SimulatedOutput::underruns).sum();
        rig.ordered(MusicCommand.PLAY);
        rig.appPlaysIn(50);
        rig.in(65, () -> rig.caps(true));
        rig.in(75, rig::tellPlace);
        advance(rig, 4000);
        MusicJoinLog.awaitAllForTest(rig.lines);
        String line = rig.log.stream().filter(value -> value.contains("Music join:")
                && value.contains("complete")).findFirst()
                .orElseThrow(() -> new AssertionError(rig.log.toString()));
        List<SimulatedOutput.Heard> heard = rig.heard();
        long resumeMs = Math.round((heard.get(oldFrames).atNs - resumed) / 1e6);
        int silence = rig.outputs.stream().mapToInt(output -> output.silentFramesWritten).sum()
                - oldSilence;
        int underruns = rig.outputs.stream().mapToInt(SimulatedOutput::underruns).sum() - oldUnderruns;
        System.out.println("Ordered music join: accepted=" + accepted + ", common delay=" + delay
                + " ns, resume=" + resumeMs + " ms, frames=" + (heard.size() - oldFrames)
                + ", priming silence=" + silence + " frames, output underruns=" + underruns
                + "; " + line);
        return new Result(line, resumeMs, heard.size() - oldFrames, silence, underruns);
    }

    private static int sample(long place, long boundary) {
        double elapsed = (place - boundary) * 1000.0 / RATE;
        double attenuation = elapsed < -180 || elapsed >= 160 ? 0
                : elapsed < 0 ? -24 * (elapsed + 180) / 180 : -24 + 24 * elapsed / 160;
        double wave = Math.sin(2 * Math.PI * 200 * place / RATE + .37);
        return (int) Math.round(8000 * wave * Math.pow(10, attenuation / 20));
    }

    private static void advance(PausedMusicRig rig, int ms) throws Exception {
        long end = rig.time.now + ms * MS;
        while (rig.time.now < end) {
            rig.run(Math.min(1, (end - rig.time.now) / 1e6));
            MusicJoinTestBarrier.awaitQueuedPrefix(rig.player());
        }
    }

    private static double[] levels(String line, String side) {
        Matcher matcher = Pattern.compile(side + " \\[([^]]*)\\]").matcher(line);
        assertTrue(line, matcher.find());
        String[] values = matcher.group(1).split(" ");
        double[] levels = new double[values.length];
        for (int i = 0; i < values.length; i++) levels[i] = Double.parseDouble(values[i]);
        return levels;
    }

    private static void assertLevels(double[] levels, int from, int to) {
        for (int i = from; i < to; i++) {
            assertTrue("bin=" + i + ": " + levels[i], levels[i] >= REFERENCE - 6);
            assertTrue("bin=" + i + ": " + levels[i], levels[i] <= REFERENCE + 3);
        }
    }

    private record Result(String line, long resumeMs, int frames, int silence, int underruns) {}
}
