package tv.mooncast.receiver.playback;

/** Bounds every overlapping RMS window by reducing only the energy added by the gain. */
final class MusicJoinCeiling {
    private static final double LN_10 = Math.log(10);
    private static final double DB_PER_NEPER = 10 / LN_10;

    private MusicJoinCeiling() {}

    static void limit(double[] gains, short[] held, short[] fresh, int join, int channels,
            int rate, double reference) {
        int window = rate / 50;
        int first = Math.max(0, join - rate / 5);
        int end = Math.min(gains.length, join + rate * 260 / 1000);
        int last = end - window;
        double[] original = new double[end - first];
        double[] added = new double[original.length];
        for (int f = first; f < end; f++) {
            short[] pcm = f < join ? held : fresh;
            int at = f < join ? f : f - join;
            double energy = 0;
            for (int c = 0; c < channels; c++) {
                double sample = pcm[at * channels + c];
                energy += sample * sample;
            }
            original[f - first] = energy;
            added[f - first] = energy * Math.expm1(gains[f] * LN_10 / 10);
        }
        double limit = Math.pow(10, (reference + 2.95) / 10)
                * window * channels * 1073741824.0;
        double[] scale = new double[last - first + 1];
        double base = 0, extra = 0;
        for (int i = 0; i < window; i++) { base += original[i]; extra += added[i]; }
        for (int i = 0; i < scale.length; i++) {
            scale[i] = extra <= 0 || base + extra <= limit ? 1
                    : Math.max(0, (limit - base) / extra);
            if (i + window < original.length) {
                base += original[i + window] - original[i];
                extra += added[i + window] - added[i];
            }
        }
        // Each sample observes the smallest allowance of every window containing it.
        // A monotone deque computes this in linear time, independent of the window size.
        int[] deque = new int[scale.length];
        int head = 0, tail = 0;
        for (int i = 0; i < original.length; i++) {
            if (i < scale.length) {
                while (tail > head && scale[deque[tail - 1]] >= scale[i]) tail--;
                deque[tail++] = i;
            }
            while (tail > head && deque[head] < i - window + 1) head++;
            double allowance = scale[deque[head]];
            if (allowance < 1) gains[first + i] = DB_PER_NEPER
                    * Math.log1p(allowance * Math.expm1(gains[first + i] * LN_10 / 10));
        }
    }
}
