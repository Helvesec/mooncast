package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.Locale;
import org.junit.Test;

/** Acceptance checks against the source and local envelope, independently of global bounds. */
public class MusicJoinTruthTest {
    @Test public void aWideUnsettledTrioCannotReplaceTheActualPlateau() {
        double[] bins = MusicJoinGainTest.analytical(180, 2);
        double[] entrance = {-44, -40, -36, -32, -28, -25, -21, -25, -15, -20};
        System.arraycopy(entrance, 0, bins, 50, entrance.length);
        MusicJoinGain.Result fit = estimate(bins);
        assertTrue(fit.summary(), fit.applied);
        assertEquals("the oscillation before settling is not a plateau", -20,
                fit.freshRamp.referenceDb, .05);
    }

    @Test public void anEstablishedLouderPlateauStillLimitsTheEntranceTarget() {
        double[] bins = MusicJoinGainTest.analytical(180, 2);
        for (int b = 50; b < bins.length; b++) bins[b] += 10;
        MusicJoinGain.Result fit = estimate(bins);
        assertTrue(fit.summary(), fit.applied);
        assertEquals("only the entrance target is bounded, original music remains untouched",
                fit.heldRamp.referenceDb + 3, fit.freshRamp.referenceDb, .05);
    }

    @Test public void aNarrowTrioStillRisingAsFastAsTheEntranceIsNotItsPlateau() {
        double[] bins = MusicJoinGainTest.analytical(180, 2);
        double[] entrance = {-44, -43, -42, -36, -30, -26, -25, -24, -28, -20};
        System.arraycopy(entrance, 0, bins, 50, entrance.length);
        MusicJoinGain.Result fit = estimate(bins);
        assertTrue(fit.summary(), fit.applied);
        assertEquals("range alone cannot establish the entrance end", -20,
                fit.freshRamp.referenceDb, .05);
    }

    @Test public void aTexturedEntranceRecoversAfterGainSlewWithoutAResidualTwentyMillisecondDip() {
        short[] original = MusicJoinTruthFixtures.original(10, 0, 14);
        short[] faded = MusicJoinTruthFixtures.fades(original, 280, 210);
        MusicJoinGain.Result fit = MusicJoinMeasuredFixtures.estimate(faded, 290);
        assertTrue(fit.summary(), fit.applied);
        short[] corrected = MusicJoinMeasuredFixtures.corrected(fit, faded);
        double minimum = MusicJoinMeasuredFixtures.bounds(corrected, 20)[0]
                - MusicJoinMeasuredFixtures.reference(faded, 290);
        assertTrue("the accepted textured entrance retains a 20 ms dip: " + minimum, minimum >= -6);
    }

    @Test public void restoredEntranceTracksItsOwnPlateauBeforeAnyLaterAttack() {
        for (int fixture : new int[] {1, 2, 4}) for (int kind = 1; kind < 4; kind++) {
            short[] pcm = MusicJoinMeasuredFixtures.pcm(MusicJoinMeasuredFixtures.ORDERED[fixture], kind);
            MusicJoinGain.Result fit = MusicJoinMeasuredFixtures.estimate(pcm,
                    MusicJoinMeasuredFixtures.TAIL_MS[fixture]);
            assertTrue(fit.summary(), fit.applied);
            for (int b = 2; b < 8; b++) {
                double level = MusicJoinMeasuredFixtures.level(fit.freshPcm,
                        b * MusicJoinTruthFixtures.BIN, MusicJoinTruthFixtures.BIN);
                assertEquals("J" + MusicJoinMeasuredFixtures.IDS[fixture] + " carrier=" + kind
                        + " bin=" + b, fit.freshRamp.referenceDb, level, 1.5);
            }
        }
    }

    @Test public void localRefinementKeepsMeasuredNotchesShorterThanACoarseBin() {
        double[] notchLimit = {10.5, 4.5, 4.2, 10.5, 3.0};
        for (int fixture = 0; fixture < 5; fixture++) for (int kind = 1; kind < 4; kind++) {
            short[] pcm = MusicJoinMeasuredFixtures.pcm(MusicJoinMeasuredFixtures.ORDERED[fixture], kind);
            int tail = MusicJoinMeasuredFixtures.TAIL_MS[fixture];
            MusicJoinGain.Result fit = MusicJoinMeasuredFixtures.estimate(pcm, tail);
            assertTrue(fit.summary(), fit.applied);
            short[] corrected = MusicJoinMeasuredFixtures.corrected(fit, pcm);
            double reference = MusicJoinMeasuredFixtures.reference(pcm, tail);
            double notch = MusicJoinMeasuredFixtures.notch(corrected, reference);
            assertTrue("J" + MusicJoinMeasuredFixtures.IDS[fixture] + " carrier=" + kind
                    + " notch=" + notch, notch <= notchLimit[fixture]);
            double minimum = MusicJoinMeasuredFixtures.bounds(corrected, 20)[0] - reference;
            if (fixture != 2 || kind != 1) {
                assertTrue("J" + MusicJoinMeasuredFixtures.IDS[fixture] + " minimum=" + minimum,
                        minimum >= -5);
            }
        }
    }

    @Test public void knownOriginalSeparatesMusicalValleysFromSenderAttenuation() {
        int applied = 0, refused = 0, early = 0, excessCases = 0, deficitCases = 0;
        long excessWindows = 0, deficitWindows = 0, windows = 0;
        double maximum = 0, minimum = 0;
        int[][] counts = new int[12][5];
        for (int envelope = 0; envelope < 12; envelope++) for (int kind = 0; kind < 4; kind++) {
            for (int phase : new int[] {0, 14, 38}) for (int out : new int[] {250, 280}) {
                for (int in : new int[] {160, 210, 260}) {
                    short[] original = MusicJoinTruthFixtures.original(envelope, kind, phase);
                    short[] faded = MusicJoinTruthFixtures.fades(original, out, in);
                    MusicJoinGain.Result fit = MusicJoinMeasuredFixtures.estimate(faded, out + 10);
                    counts[envelope][0]++;
                    if (!fit.applied) {
                        refused++;
                        if (fit.reason.equals("fall starts before ordered tail")) {
                            early++;
                            counts[envelope][2]++;
                        }
                        assertArrayEquals(faded, MusicJoinMeasuredFixtures.corrected(fit, faded));
                        continue;
                    }
                    applied++;
                    counts[envelope][1]++;
                    short[] corrected = MusicJoinMeasuredFixtures.corrected(fit, faded);
                    MusicJoinTruthFixtures.Error error = MusicJoinTruthFixtures.error(corrected, original);
                    if (error.excessDb() >= 6) { excessCases++; counts[envelope][3]++; }
                    if (error.deficitDb() < -6) { deficitCases++; counts[envelope][4]++; }
                    maximum = Math.max(maximum, error.excessDb());
                    minimum = Math.min(minimum, error.deficitDb());
                    excessWindows += error.excessWindows();
                    deficitWindows += error.deficitWindows();
                    windows += error.windows();
                    for (int i = 0; i < faded.length; i++) {
                        assertTrue("source sample attenuated", Math.abs((int) corrected[i]) >= Math.abs((int) faded[i]));
                    }
                }
            }
        }
        assertTrue("the source campaign must exercise correction", applied > 200);
        for (int envelope = 0; envelope < counts.length; envelope++) {
            int[] c = counts[envelope];
            System.out.printf(Locale.ROOT, "TRUTH envelope=%d total=%d applied=%d early=%d excess6=%d residual6=%d%n",
                    envelope + 1, c[0], c[1], c[2], c[3], c[4]);
        }
        System.out.printf(Locale.ROOT,
                "TRUTH total=%d applied=%d refused=%d early=%d excess6Cases=%d residual6Cases=%d "
                + "excess6Windows=%d residual6Windows=%d windows=%d max=%.3f min=%.3f%n",
                applied + refused, applied, refused, early, excessCases, deficitCases,
                excessWindows, deficitWindows, windows, maximum, minimum);
    }

    public static void main(String[] args) {
        MusicJoinTruthTest test = new MusicJoinTruthTest();
        if (args.length > 0 && args[0].equals("measure")) test.knownOriginalSeparatesMusicalValleysFromSenderAttenuation();
        else {
            test.aWideUnsettledTrioCannotReplaceTheActualPlateau();
            test.anEstablishedLouderPlateauStillLimitsTheEntranceTarget();
            test.aNarrowTrioStillRisingAsFastAsTheEntranceIsNotItsPlateau();
            test.aTexturedEntranceRecoversAfterGainSlewWithoutAResidualTwentyMillisecondDip();
            test.restoredEntranceTracksItsOwnPlateauBeforeAnyLaterAttack();
            test.localRefinementKeepsMeasuredNotchesShorterThanACoarseBin();
        }
    }

    private static MusicJoinGain.Result estimate(double[] bins) {
        short[] pcm = MusicJoinGainFixtures.pcm(bins, 1, false);
        int join = MusicJoinGainFixtures.RATE;
        return MusicJoinGain.estimate(Arrays.copyOf(pcm, join * 2), join,
                Arrays.copyOfRange(pcm, join * 2, pcm.length), pcm.length / 2 - join,
                2, join, join * 280 / 1000, true);
    }
}
