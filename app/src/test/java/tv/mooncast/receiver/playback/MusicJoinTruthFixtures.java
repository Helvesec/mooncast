package tv.mooncast.receiver.playback;

import java.util.Arrays;

/** Synthetic sources retained before applying any sender envelope. */
final class MusicJoinTruthFixtures {
    static final int RATE = MusicJoinMeasuredFixtures.RATE;
    static final int JOIN = MusicJoinMeasuredFixtures.JOIN;
    static final int BIN = MusicJoinMeasuredFixtures.BIN;

    private MusicJoinTruthFixtures() {}

    static double[] sourceEnvelope(int index) {
        if (index < 10) {
            double[] levels = MusicJoinMeasuredFixtures.SHORT[index].clone();
            double[] neighbours = {levels[35], levels[36], levels[37],
                    levels[42], levels[43], levels[44]};
            Arrays.sort(neighbours);
            Arrays.fill(levels, 38, 42, (neighbours[2] + neighbours[3]) / 2);
            return levels;
        }
        double[] levels = new double[60];
        for (int b = 0; b < levels.length; b++) {
            // A struck note with a natural decay; a quieter repeating drum envelope.
            levels[b] = index == 10 ? -16 - (b % 12) * 1.1
                    : -20 + 5 * Math.exp(-(b % 7) / 1.3);
        }
        return levels;
    }

    static short[] original(int envelope, int kind, int phaseMs) {
        double[] levels = sourceEnvelope(envelope);
        double[] carrier = MusicJoinSourceFixtures.carrier(kind, phaseMs, levels.length * BIN);
        short[] original = new short[carrier.length * 2];
        for (int f = 0; f < carrier.length; f++) {
            double point = (f + .5) / BIN - .5;
            int left = (int) Math.floor(point);
            double t = point - left;
            int a = Math.max(0, left), b = Math.min(levels.length - 1, left + 1);
            double db = levels[a] + (levels[b] - levels[a]) * t * t * (3 - 2 * t);
            int sample = (int) Math.round(carrier[f] * 32768 * Math.pow(10, db / 20));
            sample = Math.max(-32767, Math.min(32767, sample));
            original[f * 2] = (short) sample;
            original[f * 2 + 1] = (short) -sample;
        }
        return original;
    }

    static short[] fades(short[] original, double outMs, double inMs) {
        short[] faded = original.clone();
        for (int f = 0; f < original.length / 2; f++) {
            double ms = (f - JOIN) * 1000.0 / RATE;
            double factor = Math.min(1, ms < 0 ? -ms / outMs : ms / inMs);
            for (int c = 0; c < 2; c++) faded[f * 2 + c] =
                    (short) Math.round(original[f * 2 + c] * factor);
        }
        return faded;
    }

    /** Every sample-aligned window, measured against the same window before the fade. */
    static Error error(short[] corrected, short[] original) {
        int from = JOIN - RATE / 5, end = JOIN + RATE * 260 / 1000;
        double actual = 0, expected = 0;
        for (int f = from; f < from + BIN; f++) {
            actual += energy(corrected, f);
            expected += energy(original, f);
        }
        double high = -120, low = 120;
        int excess = 0, deficit = 0, count = 0;
        for (int f = from; f + BIN <= end; f++) {
            double difference = 10 * Math.log10(Math.max(1, actual) / Math.max(1, expected));
            high = Math.max(high, difference);
            low = Math.min(low, difference);
            if (difference >= 6) excess++;
            if (difference < -6) deficit++;
            count++;
            if (f + BIN < end) {
                actual += energy(corrected, f + BIN) - energy(corrected, f);
                expected += energy(original, f + BIN) - energy(original, f);
            }
        }
        return new Error(high, low, excess, deficit, count);
    }

    static double energy(short[] pcm, int frame) {
        return (double) pcm[frame * 2] * pcm[frame * 2]
                + (double) pcm[frame * 2 + 1] * pcm[frame * 2 + 1];
    }

    record Error(double excessDb, double deficitDb, int excessWindows,
            int deficitWindows, int windows) {}
}
