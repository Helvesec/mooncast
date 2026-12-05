package tv.mooncast.receiver.playback;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Reporting campaigns for explicitly accepted ambiguities; these are measurements, not bounds. */
public final class MusicJoinTruthProbe {
    private MusicJoinTruthProbe() {}

    private static void earlyAttack() {
        for (int kind = 0; kind < 4; kind++) {
            short[] original = MusicJoinSourceFixtures.flat(kind, 0, -20);
            int join = MusicJoinTruthFixtures.JOIN, rate = MusicJoinTruthFixtures.RATE;
            for (int f = join; f < original.length / 2; f++) {
                double factor = Math.pow(10, (f - join < rate / 10 ? -5 : 5) / 20.0);
                for (int c = 0; c < 2; c++) original[f * 2 + c] =
                        (short) Math.round(original[f * 2 + c] * factor);
            }
            short[] pcm = MusicJoinTruthFixtures.fades(original, 270, 200);
            MusicJoinGain.Result fit = MusicJoinMeasuredFixtures.estimate(pcm, 280);
            if (!fit.applied) {
                System.out.println("EARLY_ATTACK carrier=" + kind + " refused=" + fit.reason);
                continue;
            }
            short[] corrected = MusicJoinMeasuredFixtures.corrected(fit, pcm);
            double excess = -120;
            for (int f = join; f + rate / 50 <= join + rate / 10; f++) {
                excess = Math.max(excess, MusicJoinMeasuredFixtures.level(corrected, f, rate / 50)
                        - MusicJoinMeasuredFixtures.level(original, f, rate / 50));
            }
            System.out.printf(Locale.ROOT, "EARLY_ATTACK carrier=%d applied=true excessBeforeAttack=%.3f freshRef=%.3f%n",
                    kind, excess, fit.freshRamp.referenceDb);
        }
    }

    private static void extinction() {
        int cases = 0, applied = 0;
        double longestHeld = 0, longestFresh = 0;
        List<Double> caseMedian = new ArrayList<>(), allLifts = new ArrayList<>();
        int rate = MusicJoinTruthFixtures.RATE, join = MusicJoinTruthFixtures.JOIN;
        for (int kind : new int[] {1, 3}) for (int tail : new int[] {150, 180, 220, 260, 300, 340, 380}) {
            short[] carrier = MusicJoinSourceFixtures.flat(kind, 0, -20);
            for (int depth = 15; depth <= 40; depth += 5) for (int riseDepth = 15; riseDepth <= 25; riseDepth += 5) {
                for (int in : new int[] {100, 140, 180, 220, 260}) {
                    cases++;
                    short[] natural = carrier.clone();
                    for (int f = 0; f < natural.length / 2; f++) {
                        double ms = (f - join) * 1000.0 / rate;
                        double db = ms < 0 ? -depth * Math.max(0, 1 + ms / tail)
                                : -riseDepth * Math.max(0, 1 - ms / in);
                        double factor = Math.pow(10, db / 20);
                        for (int c = 0; c < 2; c++) natural[f * 2 + c] =
                                (short) Math.round(natural[f * 2 + c] * factor);
                    }
                    MusicJoinGain.Result fit = MusicJoinMeasuredFixtures.estimate(natural, tail);
                    if (!fit.applied) continue;
                    applied++;
                    short[] corrected = MusicJoinMeasuredFixtures.corrected(fit, natural);
                    List<Double> lifts = new ArrayList<>();
                    int held = 0, fresh = 0;
                    for (int ms = -400; ms <= 260; ms += 2) {
                        int at = join + rate * ms / 1000;
                        double lift = MusicJoinMeasuredFixtures.level(corrected, at, rate / 50)
                                - MusicJoinMeasuredFixtures.level(natural, at, rate / 50);
                        if (lift > 3) {
                            lifts.add(lift); allLifts.add(lift);
                            if (ms < 0) held++; else fresh++;
                        }
                    }
                    if (!lifts.isEmpty()) caseMedian.add(median(lifts));
                    longestHeld = Math.max(longestHeld, held * 2);
                    longestFresh = Math.max(longestFresh, fresh * 2);
                }
            }
        }
        System.out.printf(Locale.ROOT,
                "EXTINCTION total=%d applied=%d caseMedianLift=%.3f allWindowMedianLift=%.3f heldAbove3MaxMs=%.0f freshAbove3MaxMs=%.0f%n",
                cases, applied, median(caseMedian), median(allLifts), longestHeld, longestFresh);
    }

    private static double median(List<Double> values) {
        double[] sorted = values.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        return sorted.length == 0 ? Double.NaN :
                (sorted[(sorted.length - 1) / 2] + sorted[sorted.length / 2]) / 2;
    }

    public static void main(String[] args) {
        earlyAttack();
        if (args.length == 0 || !args[0].equals("attack")) extinction();
    }
}
