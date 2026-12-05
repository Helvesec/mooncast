package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AudioSyncPolicyTest {
    private static final long MS = 1_000_000L;

    @Test public void sixtyMillisecondsIsStillCorrectedGently() {
        assertFalse(AudioSyncPolicy.needsResync(60 * MS));
        assertFalse(AudioSyncPolicy.needsResync(-60 * MS));
    }

    @Test public void beyondSixtyMillisecondsTheOutputIsRealigned() {
        assertTrue(AudioSyncPolicy.needsResync(61 * MS));
        assertTrue(AudioSyncPolicy.needsResync(-61 * MS));
    }

    @Test public void soundAloneIsRealignedOnlyBeyond400Milliseconds() {
        assertEquals(60 * MS, AudioSyncPolicy.resyncAboveNs(false));
        assertEquals(400 * MS, AudioSyncPolicy.resyncAboveNs(true));
        assertFalse(AudioSyncPolicy.needsResync(400 * MS, true));
        assertFalse(AudioSyncPolicy.needsResync(-400 * MS, true));
        assertTrue(AudioSyncPolicy.needsResync(401 * MS, true));
        assertTrue(AudioSyncPolicy.needsResync(-401 * MS, true));
        assertTrue(AudioSyncPolicy.needsResync(61 * MS, false));
    }

    @Test public void lateSoundPlaysFaster() {
        assertEquals(1.005, AudioSyncPolicy.speedFor(6 * MS, 1.0), 0);
    }

    @Test public void earlySoundPlaysSlower() {
        assertEquals(0.995, AudioSyncPolicy.speedFor(-6 * MS, 1.0), 0);
    }

    @Test public void aSmallErrorIsLeftAlone() {
        assertEquals(1.0, AudioSyncPolicy.speedFor(4 * MS, 1.0), 0);
        assertEquals(1.0, AudioSyncPolicy.speedFor(-4 * MS, 1.0), 0);
    }

    @Test public void aCorrectionUnderWayContinuesUntilTheErrorIsGone() {
        assertEquals(1.005, AudioSyncPolicy.speedFor(3 * MS, 1.005), 0);
        assertEquals(0.995, AudioSyncPolicy.speedFor(-3 * MS, 0.995), 0);
        assertEquals(1.0, AudioSyncPolicy.speedFor(MS / 2, 1.005), 0);
        assertEquals(1.0, AudioSyncPolicy.speedFor(-MS / 2, 0.995), 0);
    }

    @Test public void aCorrectionThatOvershotStops() {
        assertEquals(1.0, AudioSyncPolicy.speedFor(-3 * MS, 1.005), 0);
        assertEquals(1.0, AudioSyncPolicy.speedFor(3 * MS, 0.995), 0);
    }

    @Test public void earlySoundIsPrecededBySilenceOfTheSameDuration() {
        // Heard 30 ms before it is due, at 44.1 kHz: 1323 frames of silence first.
        assertEquals(1323, AudioSyncPolicy.framesToRealign(-30 * MS, 44100));
    }

    @Test public void lateSoundLosesAsManyFramesAsItIsLate() {
        assertEquals(-4800, AudioSyncPolicy.framesToRealign(100 * MS, 48000));
    }

    @Test public void soundOnTimeNeedsNothing() {
        assertEquals(0, AudioSyncPolicy.framesToRealign(0, 48000));
    }
}
