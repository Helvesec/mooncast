package tv.mooncast.receiver.playback;

import java.util.Arrays;
import java.util.Locale;

/** Fine measurements of PCM already captured by the output, on the diagnostic consumer. */
final class MusicJoinMetrics {
    private MusicJoinMetrics() {}

    static String summary(MusicJoinLog.Observation observation, int channels, int rate) {
        if (!observation.joined || !observation.correction.applied) return "";
        int join = observation.beforeCount / channels;
        int fresh = observation.afterCount / channels;
        int bin = rate / 50;
        int tailBins = (observation.correction.tailFrames + bin - 1) / bin;
        if (join < (tailBins + 4) * bin || fresh < rate / 5) {
            return "; fine join measurements unavailable (captured window incomplete)";
        }
        double[] energy = new double[join + fresh + 1];
        for (int f = 0; f < join + fresh; f++) {
            short[] pcm = f < join ? observation.before : observation.after;
            int at = (f < join ? f : f - join) * channels;
            energy[f + 1] = energy[f];
            for (int c = 0; c < channels; c++) energy[f + 1] += (double) pcm[at + c] * pcm[at + c];
        }
        double[] references = new double[4];
        for (int i = 0; i < 4; i++) references[i] = level(energy,
                join - (tailBins + 4 - i) * bin, bin, channels);
        Arrays.sort(references);
        double reference = (references[1] + references[2]) / 2;
        int first = join - rate / 5, end = join + rate / 5;
        double min20 = minimum(energy, first, end, bin, channels) - reference;
        double min2 = minimum(energy, first, end, rate * 2 / 1000, channels) - reference;
        int window = rate * 2 / 1000, longest = 0, count = 0;
        for (int f = join - bin; f + window <= join + bin; f++) {
            count = level(energy, f, window, channels) < reference - 6 ? count + 1 : 0;
            longest = Math.max(longest, count);
        }
        int oneMs = rate / 1000;
        double edge = level(energy, join, oneMs, channels)
                - level(energy, join - oneMs, oneMs, channels);
        StringBuilder blocks = new StringBuilder();
        for (int b = -8; b < 8; b++) {
            int from = join + b * rate / 200, to = join + (b + 1) * rate / 200;
            if (b > -8) blocks.append(b == 0 ? " | " : " ");
            blocks.append(decimal(level(energy, from, to - from, channels) - reference));
        }
        return "; captured heldRef " + decimal(reference) + " dBFS; minimum 20 ms "
                + decimal(min20) + " dB; minimum 2 ms " + decimal(min2)
                + " dB; notch 2 ms " + decimal(longest * 1000.0 / rate)
                + " ms; join edge 1 ms " + decimal(edge) + " dB; blocks 5 ms +/-40 ms ["
                + blocks + "] dB relative to captured heldRef";
    }

    private static double minimum(double[] energy, int first, int end, int window, int channels) {
        double minimum = Double.POSITIVE_INFINITY;
        for (int f = first; f + window <= end; f++) {
            minimum = Math.min(minimum, level(energy, f, window, channels));
        }
        return minimum;
    }

    private static double level(double[] energy, int from, int frames, int channels) {
        return 10 * Math.log10(Math.max(0, energy[from + frames] - energy[from])
                / (frames * channels * 1073741824.0));
    }

    static String decimal(double value) { return String.format(Locale.ROOT, "%.3f", value); }

    static String levels(double[] levels) {
        StringBuilder text = new StringBuilder();
        for (double value : levels) {
            if (text.length() > 0) text.append(' ');
            text.append(decimal(value));
        }
        return text.toString();
    }
}
