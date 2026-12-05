package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.Arrays;
import org.junit.Test;

/** Each witness isolates a signature condition instead of relying on an earlier rejection. */
public class MusicJoinGainGuardsTest {
    private static final int RATE = MusicJoinGainFixtures.RATE;

    @Test public void aShortAttackAfterTheHeldFallIsNotAnEntranceRamp() {
        double[] bins = MusicJoinGainTest.analytical(180, 2);
        Arrays.fill(bins, 50, bins.length, -20);
        bins[50] = -44;
        refused(estimate(bins), "new rise shorter than 40 ms");
    }

    @Test public void bothInitialRiseConditionsHaveIndependentWitnesses() {
        double[] bins = MusicJoinGainTest.analytical(180, 2);
        bins[50] = -44;
        bins[51] = -44;
        bins[52] = -40;
        refused(estimate(bins), "new rise does not start at first frame");
        bins[51] = -43.8;
        bins[52] = -43.5;
        refused(estimate(bins), "new rise does not start at first frame");
    }

    @Test public void theHeldReferenceNeedsFourCompleteWindowsBeforeTheTail() {
        short[] pcm = MusicJoinGainFixtures.pcm(MusicJoinGainTest.analytical(180, 2), 1, false);
        int heldFrames = RATE * 300 / 1000;
        MusicJoinGain.Result result = MusicJoinGain.estimate(
                Arrays.copyOfRange(pcm, (RATE - heldFrames) * 2, RATE * 2), heldFrames,
                Arrays.copyOfRange(pcm, RATE * 2, RATE * 2 + RATE * 400 / 1000 * 2), RATE * 400 / 1000,
                2, RATE, RATE * 280 / 1000, true);
        refused(result, "held reference incomplete");
    }

    @Test public void eachSideMustHaveAnAudibleReference() {
        short[] pcm = MusicJoinGainFixtures.pcm(MusicJoinGainTest.analytical(180, 2), 1, false);
        short[] held = Arrays.copyOf(pcm, RATE * 2);
        short[] fresh = Arrays.copyOfRange(pcm, RATE * 2, RATE * 2 + RATE * 400 / 1000 * 2);
        refused(MusicJoinGain.estimate(new short[held.length], RATE, fresh, RATE * 400 / 1000,
                2, RATE, RATE * 280 / 1000, true), "reference too quiet");
        refused(MusicJoinGain.estimate(held, RATE, new short[fresh.length], RATE * 400 / 1000,
                2, RATE, RATE * 280 / 1000, true), "reference too quiet");
    }

    @Test public void theCorrectionReturnsToUnityInsideTheProductionPrefix() {
        double[] bins = MusicJoinGainTest.analytical(180, 2);
        // A dip after the entrance ramp is music, including at the corrected-prefix boundary.
        bins[59] = bins[60] = bins[62] = bins[63] = -20;
        bins[61] = -22;
        bins[64] = -24;
        Arrays.fill(bins, 65, bins.length, -28);
        short[] pcm = MusicJoinGainFixtures.pcm(bins, 1, false);
        int prefix = RATE * 400 / 1000;
        MusicJoinGain.Result fit = MusicJoinGain.estimate(Arrays.copyOf(pcm, RATE * 2), RATE,
                Arrays.copyOfRange(pcm, RATE * 2, (RATE + prefix) * 2), prefix,
                2, RATE, RATE * 280 / 1000, true);
        assertTrue(fit.summary(), fit.applied);
        assertEquals(prefix, fit.freshGain.length);
        assertEquals("no gain step at the corrected/original boundary", 0, fit.freshGain[prefix - 1], 0);
        int rampEnd = (int) Math.round(fit.freshRamp.durationMs * RATE / 1000);
        for (int f = rampEnd; f < prefix; f++) {
            assertEquals("the later dip is untouched", 0, fit.freshGain[f], 0);
            assertEquals(pcm[(RATE + f) * 2], fit.freshPcm[f * 2]);
            assertEquals(pcm[(RATE + f) * 2 + 1], fit.freshPcm[f * 2 + 1]);
        }
        // Include the implicit gain of one on the first unprepared frame.
        double previous = 0;
        for (int f = prefix - 1; f >= prefix - RATE / 20; f--) {
            assertTrue("end of prefix slew", Math.abs(previous - fit.freshGain[f])
                    <= MusicJoinGain.SLEW_DB_PER_SECOND / RATE + 1e-10);
            previous = fit.freshGain[f];
        }
    }

    @Test public void theLastPreparedSampleMeetsTheUnpreparedStreamAtUnity() {
        double[] bins = MusicJoinGainTest.analytical(180, 2);
        bins[66] = bins[67] = bins[68] = -19;
        bins[69] = -24;
        short[] pcm = MusicJoinGainFixtures.pcm(bins, 1, false);
        int prefix = RATE * 400 / 1000;
        MusicJoinGain.Result fit = MusicJoinGain.estimate(Arrays.copyOf(pcm, RATE * 2), RATE,
                Arrays.copyOfRange(pcm, RATE * 2, (RATE + prefix) * 2), prefix,
                2, RATE, RATE * 280 / 1000, true);
        assertTrue(fit.summary(), fit.applied);
        double next = 0;
        for (int f = prefix - 1; f >= prefix - RATE / 50; f--) {
            assertTrue("the boundary includes the first unprepared sample",
                    Math.abs(fit.freshGain[f] - next) <= MusicJoinGain.SLEW_DB_PER_SECOND / RATE + 1e-10);
            next = fit.freshGain[f];
        }
        assertEquals(0, fit.freshGain[prefix - 1], 0);
    }

    private static MusicJoinGain.Result estimate(double[] bins) {
        short[] pcm = MusicJoinGainFixtures.pcm(bins, 1, false);
        return MusicJoinGain.estimate(Arrays.copyOf(pcm, RATE * 2), RATE,
                Arrays.copyOfRange(pcm, RATE * 2, pcm.length), pcm.length / 2 - RATE,
                2, RATE, RATE * 280 / 1000, true);
    }

    private static void refused(MusicJoinGain.Result result, String reason) {
        assertFalse(result.summary(), result.applied);
        assertTrue(result.summary(), result.reason.contains(reason));
        assertNull(result.heldPcm);
        assertNull(result.freshPcm);
    }
}
