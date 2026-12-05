package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

public class LateResumeContradictionTest {
    @Test public void anotherTitleAfterTheHeldSoundCannotDiscardTheNewSound() throws Exception {
        check(2200, false);
    }

    @Test public void anotherTitleWhileHeldSoundRemainsStillWithdrawsIt() throws Exception {
        check(1100, true);
    }

    private static void check(int contraryMs, boolean discards) throws Exception {
        PausedMusicRig rig = new PausedMusicRig();
        rig.playFor(4000, true);
        rig.ordered(MusicCommand.PAUSE);
        rig.appPauses();
        rig.in(335, () -> rig.caps(false));
        rig.in(359, () -> rig.caps(true));
        rig.in(2385, rig::closeStream);
        rig.run(5000);
        rig.ordered(MusicCommand.PLAY);
        rig.openStream(3_000_000_000L, true);
        rig.in(50, () -> rig.caps(true));
        rig.run(contraryMs);
        SimulatedOutput output = rig.outputs.get(1);
        int before = output.discards;
        long at = rig.time.now;
        rig.title("B");
        rig.tellPlace();
        rig.run(1000);
        assertEquals("only unheard retained sound may empty the output: " + rig.log,
                discards ? before + 1 : before, output.discards);
        if (!discards) {
            java.util.List<SimulatedOutput.Heard> heard = rig.heard(at - 100 * PausedMusicRig.MS,
                    Long.MAX_VALUE);
            for (int i = 1; i < heard.size(); i++) {
                assertTrue("new music remains continuous", heard.get(i).atNs
                        - heard.get(i - 1).atNs < 50_000);
            }
        }
    }
}
