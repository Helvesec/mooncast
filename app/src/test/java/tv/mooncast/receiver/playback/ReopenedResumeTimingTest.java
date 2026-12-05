package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import tv.mooncast.receiver.airplay.MusicCommand;

/** A delayed SETUP or state must not turn a closed-stream resume into a mid-song gap. */
@RunWith(Parameterized.class)
public class ReopenedResumeTimingTest {
    private static final long MS = PausedMusicRig.MS;
    private static final int RATE = PausedMusicRig.RATE;

    @Parameterized.Parameters(name = "pause={0}, setup={1}, place={2}, caps={3}, jump={4}ms")
    public static List<Object[]> scenarios() {
        List<Object[]> cases = new ArrayList<>();
        for (int setup : new int[] {38, 500, 1000, 1500}) {
            for (int place : new int[] {1040, 1120}) {
                for (int state : new int[] {place + 26, 2100}) {
                    cases.add(new Object[] {335, setup, place, state, 0});
                }
            }
        }
        for (int setup : new int[] {38, 1500}) {
            for (int jump : new int[] {-60, 260, 830}) {
                cases.add(new Object[] {335, setup, 1040, 2100, jump});
            }
            for (int state : new int[] {1146, 2100}) {
                cases.add(new Object[] {15, setup, 1120, state, 0});
            }
        }
        return cases;
    }

    private final int pauseMs, setupMs, placeMs, stateMs, jumpMs;

    public ReopenedResumeTimingTest(int pauseMs, int setupMs, int placeMs, int stateMs,
            int jumpMs) {
        this.pauseMs = pauseMs;
        this.setupMs = setupMs;
        this.placeMs = placeMs;
        this.stateMs = stateMs;
        this.jumpMs = jumpMs;
    }

    @Test public void heldMusicEndsAtTheFirstNewMusicWithoutAGap() throws Exception {
        PausedMusicRig rig = new PausedMusicRig();
        rig.playFor(4000, true);
        rig.ordered(MusicCommand.PAUSE);
        rig.appPauses();
        rig.in(pauseMs, () -> rig.caps(false));
        rig.in(pauseMs + 24, () -> rig.caps(true));
        rig.in(pauseMs + (pauseMs == 15 ? 7000 : placeMs == 1040 ? 2010 : 2090),
                rig::closeStream);
        rig.run(placeMs == 1040 ? 5000 : 30000);
        List<SimulatedOutput.Heard> before = rig.heard();
        long last = before.get(before.size() - 1).place();
        long accepted = rig.time.now;
        rig.ordered(MusicCommand.PLAY);
        rig.place += jumpMs * RATE / 1000;
        rig.firstPacketDelayMs = 56;
        rig.in(setupMs, () -> {
            rig.openStream(3_000_000_000L, true);
            rig.sink.onAudioFlush();
            assertFalse("SETUP does not invent a pause", rig.renderer.trackPaused());
            rig.in(placeMs, rig::tellPlace);
            rig.in(placeMs + (placeMs == 1040 ? 8 : 22), () -> rig.title("A"));
            rig.in(stateMs, () -> rig.caps(true));
        });
        rig.run(6500);
        List<SimulatedOutput.Heard> after = rig.heard(accepted, Long.MAX_VALUE);
        assertTrue("sound: " + rig.log, after.size() > RATE);
        long latency = (after.get(0).atNs - accepted) / MS;
        int bend = JoinRamp.framesAt(RATE) + 10;
        long missing = after.get(bend).place() - bend - last - 1;
        long gap = 0;
        int join = -1;
        long skipped = after.get(after.size() - 1).place() - after.get(bend).place()
                - (after.size() - 1 - bend);
        System.out.println("pause=" + pauseMs + ", setup=" + setupMs + ", place=" + placeMs
                + ", caps=" + stateMs + ", jump=" + jumpMs + ": resume=" + latency
                + " ms, initial missing=" + missing + " samples, skipped=" + skipped);
        for (int i = bend + 1; i < after.size(); i++) {
            SimulatedOutput.Heard previous = after.get(i - 1), next = after.get(i);
            gap = Math.max(gap, next.atNs - previous.atNs);
            if (next.place() == previous.place() + 1) continue;
            if (join < 0) join = i;
            assertTrue("only a sender jump bends the join: " + rig.log,
                    jumpMs > 0 && i < join + bend);
        }
        System.out.println("longest gap=" + gap / 1e6 + " ms");
        assertTrue("resume " + latency + " ms: " + rig.log,
                latency >= setupMs && latency < setupMs + pauseMs + 240);
        assertEquals("nothing skipped at resume: " + rig.log, 0, missing);
        assertEquals("only the sender's forward jump is skipped", Math.max(0, jumpMs) * RATE / 1000,
                skipped);
        assertTrue("join gap " + gap / 1e6 + " ms: " + rig.log, gap < 3 * MS);
    }
}
