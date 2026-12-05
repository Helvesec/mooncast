package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

/** An incomplete overlap must give way before the new sound becomes due. */
public class ReopenedOverlapTimingTest {
    private static final long MS = PausedMusicRig.MS;
    private static final int RATE = PausedMusicRig.RATE;
    private static final int FRAME = PausedMusicRig.FRAME;

    @Test public void anIncompleteLongOverlapKeepsTheWholeNewStreamAtItsDeadline()
            throws Exception {
        PausedMusicRig rig = paused();
        long play = rig.time.now;
        rig.ordered(MusicCommand.PLAY);
        rig.run(38);
        long setup = rig.time.now;
        long newStart = rig.place - RATE * 6L / 5;
        long first = 3_000_000_000L + SentFrames.samples(1806);
        long due = setup + 1806 * MS;
        // Open the real renderer while the fixture's automatic sender stays closed.
        rig.sink.onAudioFormat(rig.format);
        rig.sink.onAudioFlush();
        rig.run(56);
        // Forty ms identify a possible 1.2-second repetition, but cannot prove its end.
        for (int i = 0; i < 5; i++) send(rig, first, due, newStart, i);
        rig.run(1554);
        String fallback = rig.log.stream().filter(line -> line.contains("overlap not proved"))
                .findFirst().orElseThrow(() -> new AssertionError(rig.log.toString()));
        long fallbackMs = Long.parseLong(fallback.substring(0, fallback.indexOf(' ')));
        assertTrue("new head is released with the required margin: " + fallback,
                fallbackMs * MS <= due - rig.origin - SoundResume.LAST_CALL_NS + MS);
        assertTrue("no retained prefix is guessed", rig.heard(play, due - 3 * MS).isEmpty());
        // The stalled sender catches up while the complete new head is still on time.
        for (int i = 5; i < 130; i++) send(rig, first, due, newStart, i);
        rig.run(1400);
        List<SimulatedOutput.Heard> heard = rig.heard(play, Long.MAX_VALUE);
        int bend = JoinRamp.framesAt(RATE) + 10;
        assertTrue("new sound is heard", heard.size() > RATE);
        assertTrue("new sound keeps its deadline", Math.abs(heard.get(0).atNs - due) < 3 * MS);
        assertEquals("no new head was discarded", newStart + bend, heard.get(bend).place());
        long gap = 0;
        for (int i = bend + 1; i < heard.size(); i++) {
            assertEquals("new content is continuous", heard.get(i - 1).place() + 1,
                    heard.get(i).place());
            gap = Math.max(gap, heard.get(i).atNs - heard.get(i - 1).atNs);
        }
        assertTrue("new playback has no gap", gap < 3 * MS);
        assertFalse("uncertain held content was never released: " + rig.log,
                rig.log.stream().anyMatch(line -> line.contains("Music resumed:")));
    }

    @Test public void aProvedLongOverlapKeepsItsShortUniquePrefixUntilPlayIsAccepted()
            throws Exception {
        PausedMusicRig rig = paused();
        List<SimulatedOutput.Heard> before = rig.heard();
        long last = before.get(before.size() - 1).place();
        long setup = rig.time.now;
        long newStart = rig.place - RATE;
        long unique = newStart - last - 1;
        assertTrue("the unique prefix is shorter than the original holding threshold",
                unique > 0 && unique * 1000 / RATE < SoundResume.LEAST_MS);
        long first = 3_000_000_000L + SentFrames.samples(1806);
        long due = setup + 1806 * MS;
        rig.sink.onAudioFormat(rig.format);
        rig.run(56);
        // A decoded burst proves the whole suffix, before PLAY has been accepted.
        for (int i = 0; i < 130; i++) send(rig, first, due, newStart, i);
        rig.run(200);
        assertTrue("a completed comparison is not an order",
                rig.heard(setup, Long.MAX_VALUE).isEmpty());
        rig.ordered(MusicCommand.PLAY);
        rig.run(3000);
        List<SimulatedOutput.Heard> heard = rig.heard(setup, Long.MAX_VALUE);
        int bend = JoinRamp.framesAt(RATE) + 10;
        assertTrue("unique held music and the new stream play", heard.size() > RATE);
        assertEquals("the unique prefix is not discarded after waiting for PLAY",
                last + 1 + bend, heard.get(bend).place());
        long gap = 0;
        for (int i = bend + 1; i < heard.size(); i++) {
            assertEquals("no duplicate or skipped content at the join",
                    heard.get(i - 1).place() + 1, heard.get(i).place());
            gap = Math.max(gap, heard.get(i).atNs - heard.get(i - 1).atNs);
        }
        assertTrue("the held/new join is continuous", gap < 3 * MS);
        assertTrue(rig.log.toString(), rig.log.stream()
                .anyMatch(line -> line.contains("Music resumed:")));
    }

    private static PausedMusicRig paused() throws Exception {
        PausedMusicRig rig = new PausedMusicRig();
        rig.playFor(4000, true);
        rig.ordered(MusicCommand.PAUSE);
        rig.appPauses();
        rig.in(335, () -> rig.caps(false));
        rig.in(359, () -> rig.caps(true));
        rig.in(2385, rig::closeStream);
        rig.run(5000);
        return rig;
    }

    private static void send(PausedMusicRig rig, long first, long due, long newStart, int i) {
        long offset = (long) i * FRAME;
        rig.sink.onAudioFrame(SentFrames.frame(SimulatedOutput.music(newStart + offset, FRAME),
                first + offset, due + SentFrames.nanos(offset)));
    }
}
