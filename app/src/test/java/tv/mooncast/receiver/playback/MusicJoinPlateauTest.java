package tv.mooncast.receiver.playback;

import java.util.Locale;
import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class MusicJoinPlateauTest {
    @Test public void aQuarterDecibelCannotTurnTheSenderRiseIntoAPlateau() {
        for (int variant = 0; variant < 3; variant++) {
            double[] levels = MusicJoinMeasuredFixtures.ORDERED[1].clone();
            if (variant == 0) levels[45] = -30.55;
            if (variant == 1) levels[47] = -27.85;
            if (variant == 2) { levels[45] += .15; levels[47] -= .15; }
            for (int kind = 0; kind < 4; kind++) {
                short[] pcm = MusicJoinMeasuredFixtures.pcm(levels, kind);
                for (int tail = 259; tail <= 279; tail++) {
                    MusicJoinGain.Result fit = MusicJoinMeasuredFixtures.estimate(pcm, tail);
                    assertTrue(fit.summary(), fit.applied);
                    assertEquals(fit.summary(), -25.9, fit.freshRamp.referenceDb, .1);
                    check(pcm, fit, tail, "variant=" + variant + " carrier=" + kind);
                }
            }
        }
    }

    @Test public void seededQuarterDecibelPerturbationsKeepTheMeasuredContract() {
        sweep(.25, 20, true);
    }

    static void sweep(double amplitude, int draws, boolean check) {
        Random random = new Random(211203);
        for (int fixture = 0; fixture < 5; fixture++) {
            int outside = 0, refused = 0, total = 0;
            double worst = 0;
            for (int kind = 0; kind < 4; kind++) for (int draw = 0; draw < draws; draw++) {
                double[] levels = MusicJoinMeasuredFixtures.ORDERED[fixture].clone();
                for (int b = 40; b < 55; b++) levels[b] += (2 * random.nextDouble() - 1) * amplitude;
                short[] pcm = MusicJoinMeasuredFixtures.pcm(levels, kind);
                int tail = MusicJoinMeasuredFixtures.TAIL_MS[fixture] + draw % 21 - 10;
                MusicJoinGain.Result fit = MusicJoinMeasuredFixtures.estimate(pcm, tail);
                double reference = MusicJoinMeasuredFixtures.reference(pcm, tail);
                double[] bounds = MusicJoinMeasuredFixtures.bounds(MusicJoinMeasuredFixtures.corrected(fit, pcm), 20);
                total++;
                if (!fit.applied) refused++;
                if (!fit.applied || bounds[0] < reference - 6 || bounds[1] > reference + 3) outside++;
                worst = Math.min(worst, bounds[0] - reference);
                if (check) check(pcm, fit, tail, "J" + MusicJoinMeasuredFixtures.IDS[fixture]
                        + " carrier=" + kind + " draw=" + draw);
            }
            System.out.printf(Locale.ROOT, "Perturb J%d amplitude=%.2f total=%d outside=%d refused=%d worst=%.3f%n",
                    MusicJoinMeasuredFixtures.IDS[fixture], amplitude, total, outside, refused, worst);
        }
    }

    private static void check(short[] pcm, MusicJoinGain.Result fit, int tail, String context) {
        assertTrue(context + " " + fit.summary(), fit.applied);
        double reference = MusicJoinMeasuredFixtures.reference(pcm, tail);
        double[] bounds = MusicJoinMeasuredFixtures.bounds(MusicJoinMeasuredFixtures.corrected(fit, pcm), 20);
        assertTrue(context + " minimum=" + (bounds[0] - reference), bounds[0] >= reference - 6);
        assertTrue(context + " maximum=" + (bounds[1] - reference), bounds[1] <= reference + 3);
    }

    public static void main(String[] args) {
        for (double amplitude : new double[] {.25, .5, 1}) sweep(amplitude, 40, false);
    }
}
