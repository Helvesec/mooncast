package tv.mooncast.receiver.playback;

/** Fine envelope knots only where a sender fade can approach zero at the join. */
final class MusicJoinBoundary {
    static final double SLEW_DB_PER_SECOND = 1764;
    private static final int WINDOW_MS = 40;

    private MusicJoinBoundary() {}

    static void refine(double[] gain, short[] held, int join, short[] fresh, int channels,
            int rate, double heldReference, double freshReference) {
        int bin = rate / 200; // 5 ms, eight independent energy measurements on each side.
        int frames = 8 * bin;
        side(gain, join - frames, held, join - frames, channels, bin, heldReference, false);
        side(gain, join, fresh, 0, channels, bin, freshReference, true);
    }

    private static void side(double[] gain, int offset, short[] pcm, int first, int channels,
            int bin, double reference, boolean rising) {
        double[] level = MusicJoinGain.levels(pcm, first, 8, bin, channels);
        MusicJoinGain.monotone(level, rising);
        double[] db = MusicJoinGain.correction(level, reference);
        for (int f = 0; f < 8 * bin; f++) {
            double point = (f + .5) / bin - .5;
            int left = (int) Math.floor(point);
            double t = point - left;
            double a = db[Math.max(0, left)], b = db[Math.min(7, left + 1)];
            double fine = a + (b - a) * t * t * (3 - 2 * t);
            // Join the coarse estimate over the outside 10 ms without a gain step.
            double blend = Math.min(1, (rising ? 8 * bin - 1 - f : f) / (2.0 * bin));
            blend = blend * blend * (3 - 2 * blend);
            gain[offset + f] += (fine - gain[offset + f]) * blend;
        }
    }

    /**
     * A truncated fade must not be raised into an audible edge against a fade from zero.
     * Match the corrected one-millisecond energies after the floor and ceiling passes.
     * First remove added gain from the louder side, then use any remaining headroom on
     * the quieter side. Never attenuate the source or exceed the 30 dB gain ceiling.
     * The two gains may differ at the join: it is the output envelope that must match.
     * Within either stream the existing slope bound still applies.
     */
    static void match(double[] gain, short[] held, short[] fresh, int join,
            int channels, int rate) {
        int window = Math.max(1, rate / 1000);
        double before = energy(held, join - window, gain, join - window, window, channels, 0);
        double after = energy(fresh, 0, gain, join, window, channels, 0);
        double ratio = Math.pow(10, 9.8 / 10);
        if (before <= after * ratio && after <= before * ratio) return;
        boolean heldHigh = before > after;
        short[] high = heldHigh ? held : fresh, low = heldHigh ? fresh : held;
        int highPcm = heldHigh ? join - window : 0;
        int lowPcm = heldHigh ? 0 : join - window;
        int highGain = heldHigh ? join - window : join;
        int lowGain = heldHigh ? join : join - window;
        double quiet = Math.min(before, after);
        double reduction = adjustment(high, highPcm, gain, highGain, window, channels,
                quiet * ratio, false);
        for (int f = highGain; f < highGain + window; f++) {
            gain[f] = Math.max(0, gain[f] - reduction);
        }
        spreadLower(gain, join, window, heldHigh, rate);
        double loud = energy(high, highPcm, gain, highGain, window, channels, 0);
        if (loud > quiet * ratio) {
            double addition = adjustment(low, lowPcm, gain, lowGain, window, channels,
                    loud / ratio, true);
            for (int f = lowGain; f < lowGain + window; f++) {
                gain[f] = Math.min(MusicJoinGain.MAX_DB, gain[f] + addition);
            }
            spreadHigher(gain, join, window, !heldHigh, rate);
        }
    }

    private static double adjustment(short[] pcm, int first, double[] gain, int offset,
            int frames, int channels, double target, boolean increase) {
        double low = 0, high = MusicJoinGain.MAX_DB;
        for (int i = 0; i < 32; i++) {
            double middle = (low + high) / 2;
            double actual = energy(pcm, first, gain, offset, frames, channels,
                    increase ? middle : -middle);
            if (increase ? actual < target : actual > target) low = middle;
            else high = middle;
        }
        return high;
    }

    private static double energy(short[] pcm, int first, double[] gain, int offset,
            int frames, int channels, double adjustment) {
        double sum = 0;
        for (int f = 0; f < frames; f++) {
            double db = Math.max(0, Math.min(MusicJoinGain.MAX_DB, gain[offset + f] + adjustment));
            double factor = Math.pow(10, db / 20);
            for (int c = 0; c < channels; c++) {
                long sample = Math.round(pcm[(first + f) * channels + c] * factor);
                sample = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, sample));
                sum += (double) sample * sample;
            }
        }
        return sum;
    }

    private static void spreadLower(double[] gain, int join, int window,
            boolean held, int rate) {
        if (held) for (int f = join - window - 1; f >= 0; f--) {
            double limit = gain[f + 1] + step(f + 1, join, rate);
            if (gain[f] <= limit) break;
            gain[f] = limit;
        } else for (int f = join + window; f < gain.length; f++) {
            double limit = gain[f - 1] + step(f, join, rate);
            if (gain[f] <= limit) break;
            gain[f] = limit;
        }
    }

    private static void spreadHigher(double[] gain, int join, int window,
            boolean held, int rate) {
        if (held) for (int f = join - window - 1; f >= 0; f--) {
            double limit = gain[f + 1] - step(f + 1, join, rate);
            if (gain[f] >= limit) break;
            gain[f] = limit;
        } else for (int f = join + window; f < gain.length; f++) {
            double limit = gain[f - 1] - step(f, join, rate);
            if (gain[f] >= limit) break;
            gain[f] = limit;
        }
    }

    /**
     * The inverse of a linear amplitude fade steepens near zero. The 40 ms region allows
     * 0.04 dB per frame at 44.1 kHz, at most 0.462% of the corrected sample. Knots remain
     * continuous, and the ordinary 0.01 dB/frame bound still holds outside that region.
     */
    static double step(int frame, int join, int rate) {
        return (Math.abs(frame - join) <= rate * WINDOW_MS / 1000
                ? SLEW_DB_PER_SECOND : MusicJoinGain.SLEW_DB_PER_SECOND) / rate;
    }
}
