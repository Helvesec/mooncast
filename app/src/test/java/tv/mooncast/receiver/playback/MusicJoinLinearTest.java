package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.Locale;
import org.junit.Test;

public class MusicJoinLinearTest {
    @Test public void bothReconstructionsPreserveEveryMeasuredWindow() {
        for (int fixture = 0; fixture < 5; fixture++) for (int kind = 0; kind < 4; kind++) {
            short[] pcm = MusicJoinLinearFixtures.pcm(fixture, kind);
            double[] levels = MusicJoinMeasuredFixtures.ORDERED[fixture];
            for (int b = 0; b < levels.length; b++) if (!Double.isNaN(levels[b])) {
                assertEquals("fixture=" + fixture + " carrier=" + kind + " bin=" + b,
                        levels[b], MusicJoinMeasuredFixtures.level(pcm,
                                b * MusicJoinTruthFixtures.BIN, MusicJoinTruthFixtures.BIN), .025);
            }
            assertEquals("linear fresh fade starts at zero", 0, pcm[MusicJoinTruthFixtures.JOIN * 2]);
        }
    }

    @Test public void reportsBothReconstructionsWithoutHidingTheThirtyDecibelLimit() {
        for (int form = 0; form < 2; form++) for (int fixture = 0; fixture < 5; fixture++) {
            int applied = 0;
            double min20 = 0, min2 = 0, notch = 0, edge = 0, maximum = 0;
            for (int kind = 0; kind < 4; kind++) {
                short[] pcm = form == 0 ? MusicJoinMeasuredFixtures.pcm(
                        MusicJoinMeasuredFixtures.ORDERED[fixture], kind) : MusicJoinLinearFixtures.pcm(fixture, kind);
                for (int delta = -10; delta <= 10; delta++) {
                    int tail = MusicJoinMeasuredFixtures.TAIL_MS[fixture] + delta;
                    MusicJoinGain.Result fit = MusicJoinMeasuredFixtures.estimate(pcm, tail);
                    assertTrue(fit.summary(), fit.applied);
                    applied++;
                    short[] corrected = MusicJoinMeasuredFixtures.corrected(fit, pcm);
                    double reference = MusicJoinMeasuredFixtures.reference(pcm, tail);
                    min20 = Math.min(min20, MusicJoinMeasuredFixtures.bounds(corrected, 20)[0] - reference);
                    min2 = Math.min(min2, MusicJoinMeasuredFixtures.bounds(corrected, 2)[0] - reference);
                    notch = Math.max(notch, MusicJoinMeasuredFixtures.notch(corrected, reference));
                    edge = Math.max(edge, edge(corrected));
                    maximum = Math.max(maximum, fit.maximumDb);
                    assertTrue("the chosen cap remains 30 dB", fit.maximumDb <= 30);
                }
            }
            System.out.printf(Locale.ROOT,
                    "RECONSTRUCTION form=%s J%d applied=%d/84 min20=%.3f min2=%.3f notch2=%.3f edge1=%.3f maxGain=%.3f%n",
                    form == 0 ? "interpolated" : "linear-zero", MusicJoinMeasuredFixtures.IDS[fixture],
                    applied, min20, min2, notch, edge, maximum);
        }
    }

    @Test public void longLinearFadesSweepEveryTwoMillisecondsOfCarrierPhase() {
        sweep(200);
    }

    private static void sweep(int phaseEndMs) {
        int applied = 0, refused = 0, under6 = 0, capped = 0;
        double minimum = 0, minimum2 = 0, notch = 0;
        for (int kind = 0; kind < 4; kind++) for (int phase = 0; phase < phaseEndMs; phase += 2) {
            short[] original = MusicJoinSourceFixtures.flat(kind, phase, -20);
            for (int out : new int[] {250, 280, 320}) for (int in : new int[] {160, 260, 320}) {
                short[] pcm = MusicJoinTruthFixtures.fades(original, out, in);
                MusicJoinGain.Result fit = MusicJoinMeasuredFixtures.estimate(pcm, out + 20);
                if (!fit.applied) { refused++; continue; }
                applied++;
                short[] corrected = MusicJoinMeasuredFixtures.corrected(fit, pcm);
                double reference = MusicJoinMeasuredFixtures.reference(pcm, out + 20);
                double low = MusicJoinMeasuredFixtures.bounds(corrected, 20)[0] - reference;
                minimum = Math.min(minimum, low);
                minimum2 = Math.min(minimum2, MusicJoinMeasuredFixtures.bounds(corrected, 2)[0] - reference);
                notch = Math.max(notch, MusicJoinMeasuredFixtures.notch(corrected, reference));
                if (low < -6) under6++;
                if (fit.maximumDb >= 29.99) capped++;
                assertTrue("maximum gain", fit.maximumDb <= 30);
                for (int f = 0; f < pcm.length; f++) assertTrue("original sample attenuated",
                        Math.abs((int) corrected[f]) >= Math.abs((int) pcm[f]));
            }
        }
        assertTrue("all phases exercise correction", applied > 500);
        System.out.printf(Locale.ROOT,
                "LINEAR phaseRange=0..%dms step=2ms total=%d applied=%d refused=%d under6=%d capped=%d min20=%.3f min2=%.3f notch2=%.3f%n",
                phaseEndMs - 2, applied + refused, applied, refused, under6, capped, minimum, minimum2, notch);
    }

    static double edge(short[] pcm) {
        int one = MusicJoinTruthFixtures.RATE / 1000, join = MusicJoinTruthFixtures.JOIN;
        return Math.abs(MusicJoinMeasuredFixtures.level(pcm, join - one, one)
                - MusicJoinMeasuredFixtures.level(pcm, join, one));
    }

    public static void main(String[] args) {
        MusicJoinLinearTest test = new MusicJoinLinearTest();
        if (args.length > 0 && args[0].equals("phases")) sweep(1000);
        else {
            test.bothReconstructionsPreserveEveryMeasuredWindow();
            test.reportsBothReconstructionsWithoutHidingTheThirtyDecibelLimit();
        }
    }
}
