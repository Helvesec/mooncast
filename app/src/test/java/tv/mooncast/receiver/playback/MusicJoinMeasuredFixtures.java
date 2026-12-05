package tv.mooncast.receiver.playback;

import java.util.Arrays;
import java.util.Random;

/** Complete logged RMS windows carried by four deterministic, synthetic music signals. */
final class MusicJoinMeasuredFixtures {
    static final int RATE = 44100, BIN = RATE / 50, JOIN = 40 * BIN;
    static final int[] IDS = {1, 4, 5, 6, 7};
    static final int[] TAIL_MS = {283, 269, 277, 251, 259};
    static final int[] SHORT_TAIL_MS = {43, 47, 43, 39, 39, 31, 44, 39, 51, 35};
    // NaN means absent from the measurement. It is retained as unknown, never as a reference.
    static final double[][] ORDERED = {
        {Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, -29.4, -24.4, -27.7, -29.1, -29.1, -29.9, -29.0, -28.5, -28.7, -30.2, -30.5, -30.2, -30.6, -31.6, -25.0, -25.1, -25.6, -25.7, -26.1, -26.4, -26.0, -26.5, -26.5, -26.7, -27.6, -28.8, -28.1, -28.2, -28.6, -28.8, -33.1, -34.2, -36.1, -38.6, -43.4, -50.9, -41.3, -37.7, -35.0, -33.3, -32.1, -30.2, -30.5, -28.9, -28.5, -29.0, -31.3, -35.8, -36.4, -36.1, -36.9, -36.2, -37.0, -35.9, -23.9},
        {-25.9, -24.6, -24.7, -25.7, -25.1, -24.3, -23.8, -23.7, -23.3, -22.9, -22.2, -20.2, -20.4, -20.4, -20.6, -20.5, -20.7, -22.4, -22.6, -22.9, -23.5, -22.6, -23.2, -23.3, -23.3, -23.5, -24.4, -23.7, -24.7, -24.3, -25.6, -28.0, -28.6, -30.8, -31.0, -32.5, -34.8, -37.9, -42.0, -50.2, -49.6, -41.3, -35.6, -33.5, -31.7, -30.8, -30.0, -27.6, -25.9, -25.5, -18.9, -12.6, -17.3, -13.5, -13.2, -15.7, -22.1, -17.0, -14.3, -18.9},
        {-18.4, -15.7, -13.0, -16.5, -15.7, -15.3, -15.7, -17.1, -17.6, -16.6, -14.7, -17.6, -14.1, -15.2, -16.8, -18.4, -14.6, -16.7, -17.8, -16.1, -16.9, -17.3, -17.4, -17.0, -17.3, -19.3, -17.2, -18.7, -18.4, -20.6, -20.4, -22.9, -18.8, -20.4, -22.4, -24.1, -26.7, -31.0, -34.9, -44.1, -39.7, -35.2, -29.5, -25.8, -26.4, -24.4, -22.4, -21.2, -19.9, -22.6, -20.5, -19.6, -20.5, -19.3, -18.9, -13.5, -16.3, -13.9, -15.9, -15.7},
        {-16.0, -17.3, -17.3, -17.9, -17.7, -16.7, -13.5, -17.2, -14.4, -16.6, -16.1, -18.1, -17.2, -18.6, -16.7, -17.4, -17.0, -16.9, -17.4, -18.8, -18.7, -19.0, -12.7, -15.5, -14.9, -15.1, -15.9, -18.3, -18.5, -15.7, -18.5, -21.5, -22.4, -26.7, -27.2, -29.4, -32.2, -31.4, -36.6, -43.5, -47.4, -39.9, -36.2, -33.3, -28.7, -22.1, -20.7, -21.1, -19.7, -18.8, -18.3, -17.3, -19.4, -14.3, -13.0, -16.8, -14.3, -14.8, -18.3, -23.8},
        {-16.2, -16.8, -18.8, -18.4, -17.9, -18.8, -18.2, -17.7, -16.3, -15.2, -18.6, -17.4, -15.8, -16.3, -17.4, -18.2, -14.9, -16.3, -17.1, -16.5, -16.9, -17.9, -18.6, -18.5, -16.3, -13.6, -15.8, -15.1, -14.9, -17.6, -18.3, -18.6, -19.4, -22.7, -25.4, -25.4, -28.3, -32.0, -36.1, -43.3, -43.1, -33.4, -28.9, -26.3, -25.2, -23.8, -22.1, -21.2, -20.2, -18.5, -18.0, -17.4, -16.7, -16.2, -15.9, -15.9, -14.0, -16.3, -15.3, -15.1}};
    static final double[][] SHORT = {
        {-23.2, -24.3, -20.9, -10.7, -14.2, -17.2, -20.1, -19.1, -15.7, -16.2, -16.9, -17.8, -16.8, -20.0, -23.5, -22.4, -22.8, -18.6, -19.8, -23.4, -18.3, -14.7, -10.0, -10.8, -12.5, -15.5, -18.5, -20.1, -20.9, -22.5, -21.4, -15.0, -12.5, -14.3, -14.8, -17.5, -20.3, -22.2, -24.0, -30.3, -26.2, -22.4, -25.3, -26.6, -25.1, -25.7, -9.8, -6.5, -13.4, -18.0, -22.4, -23.1, -23.3, -25.9, -25.0, -25.5, -25.7, -26.5, -22.1, -22.8},
        {-17.2, -18.3, -19.5, -20.3, -19.6, -22.7, -25.4, -25.0, -17.7, -18.9, -21.1, -21.4, -22.6, -23.7, -26.9, -25.7, -21.6, -14.3, -11.1, -12.6, -14.8, -16.1, -17.1, -18.1, -19.3, -19.9, -22.0, -11.8, -11.0, -12.5, -16.0, -17.5, -14.7, -17.0, -20.5, -22.6, -11.0, -12.5, -15.4, -24.2, -23.6, -22.2, -8.9, -6.9, -16.7, -17.7, -10.9, -9.0, -18.1, -21.1, -20.9, -13.7, -10.1, -22.0, -19.0, -9.4, -7.1, -17.1, -23.0, -24.3},
        {-21.4, -21.9, -21.5, -21.0, -7.1, -9.0, -15.8, -20.8, -21.2, -21.1, -23.5, -24.3, -23.2, -19.3, -10.2, -13.2, -15.6, -16.9, -17.7, -17.5, -17.4, -17.3, -17.1, -5.9, -9.7, -18.0, -20.8, -21.9, -18.9, -21.9, -21.7, -23.2, -16.7, -10.6, -14.0, -17.0, -17.6, -16.8, -17.2, -25.2, -15.0, -17.7, -20.3, -21.0, -22.3, -18.8, -23.3, -22.9, -16.8, -11.1, -13.3, -15.9, -19.1, -20.4, -18.8, -18.6, -17.7, -17.9, -8.3, -6.1},
        {-26.8, -26.1, -26.0, -24.0, -17.9, -6.0, -10.9, -16.7, -19.7, -7.4, -13.6, -18.4, -20.2, -19.2, -10.1, -9.0, -16.9, -21.0, -9.3, -6.8, -17.2, -18.1, -22.4, -9.0, -8.6, -13.3, -17.7, -19.6, -20.6, -18.8, -21.0, -21.3, -23.0, -23.7, -21.4, -24.1, -28.1, -28.2, -28.9, -37.6, -21.9, -18.5, -16.8, -19.4, -18.3, -16.2, -14.0, -12.8, -12.7, -13.0, -14.4, -16.5, -18.5, -17.0, -20.6, -23.3, -24.3, -23.9, -13.8, -11.0},
        {-20.3, -17.6, -17.5, -19.8, -19.6, -20.1, -22.4, -26.3, -22.4, -22.3, -21.5, -10.5, -10.1, -14.5, -18.6, -20.9, -21.2, -20.0, -22.2, -24.3, -19.6, -20.0, -20.6, -24.5, -22.6, -23.4, -22.1, -24.8, -24.3, -23.6, -16.1, -16.1, -16.4, -16.2, -17.1, -17.6, -19.2, -20.4, -19.4, -22.0, -28.1, -23.0, -26.2, -24.3, -25.3, -25.7, -13.6, -5.5, -13.0, -19.1, -20.4, -19.5, -18.3, -21.4, -21.1, -22.6, -23.3, -23.8, -23.5, -24.4},
        {-6.0, -12.5, -16.2, -16.3, -17.5, -11.8, -6.3, -16.4, -18.8, -18.5, -19.1, -19.2, -6.2, -11.7, -20.2, -20.8, -21.9, -20.4, -6.4, -11.1, -16.7, -20.3, -23.2, -21.8, -15.3, -9.8, -22.7, -22.7, -23.4, -21.3, -18.5, -9.7, -19.7, -21.9, -22.3, -21.9, -14.1, -5.9, -12.9, -23.4, -14.7, -12.2, -19.7, -18.5, -20.1, -20.0, -9.7, -8.7, -21.1, -18.8, -22.0, -21.7, -6.5, -11.1, -17.3, -20.1, -20.8, -16.2, -6.2, -17.2},
        {-19.9, -20.0, -21.0, -23.4, -24.2, -21.8, -21.2, -20.4, -21.3, -20.6, -13.7, -12.1, -14.2, -17.7, -18.1, -4.8, -14.7, -19.3, -19.8, -22.1, -22.1, -22.4, -21.7, -22.2, -14.4, -12.8, -13.2, -15.7, -17.5, -21.3, -20.2, -21.2, -22.4, -22.8, -15.2, -9.8, -15.5, -19.4, -20.0, -27.0, -28.1, -16.3, -12.5, -16.1, -21.0, -22.7, -23.6, -24.9, -24.6, -24.4, -16.8, -4.9, -13.8, -18.7, -20.7, -20.8, -20.9, -21.0, -20.7, -20.7},
        {-20.3, -18.3, -18.2, -19.9, -20.2, -12.0, -12.8, -17.0, -20.2, -14.4, -8.7, -13.2, -14.4, -16.5, -20.5, -19.2, -21.3, -23.0, -19.7, -21.2, -17.9, -18.9, -23.0, -21.4, -23.3, -20.8, -24.0, -24.6, -17.8, -16.7, -20.6, -18.9, -20.5, -20.1, -21.5, -22.6, -22.4, -23.7, -20.9, -17.7, -30.1, -23.2, -24.6, -22.7, -22.9, -21.4, -4.6, -12.9, -19.4, -18.6, -17.9, -18.1, -17.9, -18.5, -17.7, -21.2, -22.1, -22.3, -19.7, -25.4},
        {-15.9, -16.8, -17.5, -16.5, -15.2, -15.1, -11.1, -11.3, -15.8, -19.3, -18.8, -18.8, -19.0, -19.5, -18.3, -18.3, -17.1, -17.6, -17.1, -17.5, -18.7, -14.6, -11.6, -15.1, -16.5, -18.0, -5.9, -9.2, -17.0, -20.9, -22.1, -20.1, -19.8, -23.9, -23.3, -22.5, -18.1, -11.6, -15.8, -23.3, -30.3, -21.4, -21.9, -20.0, -15.7, -13.5, -12.7, -14.5, -14.4, -15.3, -15.0, -11.8, -13.5, -15.8, -12.1, -11.1, -17.0, -19.2, -20.4, -23.8},
        {-13.0, -15.0, -16.6, -16.6, -19.3, -19.2, -18.5, -18.5, -15.0, -9.4, -15.3, -19.1, -19.2, -14.1, -17.9, -18.3, -19.1, -19.7, -20.1, -19.9, -19.3, -18.4, -19.3, -17.2, -11.1, -14.1, -15.9, -18.5, -11.9, -5.8, -14.7, -18.9, -21.3, -21.3, -20.4, -22.6, -21.1, -23.4, -24.8, -19.9, -28.6, -22.2, -21.2, -22.7, -23.1, -19.7, -17.4, -15.9, -15.3, -13.2, -12.7, -13.9, -14.6, -16.5, -16.7, -17.6, -14.4, -10.3, -15.3, -19.1}};

    /**
     * Fits a continuous envelope to every known RMS window. The music carrier is normalized
     * once globally; no per-window carrier normalization removes its internal dynamics.
     * The fitted knots interpolate smoothly in dB and preserve the measured window energies.
     */
    static short[] pcm(double[] levels, int kind) {
        short[] pcm = new short[levels.length * BIN * 2];
        double[] carrier = new double[levels.length * BIN];
        Random random = new Random(31);
        for (int f = 0; f < carrier.length; f++) {
            double t = f / (double) RATE, beat = t % .125;
            carrier[f] = switch (kind) {
                case 0 -> .55 * Math.sin(2 * Math.PI * 75 * t) * Math.exp(-beat * 18)
                        + .22 * (random.nextDouble() * 2 - 1) * Math.exp(-beat * 12)
                        + .13 * Math.sin(2 * Math.PI * 180 * t);
                case 1 -> (.55 * Math.sin(2 * Math.PI * 220 * t)
                        + .32 * Math.sin(2 * Math.PI * 277.18 * t)
                        + .24 * Math.sin(2 * Math.PI * 329.63 * t)
                        + .12 * Math.sin(2 * Math.PI * 440 * t))
                        * (.65 + .35 * Math.exp(-(t % .2) * 8));
                case 2 -> Math.tanh(2.5 * (Math.sin(2 * Math.PI * 110 * t)
                        + .5 * Math.sin(2 * Math.PI * 247 * t)
                        + .2 * (random.nextDouble() * 2 - 1)));
                default -> .7 * Math.sin(2 * Math.PI * 200 * t)
                        + .3 * Math.sin(2 * Math.PI * 300 * t)
                        + .16 * Math.sin(2 * Math.PI * 450 * t);
            };
        }
        double global = 0;
        for (double value : carrier) global += value * value;
        global = Math.sqrt(global / carrier.length);
        for (int f = 0; f < carrier.length; f++) carrier[f] /= global;
        double[] knots = levels.clone();
        for (int b = 0; b < knots.length; b++) {
            if (Double.isNaN(knots[b])) knots[b] = -120;
        }
        for (int pass = 0; pass < 160; pass++) {
            render(pcm, carrier, knots, levels);
            double error = 0;
            double[] change = new double[levels.length];
            for (int b = 0; b < levels.length; b++) {
                if (Double.isNaN(levels[b])) continue;
                double difference = levels[b] - level(pcm, b * BIN, BIN);
                change[b] = Math.max(-3, Math.min(3, difference * .85));
                error = Math.max(error, Math.abs(difference));
            }
            if (error < .025) return pcm;
            for (int b = 0; b < knots.length; b++) knots[b] += change[b];
        }
        throw new AssertionError("continuous envelope did not converge");
    }

    private static void render(short[] pcm, double[] carrier, double[] knots, double[] measured) {
        for (int f = 0; f < carrier.length; f++) {
            if (Double.isNaN(measured[f / BIN])) continue;
            double position = (f + .5) / BIN - .5;
            int left = (int) Math.floor(position);
            double t = position - left;
            int a = Math.max(0, left), b = Math.min(knots.length - 1, left + 1);
            // Missing observations cannot supply a level to the first known window.
            if (Double.isNaN(measured[a])) a = b;
            double db = knots[a] + (knots[b] - knots[a]) * t * t * (3 - 2 * t);
            int value = (int) Math.round(carrier[f] * 32768 * Math.pow(10, db / 20));
            value = Math.max(-32767, Math.min(32767, value));
            pcm[f * 2] = (short) value;
            pcm[f * 2 + 1] = (short) -value;
        }
    }

    static MusicJoinGain.Result estimate(short[] pcm, int tailMs) {
        return MusicJoinGain.estimate(Arrays.copyOf(pcm, JOIN * 2), JOIN,
                Arrays.copyOfRange(pcm, JOIN * 2, pcm.length), pcm.length / 2 - JOIN,
                2, RATE, RATE * tailMs / 1000, true);
    }

    static double reference(short[] pcm, int tailMs) {
        int tailBins = (RATE * tailMs / 1000 + BIN - 1) / BIN;
        double[] levels = new double[4];
        for (int i = 0; i < 4; i++) levels[i] = level(pcm, JOIN - (tailBins + 4 - i) * BIN, BIN);
        Arrays.sort(levels);
        return (levels[1] + levels[2]) / 2;
    }

    static short[] corrected(MusicJoinGain.Result result, short[] original) {
        if (!result.applied) return original.clone();
        short[] both = Arrays.copyOf(result.heldPcm, original.length);
        System.arraycopy(result.freshPcm, 0, both, result.heldPcm.length, result.freshPcm.length);
        return both;
    }

    static double level(short[] pcm, int from, int frames) {
        double energy = 0;
        for (int i = from * 2; i < (from + frames) * 2; i++) energy += (double) pcm[i] * pcm[i];
        return 10 * Math.log10(energy / (frames * 2 * 1073741824.0));
    }

    /** Every sample-aligned sliding window fully contained in the +/-200 ms interval. */
    static double[] bounds(short[] pcm, int windowMs) {
        int window = RATE * windowMs / 1000;
        int from = JOIN - RATE / 5, to = JOIN + RATE / 5;
        double energy = 0;
        for (int i = from * 2; i < (from + window) * 2; i++) energy += (double) pcm[i] * pcm[i];
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
        for (int f = from; f + window <= to; f++) {
            double level = 10 * Math.log10(energy / (window * 2 * 1073741824.0));
            min = Math.min(min, level);
            max = Math.max(max, level);
            if (f + window < to) for (int c = 0; c < 2; c++) {
                double old = pcm[f * 2 + c], fresh = pcm[(f + window) * 2 + c];
                energy += fresh * fresh - old * old;
            }
        }
        return new double[] {min, max};
    }
    /** Longest interval of 2 ms windows below -6 dB, centred within 20 ms of the join. */
    static double notch(short[] pcm, double reference) {
        int rate = MusicJoinMeasuredFixtures.RATE, join = MusicJoinMeasuredFixtures.JOIN;
        int window = rate * 2 / 1000;
        int from = join - rate / 50, to = join + rate / 50;
        double energy = 0;
        for (int i = from * 2; i < (from + window) * 2; i++) energy += (double) pcm[i] * pcm[i];
        double threshold = Math.pow(10, (reference - 6) / 10) * window * 2 * 1073741824.0;
        int longest = 0, count = 0;
        for (int f = from; f + window <= to; f++) {
            count = energy < threshold ? count + 1 : 0;
            longest = Math.max(longest, count);
            if (f + window < to) for (int c = 0; c < 2; c++) {
                double old = pcm[f * 2 + c], next = pcm[(f + window) * 2 + c];
                energy += next * next - old * old;
            }
        }
        return longest * 1000.0 / rate;
    }
}
