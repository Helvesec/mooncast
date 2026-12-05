package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import tv.mooncast.receiver.airplay.MusicCommand;

/** A sender's pause tail remains audible until a reopened stream identifies a changed track. */
@RunWith(Parameterized.class)
public class ReopenedResumeExposureTest {
    private static final long MS = PausedMusicRig.MS;
    private static final int RATE = PausedMusicRig.RATE;

    @Parameterized.Parameters(name = "different title={0}")
    public static Object[][] cases() { return new Object[][] {{false}, {true}}; }

    private final boolean differentTitle;

    public ReopenedResumeExposureTest(boolean differentTitle) {
        this.differentTitle = differentTitle;
    }

    @Test public void measuresExposureWithTheFullTailReceivedAfterTheAcceptedPause()
            throws Exception {
        PausedMusicRig rig = new PausedMusicRig();
        rig.playFor(4000, true);
        rig.ordered(MusicCommand.PAUSE);
        rig.in(260, rig::appPauses);
        rig.in(335, () -> rig.caps(false));
        rig.in(359, () -> rig.caps(true));
        rig.in(2385, rig::closeStream);
        rig.run(5000);
        long newStart = rig.place + 120L * RATE;
        rig.place = newStart;
        long accepted = rig.time.now;
        rig.notesDues();
        rig.ordered(MusicCommand.PLAY);
        rig.firstPacketDelayMs = 56;
        rig.in(33, () -> {
            rig.openStream(3_000_000_000L, true);
            rig.in(1055, () -> {
                // A compatible place leaves the following different title to decide alone.
                if (differentTitle) rig.placeOffMs = -120_000;
                rig.tellPlace();
            });
            rig.in(1063, () -> rig.title(differentTitle ? "B" : "A"));
            rig.in(1063, () -> rig.caps(true));
        });
        rig.run(4500);
        assertTrue(rig.log.toString(), rig.log.stream().anyMatch(s -> s.contains("taken back")));
        List<SimulatedOutput.Heard> heard = rig.heard(accepted, Long.MAX_VALUE);
        assertTrue("both old and new music were heard", heard.size() > RATE);
        long gapNs = 0;
        int firstNew = -1;
        for (int i = 1; i < heard.size(); i++) {
            long gap = heard.get(i).atNs - heard.get(i - 1).atNs;
            if (gap > gapNs) {
                gapNs = gap;
                firstNew = i;
            }
        }
        assertTrue("contrary metadata withdraws old music before the new deadline",
                firstNew > 0 && gapNs > 200 * MS);
        Long originalDue = rig.dueOfPlace.get(newStart);
        assertNotNull("first new source sample was sent", originalDue);
        double resumeMs = (heard.get(0).atNs - accepted) / 1e6;
        double exposureMs = (heard.get(firstNew - 1).atNs - heard.get(0).atNs) / 1e6;
        double newMissingMs = (heard.get(firstNew).atNs - originalDue) / 1e6;
        System.out.println("differentTitle=" + differentTitle + ": resume=" + resumeMs
                + " ms, old exposure=" + exposureMs + " ms, new attack omitted="
                + newMissingMs + " ms, withdrawal gap=" + gapNs / 1e6 + " ms");
        rig.log.stream().filter(s -> s.contains("Music resumed:") || s.contains("taken back"))
                .forEach(System.out::println);
        assertEquals("old sound exposure including the 260 ms sender tail",
                differentTitle ? 933.088 : 925.088, exposureMs, 1.0);
        assertEquals("retained start", 242.884, resumeMs, 1.0);
        assertTrue("old sound ends promptly after contrary metadata",
                heard.get(firstNew - 1).atNs <= accepted + (differentTitle ? 1186 : 1178) * MS);
        for (int i = firstNew + 1; i < heard.size(); i++) {
            assertTrue("new stream has no further gap",
                    heard.get(i).atNs - heard.get(i - 1).atNs < 50_000L);
        }
        int ramp = JoinRamp.framesAt(RATE) + 10;
        long firstUnbent = heard.get(firstNew + ramp).place() - ramp;
        assertEquals("the new stream is complete beyond its ordinary output ramp",
                newStart, firstUnbent);
        assertEquals("unchanged attack keeps its original deadline", 0, newMissingMs, 0.1);
    }
}
