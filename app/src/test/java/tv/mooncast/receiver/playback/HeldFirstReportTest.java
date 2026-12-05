package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;

/** A restarted output's measured advance does not insert silence into held music. */
@RunWith(Parameterized.class)
public class HeldFirstReportTest {
    private static final long MS = SimulatedOutput.MS;
    private static final int RATE = SimulatedOutput.RATE;
    private static final int FRAME = 352;

    @Parameterized.Parameters(name = "advance={0} ms, fixed speed={1}")
    public static Object[][] cases() {
        return new Object[][] {{12, false}, {13, false}, {18, false}, {24, false}, {24, true}};
    }

    private final int advanceMs;
    private final boolean fixed;

    public HeldFirstReportTest(int advanceMs, boolean fixed) {
        this.advanceMs = advanceMs;
        this.fixed = fixed;
    }

    @Test public void aFirstReportAdvanceIsCaughtUpWithoutWrittenSilence() throws Exception {
        SimulatedOutput.Clock time = new SimulatedOutput.Clock();
        SimulatedOutput output = new SimulatedOutput(time);
        output.refusesSpeed = fixed;
        SenderClock clock = new SenderClock();
        clock.onExchange(time.now, time.now, time.now, time.now);
        PlaybackStats stats = new PlaybackStats(false);
        AudioPlayback playback = new AudioPlayback(
                new AudioFormat(AudioFormat.Codec.PCM, RATE, 2, FRAME), clock,
                new PlaybackDelay(), stats, ReceiverLog.NONE, new PcmDecoder(), output,
                () -> time.now, () -> false);
        for (int i = 0; i < 20; i++) {
            playback.idle();
            time.now += 10 * MS;
            output.advance();
        }
        playback.discard();
        output.latencyNs = (80 - advanceMs) * MS;
        long first = time.now + 100 * MS;
        int all = RATE * 8 / FRAME;
        int held = RATE * 16 / 10 / FRAME;
        for (int i = 0; i < all; i++) {
            long place = (long) i * FRAME;
            long due = first + place * 1_000_000_000L / RATE;
            if (i < held) {
                short[] samples = new short[FRAME * 2];
                for (int j = 0; j < FRAME; j++) {
                    samples[2 * j] = SimulatedOutput.left(place + j);
                    samples[2 * j + 1] = SimulatedOutput.right(place + j);
                }
                playback.play(new SoundPiece(place, FRAME, samples, due, Long.MIN_VALUE)
                        .heldAt(place, due));
            } else {
                playback.play(SimulatedOutput.music(place, FRAME), place, due,
                        due - 1750 * MS, true);
            }
        }
        time.now += 500 * MS;
        output.advance();
        String report = stats.report(0);
        assertTrue(report, report.contains(" cut_ms=0 "));
        if (fixed) {
            assertEquals(1, output.refusedSpeeds);
            assertTrue("only held sound outside its ordinary first-report tolerance is placed",
                    report.contains(" added_ms=" + advanceMs + " "));
            assertTrue(report, report.contains(" realigned=1 "));
        } else {
            assertEquals("no source sample is left out", (long) all * FRAME, output.heard.size());
            assertTrue(report, report.contains(" added_ms=0 "));
            assertTrue(report, report.contains(" realigned=0 "));
            long gap = 0;
            int widest = 0;
            for (int i = JoinRamp.framesAt(RATE) + 1; i < output.heard.size(); i++) {
                assertEquals(output.heard.get(i - 1).place() + 1, output.heard.get(i).place());
                long interval = output.heard.get(i).atNs - output.heard.get(i - 1).atNs;
                if (interval > gap) { gap = interval; widest = i; }
            }
            System.out.println("advance=" + advanceMs + " ms, largest interval=" + gap
                    + " ns at sample " + widest + ", stats " + report);
            // The simulator carries fractional frame counts between mixer bursts but starts
            // each burst's timestamps afresh: its boundary can span up to two sample periods.
            long twoSamples = (long) Math.ceil(2e9 / (RATE * AudioSyncPolicy.SLOW_SPEED));
            assertTrue("no gap beyond simulator sample quantization: " + gap, gap <= twoSamples);
        }
        SimulatedOutput.Heard last = output.heard.get(output.heard.size() - 1);
        long due = first + last.place() * 1_000_000_000L / RATE;
        // Correction is sampled once a second: slowing may cross zero between two looks.
        // Once normal speed returns, the existing 5 ms deadband deliberately keeps it there.
        long limit = fixed ? MS : AudioSyncPolicy.CORRECT_ABOVE_NS;
        System.out.println("advance=" + advanceMs + " ms, fixed=" + fixed
                + ", final error=" + (last.atNs - due) / 1e6 + " ms");
        assertTrue("within the existing speed deadband: " + (last.atNs - due),
                Math.abs(last.atNs - due) <= limit);
    }
}
