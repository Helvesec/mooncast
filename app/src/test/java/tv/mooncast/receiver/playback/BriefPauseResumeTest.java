package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import tv.mooncast.receiver.airplay.MusicCommand;

/** PLAY may be accepted before the sender reports the pause it answers. */
@RunWith(Parameterized.class)
public class BriefPauseResumeTest {
    @Parameterized.Parameters(name = "silence={0}ms, worker delayed={1}, earlier gap={2}")
    public static Object[][] timings() {
        return new Object[][] {{0, false, false}, {35, false, false}, {99, false, false},
                {0, true, true}, {35, true, true}, {99, true, true}};
    }
    private static final int secondMs = 250;
    private final int silenceMs;
    private final boolean delayed;
    private final boolean earlierGap;
    public BriefPauseResumeTest(int silenceMs, boolean delayed, boolean earlierGap) {
        this.silenceMs = silenceMs;
        this.delayed = delayed;
        this.earlierGap = earlierGap;
    }
    @Test public void aSecondOkBeforeTheLatePausedStateKeepsTheShortResume() throws Exception {
        PausedMusicRig rig = new PausedMusicRig();
        rig.playFor(4_000, true);
        if (earlierGap) {
            // A short quiet passage already in the music must not become the pause.
            rig.appPauses();
            rig.run(150);
            rig.appPlays();
            rig.run(500);
        }
        long first = rig.time.now;
        rig.ordered(MusicCommand.PAUSE);
        rig.in(secondMs - silenceMs, rig::appPauses);
        rig.in(secondMs, () -> {
            rig.ordered(MusicCommand.PLAY);
            rig.appPlays();
        });
        rig.in(335, () -> {
            rig.caps(false);
            // Both network states arrive before the audio worker handles its cut.
            if (delayed) rig.time.pass(25 * PausedMusicRig.MS);
        });
        rig.in(360, () -> rig.caps(true));
        rig.in(375, rig::tellPlace);
        rig.run(4_000);
        List<SimulatedOutput.Heard> heard = rig.heard(first, Long.MAX_VALUE);
        long longest = 0;
        for (int i = 1; i < heard.size(); i++) {
            longest = Math.max(longest, heard.get(i).atNs - heard.get(i - 1).atNs);
        }
        System.out.println("silence " + silenceMs + ", second OK at " + secondMs + " ms: longest silence "
                + longest / PausedMusicRig.MS + " ms");
        assertTrue("silence " + longest / PausedMusicRig.MS + " ms: " + rig.log,
                longest < (earlierGap ? 155 : silenceMs + 3) * PausedMusicRig.MS);
        int bend = 2 * JoinRamp.framesAt(PausedMusicRig.RATE) + 10;
        int join = -1;
        for (int i = 1; i < heard.size(); i++) {
            if (heard.get(i).place() == heard.get(i - 1).place() + 1) continue;
            if (join < 0) join = i;
            assertTrue("only the join is bent: " + rig.log, i < join + bend);
        }
        long skipped = heard.get(heard.size() - 1).place() - heard.get(0).place()
                - (heard.size() - 1);
        System.out.println("skipped=" + skipped + " samples");
        org.junit.Assert.assertEquals("no repeated or missing passage", 0, skipped);
        assertTrue("held sound used: " + rig.log,
                rig.log.stream().anyMatch(line -> line.contains("Music resumed:")));
    }
}
