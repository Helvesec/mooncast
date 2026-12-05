package tv.mooncast.receiver.playback;

/** Restores low sliding windows only inside an already accepted pair of sender ramps. */
final class MusicJoinFloor {
    private MusicJoinFloor() {}

    static void restore(double[] gains, short[] held, short[] fresh, int join, int channels,
            int rate, double reference, double freshReference, int from, int to) {
        int window = rate / 50;
        int first = Math.max(0, join - rate / 5);
        int end = Math.min(gains.length, join + rate * 260 / 1000);
        double[] energy = new double[end - first];
        for (int f = first; f < end; f++) {
            short[] pcm = f < join ? held : fresh;
            int at = f < join ? f : f - join;
            double sum = 0;
            for (int c = 0; c < channels; c++) {
                double sample = pcm[at * channels + c];
                sum += sample * sample;
            }
            energy[f - first] = sum * Math.pow(10, gains[f] / 10);
        }
        double floor = Math.pow(10, (reference - 5.5) / 10)
                * window * channels * 1073741824.0;
        double[] needed = new double[energy.length - window + 1];
        double sum = 0;
        for (int i = 0; i < window; i++) sum += energy[i];
        for (int i = 0; i < needed.length; i++) {
            needed[i] = sum >= floor ? 0 : sum <= 0 ? MusicJoinGain.MAX_DB
                    : 10 * Math.log10(floor / sum);
            if (i + window < energy.length) sum += energy[i + window] - energy[i];
        }
        double freshAdjustment = Math.min(0, freshReference - 2.5 - (reference - 5.5));
        int[] deque = new int[needed.length];
        int head = 0, tail = 0;
        for (int i = 0; i < energy.length; i++) {
            if (i < needed.length) {
                while (tail > head && needed[deque[tail - 1]] <= needed[i]) tail--;
                deque[tail++] = i;
            }
            while (tail > head && deque[head] < i - window + 1) head++;
            int frame = first + i;
            if (frame >= from && frame < to) {
                gains[frame] = Math.min(MusicJoinGain.MAX_DB, gains[frame]
                        + Math.max(0, needed[deque[head]] + (frame >= join ? freshAdjustment : 0)));
            }
        }
    }
}
