package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import tv.mooncast.receiver.airplay.MusicCommand;

/** A compatible reopened stream can start before its cold output reports a timestamp. */
@RunWith(Parameterized.class)
public class ReopenedOutputLatencyTest {
    private static final long MS = PausedMusicRig.MS;
    private static final int RATE = PausedMusicRig.RATE;

    @Parameterized.Parameters(name = "output latency={0} ns")
    public static Object[][] cases() {
        return new Object[][] {{77 * MS}, {83_600_000L}, {84 * MS}};
    }

    private final long latencyNs;

    public ReopenedOutputLatencyTest(long latencyNs) { this.latencyNs = latencyNs; }

    @Test public void heldAndNewMusicUseThePrecedingMeasuredOutputLatency() throws Exception {
        PausedMusicRig rig = new PausedMusicRig();
        rig.in(1, () -> rig.outputs.get(0).latencyNs = latencyNs);
        rig.playFor(4000, true);
        rig.ordered(MusicCommand.PAUSE);
        // The sender sends 260 ms after accepting pause and says paused at 335 ms.
        rig.in(260, rig::appPauses);
        rig.in(335, () -> rig.caps(false));
        rig.in(359, () -> rig.caps(true));
        rig.in(2345, rig::closeStream);
        rig.run(5000);
        long nextMusic = rig.place;
        long accepted = rig.time.now;
        rig.ordered(MusicCommand.PLAY);
        rig.firstPacketDelayMs = 56;
        rig.notesDues();
        rig.in(33, () -> {
            rig.openStream(3_000_000_000L, true);
            rig.sink.onAudioFlush();
            rig.in(1, () -> rig.outputs.get(1).latencyNs = latencyNs);
            rig.in(1055, rig::tellPlace);
            rig.in(1063, () -> rig.title("A"));
            rig.in(1063, () -> rig.caps(true));
        });
        rig.run(4000);
        List<SimulatedOutput.Heard> heard = rig.heard(accepted, Long.MAX_VALUE);
        assertTrue("held music is heard before new music is due: " + rig.log,
                heard.get(0).atNs < accepted + 400 * MS);
        Long due = rig.dueOfPlace.get(nextMusic);
        assertNotNull("first new sample is sent", due);
        SimulatedOutput.Heard firstNew = null;
        for (SimulatedOutput.Heard sample : heard) {
            if (sample.place() == nextMusic) { firstNew = sample; break; }
        }
        assertNotNull("first new sample is heard", firstNew);
        assertEquals("the cold output adds no unknown 17-24 ms delay", (long) due,
                firstNew.atNs, MS);
        System.out.println("cold latency=" + latencyNs / 1e6 + " ms, resume="
                + (heard.get(0).atNs - accepted) / 1e6 + " ms, new error="
                + (firstNew.atNs - due) / 1e6 + " ms");
    }
}
