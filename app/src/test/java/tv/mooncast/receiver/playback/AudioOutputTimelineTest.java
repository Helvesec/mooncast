package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AudioOutputTimelineTest {
    private static final long MS = 1_000_000L;
    private static final long NOW = 90_000 * MS;

    @Test public void beforeAnyReportTheLatencyIsAssumed() {
        AudioOutputTimeline timeline = new AudioOutputTimeline(48000);
        assertFalse(timeline.latencyMeasured());
        // Nothing buffered: the sample leaves after the assumed 60 ms.
        assertEquals(NOW + 60 * MS, timeline.presentationNs(0, 0, NOW));
    }

    @Test public void beforeAnyReportBufferedFramesAddTheirDuration() {
        AudioOutputTimeline timeline = new AudioOutputTimeline(48000);
        // 4800 frames written, 2400 taken by the output: 50 ms wait in the buffer.
        assertEquals(NOW + 110 * MS, timeline.presentationNs(4800, 2400, NOW));
    }

    @Test public void aReportAnchorsThePrediction() {
        AudioOutputTimeline timeline = new AudioOutputTimeline(48000);
        // Frame 48000 was heard 10 ms ago; the output has taken 51840 frames so far.
        timeline.onReport(48000, NOW - 10 * MS, 51840, 57600, NOW);
        // Frame 57600 is 9600 frames, 200 ms, after the reported one.
        assertEquals(NOW + 190 * MS, timeline.presentationNs(57600, 51840, NOW));
    }

    @Test public void thePredictionIsToldByAReportOnlyWhileItHoldsAndFramesWait() {
        AudioOutputTimeline timeline = new AudioOutputTimeline(48000);
        assertFalse(timeline.toldByReport(4800, 2400, NOW));
        timeline.onReport(48000, NOW - 10 * MS, 51840, 57600, NOW);
        assertTrue(timeline.toldByReport(57600, 51840, NOW));
        // The buffer ran dry: the latency decides.
        assertFalse(timeline.toldByReport(57600, 57600, NOW));
        // Three seconds on, the report is too old.
        assertTrue(timeline.toldByReport(57600, 51840, NOW + 2_990 * MS));
        assertFalse(timeline.toldByReport(57600, 51840, NOW + 2_991 * MS));
        timeline.onFlush();
        assertFalse(timeline.toldByReport(4800, 2400, NOW));
    }

    @Test public void aReportMeasuresTheLatencyOfTheOutput() {
        AudioOutputTimeline timeline = new AudioOutputTimeline(48000);
        // Heard so far: 48000 + 480 (10 ms). Taken: 51840. In flight: 3360 frames = 70 ms.
        timeline.onReport(48000, NOW - 10 * MS, 51840, 57600, NOW);
        assertTrue(timeline.latencyMeasured());
        assertEquals(70 * MS, timeline.latencyNs());
    }

    @Test public void laterMeasurementsMoveTheLatencyGradually() {
        AudioOutputTimeline timeline = new AudioOutputTimeline(48000);
        timeline.onReport(48000, NOW, 51360, 52800, NOW);
        assertEquals(70 * MS, timeline.latencyNs());
        // One second later the same computation gives 90 ms: a quarter of the way is taken.
        timeline.onReport(96000, NOW + 1000 * MS, 100320, 101000, NOW + 1000 * MS);
        assertEquals(75 * MS, timeline.latencyNs());
    }

    @Test public void anOutputEmptyingItsPipelineDoesNotShortenTheLatency() {
        AudioOutputTimeline timeline = new AudioOutputTimeline(48000);
        timeline.onReport(48000, NOW, 51360, 52800, NOW);
        // Everything written was taken; only 480 frames (10 ms) are still on their way.
        timeline.onReport(52320, NOW + 100 * MS, 52800, 52800, NOW + 100 * MS);
        assertEquals(70 * MS, timeline.latencyNs());
    }

    @Test public void anOutputThatRanDryPresentsAfterItsLatencyNotInThePast() {
        AudioOutputTimeline timeline = new AudioOutputTimeline(48000);
        timeline.onReport(48000, NOW, 51360, 52800, NOW);
        // Half a second later everything written (52800 frames) has been taken and heard.
        long later = NOW + 500 * MS;
        assertEquals(later + 70 * MS, timeline.presentationNs(52800, 52800, later));
    }

    @Test public void aStaleReportIsNotUsed() {
        AudioOutputTimeline timeline = new AudioOutputTimeline(48000);
        timeline.onReport(48000, NOW, 51360, 52800, NOW);
        long later = NOW + 4_000 * MS;
        // 4800 frames are still in the buffer: 100 ms, then the 70 ms measured.
        assertEquals(later + 170 * MS, timeline.presentationNs(100_000, 95_200, later));
    }

    @Test public void aFlushVoidsTheReportButKeepsTheLatency() {
        AudioOutputTimeline timeline = new AudioOutputTimeline(48000);
        timeline.onReport(48000, NOW, 51360, 52800, NOW);
        timeline.onFlush();
        assertEquals(NOW + 70 * MS, timeline.presentationNs(0, 0, NOW));
    }

    @Test public void aFasterOutputPresentsBufferedFramesSooner() {
        AudioOutputTimeline timeline = new AudioOutputTimeline(48000);
        timeline.onReport(0, NOW, 0, 4800, NOW);
        timeline.setSpeed(2.0);
        assertEquals(NOW + 50 * MS, timeline.presentationNs(4800, 0, NOW));
    }
}
