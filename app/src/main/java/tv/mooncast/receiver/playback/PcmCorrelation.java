package tv.mooncast.receiver.playback;

import java.util.Arrays;

/** Full-window, channel-centred PCM correlation at every possible frame displacement. */
final class PcmCorrelation {
    /** The offset of the probe's best match from the end of the preceding PCM. */
    record Match(int lagFrames, double score) {}

    private PcmCorrelation() {}

    static Match compare(short[] before, short[] probe, int channels) {
        int frames = before.length / channels;
        int window = probe.length / channels;
        if (window < 2 || frames < window) return new Match(0, Double.NaN);
        boolean varying = false;
        for (int at = channels; at < probe.length; at++) {
            if (probe[at] != probe[at % channels]) { varying = true; break; }
        }
        if (!varying) return new Match(0, Double.NaN);
        int size = 1;
        while (size < frames + window - 1) size *= 2;
        double[] real = new double[size];
        double[] imaginary = new double[size];
        double[] productsReal = new double[size];
        double[] productsImaginary = new double[size];
        double[] xSum = new double[channels];
        double[] xSquares = new double[channels];
        double[] ySum = new double[channels];
        double yVariance = 0;
        for (int channel = 0; channel < channels; channel++) {
            Arrays.fill(real, 0);
            Arrays.fill(imaginary, 0);
            // Pearson is invariant to these offsets. Removing them before the FFT also
            // preserves precision for quiet variation on a large DC level.
            for (int frame = 0; frame < frames; frame++) {
                real[frame] = before[frame * channels + channel] - before[channel];
            }
            double ySquares = 0;
            for (int frame = 0; frame < window; frame++) {
                double y = probe[frame * channels + channel] - probe[channel];
                imaginary[window - frame - 1] = y;
                ySum[channel] += y;
                ySquares += y * y;
                double x = real[frame];
                xSum[channel] += x;
                xSquares[channel] += x * x;
            }
            yVariance += ySquares - ySum[channel] * ySum[channel] / window;
            // Two real transforms share one complex FFT: real(before) + i * reversed(probe).
            transform(real, imaginary, false);
            for (int at = 0; at < size; at++) {
                int mirror = (size - at) % size;
                double ar = (real[at] + real[mirror]) * 0.5;
                double ai = (imaginary[at] - imaginary[mirror]) * 0.5;
                double br = (imaginary[at] + imaginary[mirror]) * 0.5;
                double bi = (real[mirror] - real[at]) * 0.5;
                productsReal[at] += ar * br - ai * bi;
                productsImaginary[at] += ar * bi + ai * br;
            }
        }
        if (yVariance <= 0) return new Match(0, Double.NaN);
        transform(productsReal, productsImaginary, true);
        int best = -1;
        double bestScore = Double.NaN;
        for (int at = 0; at <= frames - window; at++) {
            double covariance = productsReal[at + window - 1];
            double xVariance = 0;
            for (int channel = 0; channel < channels; channel++) {
                covariance -= xSum[channel] * ySum[channel] / window;
                xVariance += xSquares[channel] - xSum[channel] * xSum[channel] / window;
            }
            if (xVariance > 0) {
                double score = Math.max(-1, Math.min(1,
                        covariance / Math.sqrt(xVariance * yVariance)));
                // Periodic content can give equivalent matches: prefer the nearest one.
                if (best < 0 || Math.abs(score) >= Math.abs(bestScore) - 1e-10) {
                    best = at;
                    bestScore = score;
                }
            }
            if (at == frames - window) break;
            for (int channel = 0; channel < channels; channel++) {
                double leaving = before[at * channels + channel] - before[channel];
                double entering = before[(at + window) * channels + channel] - before[channel];
                xSum[channel] += entering - leaving;
                xSquares[channel] += entering * entering - leaving * leaving;
            }
        }
        return new Match(best < 0 ? 0 : best - frames, bestScore);
    }

    /** Iterative radix-two FFT; the inverse includes division by the transform length. */
    private static void transform(double[] real, double[] imaginary, boolean inverse) {
        int size = real.length;
        for (int at = 1, reversed = 0; at < size; at++) {
            int bit = size >> 1;
            while ((reversed & bit) != 0) {
                reversed ^= bit;
                bit >>= 1;
            }
            reversed ^= bit;
            if (at < reversed) {
                double value = real[at];
                real[at] = real[reversed];
                real[reversed] = value;
                value = imaginary[at];
                imaginary[at] = imaginary[reversed];
                imaginary[reversed] = value;
            }
        }
        for (int width = 2; width <= size; width *= 2) {
            double angle = (inverse ? 2 : -2) * Math.PI / width;
            double stepReal = Math.cos(angle);
            double stepImaginary = Math.sin(angle);
            int half = width / 2;
            for (int from = 0; from < size; from += width) {
                double rootReal = 1;
                double rootImaginary = 0;
                for (int i = 0; i < half; i++) {
                    int left = from + i;
                    int right = left + half;
                    double r = rootReal * real[right] - rootImaginary * imaginary[right];
                    double im = rootReal * imaginary[right] + rootImaginary * real[right];
                    real[right] = real[left] - r;
                    imaginary[right] = imaginary[left] - im;
                    real[left] += r;
                    imaginary[left] += im;
                    double nextRootReal = rootReal * stepReal - rootImaginary * stepImaginary;
                    rootImaginary = rootReal * stepImaginary + rootImaginary * stepReal;
                    rootReal = nextRootReal;
                }
            }
        }
        if (inverse) {
            for (int at = 0; at < size; at++) {
                real[at] /= size;
                imaginary[at] /= size;
            }
        }
    }
}
