package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import tv.mooncast.receiver.airplay.ReceiverLog;

/** A stale platform timestamp cannot become the first latency of a new output generation. */
@RunWith(Parameterized.class)
public class AudioOutputGenerationTest {
    private static final long MS = 1_000_000L;
    private static final int RATE = 44_100;
    private static final long RESET = 90_000 * MS;

    @Parameterized.Parameters(name = "output replaced={0}")
    public static Object[][] cases() { return new Object[][] {{false}, {true}}; }

    private final boolean replaced;

    public AudioOutputGenerationTest(boolean replaced) { this.replaced = replaced; }

    @Test public void aReportFromBeforeTheResetCannotPoisonTheNextStart() throws Exception {
        long[] now = {RESET};
        AudioOutputTimeline timeline = new AudioOutputTimeline(RATE);
        timeline.onReport(RATE, RESET - 10 * MS, RATE + RATE * 80 / 1000,
                2 * RATE, RESET - 10 * MS);
        ReportOutput output = new ReportOutput();
        AudioOutputFeed feed = new AudioOutputFeed(output, timeline, new AudioSteering(RATE),
                new AudioIncidents(new PlaybackStats(false), ReceiverLog.NONE, RATE, 352),
                ReceiverLog.NONE, () -> now[0], () -> false, 2, RATE, JoinRamp.framesAt(RATE));
        if (replaced) output.loseNextWrite = true;
        else feed.discard();
        feed.writeSilence(500);
        assertEquals(replaced ? 1 : 0, output.reopens);
        now[0] = RESET + 2 * MS;
        output.presented = 100;
        output.presentedNs = RESET - MS;
        output.consumed = 300;
        feed.readReport(now[0]);
        // The small frame count also fits the new output, so checking frame <= written alone
        // would accept this timestamp and mistake 68 in-flight samples for a 1.54 ms latency.
        assertEquals("the preceding generation is ignored", 80 * MS, timeline.latencyNs());
        assertEquals("its timestamp does not become the next inherited estimate", 80 * MS,
                feed.measuredLatencyNs());
        assertFalse("old frames do not anchor this generation",
                feed.toldByReport(output.consumed, now[0]));

        feed.writeSilence(4000);
        output.presentedNs = now[0];
        output.consumed = output.presented + RATE * 60 / 1000;
        feed.readReport(now[0]);
        assertEquals("the fresh report continues the smoothed estimate", 75 * MS,
                timeline.latencyNs());
        assertEquals(75 * MS, feed.measuredLatencyNs());
        assertTrue(feed.toldByReport(output.consumed, now[0]));
    }

    private static final class ReportOutput implements PcmOutput {
        boolean loseNextWrite;
        int reopens;
        long consumed;
        long presented;
        long presentedNs;

        @Override public int write(short[] samples, int offset, int count) {
            if (loseNextWrite) {
                loseNextWrite = false;
                return LOST;
            }
            return count;
        }
        @Override public void reopen() { reopens++; consumed = 0; }
        @Override public long consumedFrames() { return consumed; }
        @Override public boolean presentation(Presentation into) {
            if (presented <= 0) return false;
            into.frame = presented;
            into.nanoTime = presentedNs;
            return true;
        }
        @Override public boolean setSpeed(double factor) { return true; }
        @Override public void setGain(float gain) {}
        @Override public void discard() { consumed = 0; }
        @Override public int underruns() { return 0; }
        @Override public void release() {}
    }
}
