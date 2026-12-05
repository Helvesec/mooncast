package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;
import org.junit.Test;

public class MusicJoinReferenceTest {
    @Test public void plateauConfirmationCannotExtendNewGainBeyond240Milliseconds() {
        for (int kind = 0; kind < 4; kind++) {
            short[] pcm = MusicJoinMeasuredFixtures.pcm(MusicJoinMeasuredFixtures.ORDERED[4], kind);
            for (int tail = 249; tail <= 269; tail++) {
                MusicJoinGain.Result fit = MusicJoinMeasuredFixtures.estimate(pcm, tail);
                assertTrue(fit.summary(), fit.applied);
                assertTrue(fit.summary(), fit.freshRamp.durationMs <= 240);
                for (int f = MusicJoinMeasuredFixtures.RATE * 240 / 1000; f < fit.freshGain.length; f++) {
                    if (fit.freshGain[f] != 0) fail("gain after 240 ms at frame " + f);
                }
            }
        }
    }

    @Test public void firstMeasuredJoinUsesThePlateauBeforeTheLaterMusicalDip() {
        for (int kind = 0; kind < 4; kind++) {
            short[] pcm = MusicJoinMeasuredFixtures.pcm(MusicJoinMeasuredFixtures.ORDERED[0], kind);
            for (int tail = 273; tail <= 293; tail++) {
                MusicJoinGain.Result fit = MusicJoinMeasuredFixtures.estimate(pcm, tail);
                assertTrue(fit.summary(), fit.applied);
                assertEquals(-28.9, fit.freshRamp.referenceDb, .1);
                assertTrue(fit.summary(), fit.freshRamp.durationMs <= 200);
                for (int f = MusicJoinMeasuredFixtures.RATE / 5; f < fit.freshGain.length; f++) {
                    assertEquals("later musical dip", 0, fit.freshGain[f], 0);
                }
            }
        }
    }

    @Test public void fourthMeasuredJoinDoesNotUseTheLaterAttackAsItsReference() {
        int applied = 0;
        for (int kind = 0; kind < 4; kind++) {
            short[] pcm = MusicJoinMeasuredFixtures.pcm(MusicJoinMeasuredFixtures.ORDERED[1], kind);
            MusicJoinGain.Result fit = MusicJoinMeasuredFixtures.estimate(pcm, 269);
            assertTrue(fit.summary(), fit.applied);
            applied++;
            assertEquals(-25.9, fit.freshRamp.referenceDb, .1);
            double reference = MusicJoinMeasuredFixtures.reference(pcm, 269);
            double[] bounds = MusicJoinMeasuredFixtures.bounds(MusicJoinMeasuredFixtures.corrected(fit, pcm), 20);
            assertTrue("maximum=" + (bounds[1] - reference), bounds[1] <= reference + 3);
            assertTrue(fit.summary(), fit.freshRamp.durationMs <= 200);
        }
        assertTrue("at least two carriers reach the new reference guard", applied >= 2);
    }
    @Test public void aLaterAttackCannotReplaceAnAlreadyEstablishedQuietPlateau() {
        double[] bins = MusicJoinGainTest.analytical(180, 2);
        double[] entrance = {-44, -40, -36, -32, -30, -30, -30, -30, -30, -30, -24, -20};
        System.arraycopy(entrance, 0, bins, 50, entrance.length);
        short[] pcm = MusicJoinGainFixtures.pcm(bins, 1, false);
        MusicJoinGain.Result fit = estimate(pcm);
        assertTrue(fit.summary(), fit.applied);
        assertEquals(-30, fit.freshRamp.referenceDb, .05);
        for (int f = MusicJoinGainFixtures.RATE * 120 / 1000; f < fit.freshGain.length; f++) {
            assertEquals("settled music and later attack", 0, fit.freshGain[f], 0);
        }
    }

    @Test public void aTwoSlopeCrescendoSharesTheAcceptedEntranceAmbiguity() {
        double[] bins = MusicJoinGainTest.analytical(180, 2);
        bins[50] = -44;
        bins[51] = -38;
        for (int i = 2; i < 30; i++) bins[50 + i] = -32 + .5 * (i - 2);
        MusicJoinGain.Result fit = estimate(MusicJoinGainFixtures.pcm(bins, 1, false));
        assertTrue(fit.summary(), fit.applied);
        assertTrue(fit.summary(), fit.maximumDb <= 30);
        assertTrue(fit.summary(), fit.freshRamp.durationMs <= 240);
    }

    private static MusicJoinGain.Result estimate(short[] pcm) {
        int join = MusicJoinGainFixtures.RATE;
        return MusicJoinGain.estimate(java.util.Arrays.copyOf(pcm, join * 2), join,
                java.util.Arrays.copyOfRange(pcm, join * 2, pcm.length), pcm.length / 2 - join,
                2, join, join * 280 / 1000, true);
    }

}
