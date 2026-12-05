package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;

public final class AudioOutputPositionTest {
    private final Output output = new Output();
    private long now = 1_000_000_000L;
    private boolean interrupted;
    private final AudioOutputFeed feed = new AudioOutputFeed(output, new AudioOutputTimeline(1000),
            new AudioSteering(1000), new AudioIncidents(new PlaybackStats(false),
            ReceiverLog.NONE, 1000, 10), ReceiverLog.NONE, () -> now, () -> interrupted, 2, 1000, 2);

    @Test public void writingAndNetworkTimeDoNotMoveThePositionBeforeOutputPlays() throws Exception {
        feed.writeSound(new short[20], 0, 20, false, 500);
        feed.observePosition();
        assertNull(feed.position().snapshot());
        now += 20_000_000_000L;
        feed.observePosition();
        assertNull(feed.position().snapshot());
        output.report(4, now + 500);
        feed.observePosition();
        assertNull("a future presentation has not happened yet", feed.position().snapshot());
        output.report(4, now - 500);
        feed.observePosition();
        assertNotNull(feed.position().snapshot());
        assertEquals(1000, feed.position().snapshot().sampleRate);
        assertEquals(504, feed.position().snapshot().samplePosition);
        assertEquals(now - 500, feed.position().snapshot().atNanoTime);
    }

    @Test public void partialWritesAndBendsKeepThePositionOfEveryAcceptedFrame() throws Exception {
        output.maximum = 2;
        feed.writeSound(new short[24], 4, 20, false, 900);
        output.report(9, now);
        feed.observePosition();
        assertNotNull(feed.position().snapshot());
        assertEquals(909, feed.position().snapshot().samplePosition);
        assertEquals(10, output.written);
        output.report(11, now);
        feed.observePosition();
        assertNotNull(feed.position().snapshot());
        assertEquals(909, feed.position().snapshot().samplePosition);
    }

    @Test public void injectedSilenceDoesNotAdvanceAndSourceJumpsKeepTheirOwnPositions() throws Exception {
        feed.writeSilence(10);
        feed.writeSound(new short[20], 0, 20, false, 100);
        feed.writeSilence(10);
        feed.writeSound(new short[20], 0, 20, false, 900);
        output.report(5, now);
        feed.observePosition();
        assertNull(feed.position().snapshot());
        output.report(15, now);
        feed.observePosition();
        assertEquals(105, feed.position().snapshot().samplePosition);
        output.report(25, now);
        feed.observePosition();
        assertEquals(105, feed.position().snapshot().samplePosition);
        output.report(35, now);
        feed.observePosition();
        assertEquals(905, feed.position().snapshot().samplePosition);
    }

    @Test public void discardAndReplacementForgetOldOutputAndRetainTheUnwrittenSourceSuffix()
            throws Exception {
        feed.writeSound(new short[20], 0, 20, false, 100);
        output.report(5, now);
        feed.observePosition();
        Object generation = feed.position().snapshot().generation;
        feed.discard();
        assertNull(feed.position().snapshot());
        output.maximum = 4;
        output.loseAfter = 4;
        feed.writeSound(new short[20], 0, 20, false, 900);
        assertEquals(1, output.reopened);
        output.report(3, now);
        feed.observePosition();
        assertEquals(907, feed.position().snapshot().samplePosition);
        assertNotSame(generation, feed.position().snapshot().generation);
    }

    @Test public void anOutputWithoutTimestampsUsesOnlyItsMeasuredPlaybackHead() throws Exception {
        output.timestamps = false;
        feed.writeSound(new short[20], 0, 20, false, 100);
        feed.observePosition();
        assertNull(feed.position().snapshot());
        output.consumed = 3;
        feed.observePosition();
        assertNotNull(feed.position().snapshot());
        assertEquals(103, feed.position().snapshot().samplePosition);
        output.timestamps = true;
        output.report(2, now - 1);
        feed.observePosition();
        assertEquals("a late hardware report cannot undo the playback head", 103,
                feed.position().snapshot().samplePosition);
        output.timestamps = false;
        now += 90_000_000_000L;
        feed.observePosition();
        assertNotNull(feed.position().snapshot());
        assertEquals(103, feed.position().snapshot().samplePosition);
        output.consumed = 100;
        feed.observePosition();
        assertEquals("a known hardware clock is not replaced by buffer consumption", 103,
                feed.position().snapshot().samplePosition);
        output.timestamps = true;
        output.report(10, now);
        feed.observePosition();
        assertEquals(110, feed.position().snapshot().samplePosition);
    }

    @Test public void aMissingHardwareReportDoesNotJumpForwardToTheBufferConsumption()
            throws Exception {
        feed.writeSound(new short[20], 0, 20, false, 100);
        output.consumed = 9;
        output.report(3, now);
        feed.observePosition();
        assertNotNull(feed.position().snapshot());
        assertEquals(103, feed.position().snapshot().samplePosition);
        output.timestamps = false;
        feed.observePosition();
        assertEquals(103, feed.position().snapshot().samplePosition);
        output.timestamps = true;
        output.report(6, now);
        feed.observePosition();
        assertEquals(106, feed.position().snapshot().samplePosition);
    }

    private static final class Output implements PcmOutput {
        int maximum = Integer.MAX_VALUE;
        long written;
        long consumed;
        long frame;
        long at;
        long loseAfter = -1;
        int reopened;
        boolean timestamps = true;
        void report(long frame, long at) { this.frame = frame; this.at = at; }
        @Override public int write(short[] samples, int offset, int count) {
            if (loseAfter >= 0 && written >= loseAfter) { loseAfter = -1; return LOST; }
            int take = Math.min(count, maximum);
            written += take / 2;
            return take;
        }
        @Override public void reopen() { reopened++; discard(); }
        @Override public long consumedFrames() { return consumed; }
        @Override public boolean presentation(Presentation into) {
            into.frame = frame;
            into.nanoTime = at;
            return timestamps;
        }
        @Override public boolean setSpeed(double speed) { return true; }
        @Override public void setGain(float gain) {}
        @Override public void discard() { written = consumed = frame = 0; }
        @Override public int underruns() { return 0; }
        @Override public void release() {}
    }
}
