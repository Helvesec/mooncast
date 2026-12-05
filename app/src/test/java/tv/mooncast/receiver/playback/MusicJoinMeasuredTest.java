package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.Locale;
import org.junit.Test;

public class MusicJoinMeasuredTest {
    @Test public void reconstructsEveryAvailableWindowWithAContinuousEnvelope() {
        for (double[][] campaign : new double[][][] {
                MusicJoinMeasuredFixtures.ORDERED, MusicJoinMeasuredFixtures.SHORT}) {
            for (double[] levels : campaign) for (int kind = 0; kind < 4; kind++) {
                short[] pcm = MusicJoinMeasuredFixtures.pcm(levels, kind);
                for (int b = 0; b < levels.length; b++) if (!Double.isNaN(levels[b])) {
                    assertEquals("bin " + b + ", carrier " + kind, levels[b],
                            MusicJoinMeasuredFixtures.level(pcm, b * MusicJoinMeasuredFixtures.BIN,
                                    MusicJoinMeasuredFixtures.BIN), .026);
                }
            }
        }
    }

    @Test public void reportsEveryCompleteMeasurementAcrossItsTailSweep() {
        for (int fixture = 0; fixture < 5; fixture++) for (int kind = 0; kind < 4; kind++) {
            short[] pcm = MusicJoinMeasuredFixtures.pcm(MusicJoinMeasuredFixtures.ORDERED[fixture], kind);
            double beforeMin = Double.POSITIVE_INFINITY, beforeMax = Double.NEGATIVE_INFINITY;
            double afterMin = Double.POSITIVE_INFINITY, afterMax = Double.NEGATIVE_INFINITY;
            double minimum2 = Double.POSITIVE_INFINITY, longestNotch = 0;
            int applied = 0;
            for (int offset = -10; offset <= 10; offset++) {
                int tail = MusicJoinMeasuredFixtures.TAIL_MS[fixture] + offset;
                MusicJoinGain.Result result = MusicJoinMeasuredFixtures.estimate(pcm, tail);
                double reference = MusicJoinMeasuredFixtures.reference(pcm, tail);
                double[] before = MusicJoinMeasuredFixtures.bounds(pcm, 20);
                short[] corrected = MusicJoinMeasuredFixtures.corrected(result, pcm);
                double[] after = MusicJoinMeasuredFixtures.bounds(corrected, 20);
                minimum2 = Math.min(minimum2, MusicJoinMeasuredFixtures.bounds(corrected, 2)[0] - reference);
                longestNotch = Math.max(longestNotch, MusicJoinMeasuredFixtures.notch(corrected, reference));
                beforeMin = Math.min(beforeMin, before[0] - reference);
                beforeMax = Math.max(beforeMax, before[1] - reference);
                afterMin = Math.min(afterMin, after[0] - reference);
                afterMax = Math.max(afterMax, after[1] - reference);
                if (result.applied) applied++;
                if (result.applied) assertTrue("sliding ceiling J" + MusicJoinMeasuredFixtures.IDS[fixture]
                        + ": " + (after[1] - reference), after[1] <= reference + 3);
            }
            System.out.printf(Locale.ROOT,
                    "Measured J%d carrier=%d applied=%d/21 before=[%.3f,%.3f] after=[%.3f,%.3f] min2=%.3f notch2=%.3f ms relative to held reference%n",
                    MusicJoinMeasuredFixtures.IDS[fixture], kind, applied, beforeMin, beforeMax, afterMin, afterMax, minimum2, longestNotch);
        }

    }

    @Test public void allTenShortTailMeasurementsAreRefusedWithoutChangingAnySample() {
        for (int fixture = 0; fixture < 10; fixture++) for (int kind = 0; kind < 4; kind++) {
            short[] pcm = MusicJoinMeasuredFixtures.pcm(MusicJoinMeasuredFixtures.SHORT[fixture], kind);
            short[] saved = pcm.clone();
            MusicJoinGain.Result result = MusicJoinMeasuredFixtures.estimate(pcm,
                    MusicJoinMeasuredFixtures.SHORT_TAIL_MS[fixture]);
            assertFalse(result.summary(), result.applied);
            assertTrue(result.reason, result.reason.contains("outside 150..400"));
            assertArrayEquals(saved, pcm);
            assertArrayEquals(saved, MusicJoinMeasuredFixtures.corrected(result, pcm));
        }
    }

    /** The final acceptance contract, also callable before correcting the exposed defects. */
    static void assertMeasuredContract() { assertMeasuredContract(0, 5); }

    private static void assertMeasuredContract(int first, int end) {
        for (int fixture = first; fixture < end; fixture++) for (int kind = 0; kind < 4; kind++) {
            short[] pcm = MusicJoinMeasuredFixtures.pcm(MusicJoinMeasuredFixtures.ORDERED[fixture], kind);
            for (int offset = -10; offset <= 10; offset++) {
                int tail = MusicJoinMeasuredFixtures.TAIL_MS[fixture] + offset;
                MusicJoinGain.Result result = MusicJoinMeasuredFixtures.estimate(pcm, tail);
                String context = "J" + MusicJoinMeasuredFixtures.IDS[fixture] + " carrier=" + kind
                        + " tail=" + tail + ": " + result.summary();
                assertTrue(context, result.applied);
                double reference = MusicJoinMeasuredFixtures.reference(pcm, tail);
                short[] corrected = MusicJoinMeasuredFixtures.corrected(result, pcm);
                double[] after = MusicJoinMeasuredFixtures.bounds(corrected, 20);
                assertTrue(context + " minimum=" + (after[0] - reference), after[0] >= reference - 6);
                assertTrue(context + " maximum=" + (after[1] - reference), after[1] <= reference + 3);
                assertEquals(pcm.length, corrected.length);
                for (int i = 0; i < pcm.length; i++) {
                    if (Math.abs((int) corrected[i]) < Math.abs((int) pcm[i])) {
                        fail(context + " attenuated sample " + i);
                    }
                }
                int beforeTail = MusicJoinMeasuredFixtures.JOIN - MusicJoinMeasuredFixtures.RATE * tail / 1000;
                assertArrayEquals(Arrays.copyOf(pcm, beforeTail * 2), Arrays.copyOf(corrected, beforeTail * 2));
            }
        }
    }

    public static void main(String[] args) {
        if (args.length > 0 && args[0].equals("reconstruct")) {
            new MusicJoinMeasuredTest().reconstructsEveryAvailableWindowWithAContinuousEnvelope();
            new MusicJoinMeasuredTest().allTenShortTailMeasurementsAreRefusedWithoutChangingAnySample();
        } else if (args.length > 0) {
            int fixture = Integer.parseInt(args[0]);
            assertMeasuredContract(fixture, fixture + 1);
        } else {
            new MusicJoinMeasuredTest().reportsEveryCompleteMeasurementAcrossItsTailSweep();
            assertMeasuredContract();
        }
    }
}
