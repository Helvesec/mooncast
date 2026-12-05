package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;

/** Refusing speed does not turn an otherwise tolerated drift into a gap or a cut. */
@RunWith(Parameterized.class)
public class FixedSpeedPlaybackTest {
    private static final long MS = SimulatedOutput.MS;
    private static final int RATE = SimulatedOutput.RATE;
    private static final int FRAME = 352;

    @Parameterized.Parameters(name = "error={0}ms, pictures={1}, held start={2}, late report={3}")
    public static Object[][] cases() {
        return new Object[][] {
                {-59, false, false, false}, {-14, false, false, false},
                {14, false, false, false}, {59, false, false, false},
                {-59, true, false, false}, {-14, true, false, false},
                {14, true, false, false}, {59, true, false, false},
                {14, false, true, false}, {59, false, true, false}, {-8, false, true, false},
                {14, false, true, true}, {59, false, true, true}};
    }

    private final int errorMs;
    private final boolean pictures;
    private final boolean heldStart;
    private final boolean lateReport;

    public FixedSpeedPlaybackTest(int errorMs, boolean pictures, boolean heldStart,
            boolean lateReport) {
        this.errorMs = errorMs;
        this.pictures = pictures;
        this.heldStart = heldStart;
        this.lateReport = lateReport;
    }

    @Test public void aRefusedSpeedKeepsEverySampleWithinTheUsualTolerance() throws Exception {
        SimulatedOutput.Clock time = new SimulatedOutput.Clock();
        SimulatedOutput output = new SimulatedOutput(time);
        output.refusesSpeed = true;
        SenderClock clock = new SenderClock();
        clock.onExchange(time.now, time.now, time.now, time.now);
        PlaybackDelay delay = new PlaybackDelay();
        if (pictures) delay.picturesOpened();
        PlaybackStats stats = new PlaybackStats(false);
        AudioFormat format = new AudioFormat(AudioFormat.Codec.PCM, RATE, 2, FRAME);
        AudioPlayback playback = new AudioPlayback(format, clock, delay, stats,
                ReceiverLog.NONE, new PcmDecoder(), output, () -> time.now, () -> false);
        for (int i = 0; i < 20; i++) {
            playback.idle();
            time.now += 10 * MS;
            output.advance();
        }
        if (heldStart) {
            playback.discard();
            if (lateReport) output.reportsFromNs = time.now + 2_000 * MS;
            else output.latencyNs = (80 + errorMs) * MS;
        }
        long first = time.now + 100 * MS;
        int all = RATE * 6 / FRAME;
        int changed = lateReport ? RATE / 2 / FRAME : RATE * 3 / FRAME;
        int held = heldStart ? RATE * 16 / 10 / FRAME : 0;
        for (int i = 0; i < all; i++) {
            long place = (long) i * FRAME;
            long due = first + place * 1_000_000_000L / RATE;
            if ((!heldStart || lateReport) && i >= changed) due -= errorMs * MS;
            if (i < held) {
                short[] samples = new short[FRAME * 2];
                for (int at = 0; at < FRAME; at++) {
                    samples[2 * at] = SimulatedOutput.left(place + at);
                    samples[2 * at + 1] = SimulatedOutput.right(place + at);
                }
                playback.play(new SoundPiece(place, FRAME, samples, due, Long.MIN_VALUE)
                        .heldAt(place, due));
            } else {
                playback.play(SimulatedOutput.music(place, FRAME), place, due,
                        due - 1_750 * MS, true);
            }
        }
        time.now += 500 * MS;
        output.advance();
        assertEquals("the correction was attempted and refused", 1, output.refusedSpeeds);
        assertEquals("every sample is kept", (long) all * FRAME, output.heard.size());
        for (int i = JoinRamp.framesAt(RATE) + 1; i < output.heard.size(); i++) {
            assertEquals("sample " + i, output.heard.get(i - 1).place() + 1,
                    output.heard.get(i).place());
        }
        SimulatedOutput.Heard last = output.heard.get(output.heard.size() - 1);
        long lastDue = first + last.place() * 1_000_000_000L / RATE
                - (heldStart && !lateReport ? 0 : errorMs * MS);
        assertEquals("the tolerated error remains instead of cutting the music",
                errorMs * MS, last.atNs - lastDue, MS);
        String report = stats.report(0);
        for (String field : new String[] {"realigned", "cut_ms", "added_ms"}) {
            int from = report.indexOf(field + "=") + field.length() + 1;
            assertEquals(report, 0, Long.parseLong(report.substring(from, report.indexOf(' ', from))));
        }
    }
}
