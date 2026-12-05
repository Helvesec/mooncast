package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;
import java.util.Arrays;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

public class MusicJoinQuickRepauseTest {
    private static final int RATE = SimulatedOutput.RATE;
    private static final long MS = SimulatedOutput.MS;

    @Test public void aSecondPauseAtSixHundredMillisecondsRetainsTheInteriorPair() throws Exception {
        check(600);
    }

    @Test public void aSecondPauseAtNineHundredMillisecondsRetainsTheInteriorPair() throws Exception {
        check(900);
    }

    private static void check(int afterPlay) throws Exception {
        PausedMusicRig rig = new PausedMusicRig();
        long[] boundary = {Long.MAX_VALUE};
        rig.musicSample = place -> sample(place, boundary[0]);
        rig.playFor(4000, true);
        boundary[0] = rig.musicHead() + RATE * 260L / 1000;
        pause(rig);
        advance(rig, 1700);
        play(rig);
        advance(rig, afterPlay);
        SoundResume resume = (SoundResume) MusicJoinTestInput.field(rig.player(), "resume");
        MusicJoinPreparation first = (MusicJoinPreparation) MusicJoinTestInput.field(resume, "preparation");
        assertNotNull("the first pause has a published plan", first);
        first.awaitForTest();
        assertFalse("the first held tail has not yet been selected", (boolean)
                MusicJoinTestInput.field(first, "decided"));
        pause(rig);
        advance(rig, 1700);
        play(rig);
        advance(rig, 4000);
        MusicJoinLog.awaitAllForTest(rig.lines);
        assertTrue(first.summary(), first.summary().contains("applied"));
        assertFalse(first.summary(), first.summary().contains("held music withdrawn"));
        String line = rig.log.stream().filter(value -> value.contains("Music join:")
                && value.contains("gain correction applied") && value.contains("complete"))
                .findFirst().orElseThrow(() -> new AssertionError(rig.log.toString()));
        assertTrue(line, line.contains("underruns 0 at estimated join"));
        assertTrue(line, line.contains(", 0 after 400 ms"));
        MusicJoinGain.Result fit = (MusicJoinGain.Result) MusicJoinTestInput.field(first, "selected");
        assertNotNull(fit);
        short[] pcm = Arrays.copyOf(fit.heldPcm, fit.heldPcm.length + fit.freshPcm.length);
        System.arraycopy(fit.freshPcm, 0, pcm, fit.heldPcm.length, fit.freshPcm.length);
        assertEquals(MusicJoinMeasuredFixtures.JOIN * 2, fit.heldPcm.length);
        double minimum = MusicJoinMeasuredFixtures.bounds(pcm, 20)[0] - fit.heldRamp.referenceDb;
        assertTrue("interior corrected sliding minimum=" + minimum, minimum >= -6);
        int join = fit.heldPcm.length / 2;
        for (int f = join - RATE / 5; f < join + RATE / 5; f++) {
            assertTrue("no digital silence around the interior join", pcm[f * 2] != 0 || pcm[f * 2 + 1] != 0);
        }
        System.out.println("Quick repause " + afterPlay + " ms: minimum20=" + minimum + "; " + line);
    }

    private static void pause(PausedMusicRig rig) {
        rig.ordered(MusicCommand.PAUSE);
        rig.in(260, rig::appPauses);
        rig.in(335, () -> rig.caps(false));
        rig.in(359, () -> rig.caps(true));
    }

    private static void play(PausedMusicRig rig) {
        rig.ordered(MusicCommand.PLAY);
        rig.appPlaysIn(50);
        rig.in(65, () -> rig.caps(true));
        rig.in(75, rig::tellPlace);
    }

    private static void advance(PausedMusicRig rig, int ms) throws Exception {
        long end = rig.time.now + ms * MS;
        while (rig.time.now < end) {
            rig.run(Math.min(1, (end - rig.time.now) / 1e6));
            MusicJoinTestBarrier.awaitQueuedPrefix(rig.player());
            MusicJoinLog.awaitAllForTest(rig.lines);
        }
    }

    private static int sample(long place, long boundary) {
        double elapsed = (place - boundary) * 1000.0 / RATE;
        double attenuation = elapsed < -180 || elapsed >= 160 ? 0
                : elapsed < 0 ? -24 * (elapsed + 180) / 180 : -24 + 24 * elapsed / 160;
        return (int) Math.round(8000 * Math.sin(2 * Math.PI * 200 * place / RATE + .37)
                * Math.pow(10, attenuation / 20));
    }
}
