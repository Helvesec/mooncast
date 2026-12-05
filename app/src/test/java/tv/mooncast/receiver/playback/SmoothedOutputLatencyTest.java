package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;

/** A flush invalidates frame coordinates, not the estimate learned from many reports. */
public class SmoothedOutputLatencyTest {
    private static final long MS = 1_000_000L;
    private static final long NOW = 90_000 * MS;

    @Test public void flushingKeepsTheSmoothedEstimateForTheEmptyOutput() {
        AudioOutputTimeline timeline = warmed();
        assertEquals(85 * MS, timeline.latencyNs());
        timeline.onFlush();
        assertEquals("the empty output still uses the smoothed latency", NOW + 85 * MS,
                timeline.presentationNs(0, 0, NOW));
        assertTrue("flushing does not erase the fact that latency was measured",
                timeline.latencyMeasured());
    }

    @Test public void aFreshGenerationContinuesToSmoothItsNoisyFirstReport() {
        AudioOutputTimeline timeline = warmed();
        timeline.onFlush();
        report(timeline, 60, 2);
        assertEquals("a report has quarter weight even after a flush", 78_750_000L,
                timeline.latencyNs());
    }

    @Test public void theEstimateExportedForAnotherStreamIsSmoothedToo() {
        AudioOutputTimeline timeline = warmed();
        AudioOutputFeed feed = feed(timeline);
        assertEquals("HeldOver receives the current smoothed estimate", 85 * MS,
                feed.measuredLatencyNs());
        feed.discard();
        assertEquals(85 * MS, feed.measuredLatencyNs());
    }

    @Test public void aFlushCannotRestoreAnOldOutlierAndRaiseTheCommonPictureDelay() {
        AudioOutputTimeline timeline = new AudioOutputTimeline(1000);
        report(timeline, 180, 0);
        for (int i = 1; i <= 16; i++) report(timeline, 80, i);
        AudioOutputFeed feed = feed(timeline);
        assertTrue(timeline.latencyNs() >= 80 * MS && timeline.latencyNs() < 82 * MS);
        PlaybackDelay delay = new PlaybackDelay();
        delay.picturesOpened();
        SoundDelayNeed need = new SoundDelayNeed(delay,
                new SpareRoom(delay, PlaybackDelay.Medium.SOUND), ReceiverLog.NONE,
                () -> NOW, 10 * MS);
        for (int i = 0; i < 4; i++) need.arrived(NOW + i * 10 * MS, -150 * MS);
        need.look(feed.latencyMeasured(), feed.latencyNs());
        assertEquals(0, delay.currentNs());
        feed.discard();
        need.look(feed.latencyMeasured(), feed.latencyNs());
        assertEquals("audio and pictures must not move because old coordinates were flushed",
                0, delay.currentNs());
    }

    private static AudioOutputTimeline warmed() {
        AudioOutputTimeline timeline = new AudioOutputTimeline(1000);
        report(timeline, 80, 0);
        report(timeline, 100, 1);
        return timeline;
    }

    private static void report(AudioOutputTimeline timeline, int latencyMs, int step) {
        long presented = (step + 1) * 1000L;
        long at = NOW + step * 1000 * MS;
        timeline.onReport(presented, at, presented + latencyMs, presented + 1000, at);
    }

    private static AudioOutputFeed feed(AudioOutputTimeline timeline) {
        PcmOutput fixed = new PcmOutput() {
            @Override public int write(short[] samples, int offset, int count) { return count; }
            @Override public void reopen() {}
            @Override public long consumedFrames() { return 0; }
            @Override public boolean presentation(Presentation into) { return false; }
            @Override public boolean setSpeed(double factor) { return false; }
            @Override public void setGain(float gain) {}
            @Override public void discard() {}
            @Override public int underruns() { return 0; }
            @Override public void release() {}
        };
        return new AudioOutputFeed(fixed, timeline, new AudioSteering(1000),
                new AudioIncidents(new PlaybackStats(false), ReceiverLog.NONE, 1000, 10),
                ReceiverLog.NONE, () -> NOW, () -> false, 2, 1000, JoinRamp.framesAt(1000));
    }
}
