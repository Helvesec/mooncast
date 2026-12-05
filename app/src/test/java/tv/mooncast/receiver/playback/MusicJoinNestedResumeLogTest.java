package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

public class MusicJoinNestedResumeLogTest {
    private static final int RATE = SimulatedOutput.RATE;
    private static final long MS = SimulatedOutput.MS;

    @Test public void aThirdResumeAbandonedWhileItReplaysTheSecondPlanNeverClaimsThatPlan()
            throws Exception {
        for (boolean close : new boolean[] {false, true}) {
            PausedMusicRig rig = new PausedMusicRig();
            long[] boundary = {Long.MAX_VALUE};
            rig.musicSample = place -> sample(place, boundary[0]);
            rig.playFor(4000, true);
            boundary[0] = rig.musicHead() + RATE * 260L / 1000;
            pause(rig);
            advance(rig, 1700);
            play(rig);
            advance(rig, 1100);
            boundary[0] = rig.musicHead() + RATE * 260L / 1000;
            pause(rig);
            advance(rig, 1700);
            play(rig);
            advance(rig, 350);
            boundary[0] = rig.musicHead() + RATE * 260L / 1000;
            pause(rig);
            advance(rig, 1700);
            MusicJoinLog.awaitAllForTest(rig.lines);
            rig.log.clear();
            play(rig);
            advance(rig, 100);
            AudioPlayer player = rig.player();
            AudioPlayback playback = (AudioPlayback) MusicJoinTestInput.field(player, "playback");
            if (close) playback.closeDiagnostic(); else playback.discard();
            MusicJoinLog.awaitAllForTest(rig.lines);
            List<String> abandoned = rig.log.stream().filter(line -> line.contains("Music join:")
                    && line.endsWith(close ? "closed before join" : "discarded before join")).toList();
            assertEquals(rig.log.toString(), 1, abandoned.size());
            String line = abandoned.get(0);
            System.out.println("D8 simulated player " + line);
            assertTrue(line, line.contains("held tail not reached"));
            assertFalse(line, line.contains("gain correction applied"));
            assertFalse(line, line.contains("tail P + A 268.0 ms"));
            rig.closeStream();
        }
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
