package tv.mooncast.receiver.playback;

import java.util.Arrays;
import java.util.Locale;

/**
 * Inverts a pair of sender envelopes only within a separately established ordered pause.
 * This is intentionally not a classifier of musical intention: an instrument release and
 * attack with the same PCM have the same result. Run the complete fit on a worker thread.
 */
final class MusicJoinGain {
    static final double MAX_DB = 30;
    /**
     * At most 0.01 dB per frame at 44.1 kHz (one dB in 2.27 ms). A gain step therefore
     * contributes at most 0.116% of the corrected sample, under 38 PCM units even at full
     * scale. The bound scales with rate; MusicJoinBoundary defines the stronger local
     * slope needed by an amplitude fade approaching zero in the 40 ms beside the join.
     */
    static final double SLEW_DB_PER_SECOND = 441;
    private static final double MIN_DEPTH_DB = 12;
    private static final int BIN_MS = 20;
    private static final int REFERENCE_BINS = 4;

    static final class Result {
        final boolean applied;
        final String reason;
        final short[] heldPcm;
        final short[] freshPcm;
        final double[] heldGain;
        final double[] freshGain;
        final Ramp heldRamp;
        final Ramp freshRamp;
        final double maximumDb;
        final double[] originalFreshLevels;
        final double plateauStartMs;

        Result(String reason, short[] heldPcm, short[] freshPcm, double[] heldGain,
                double[] freshGain, Ramp heldRamp, Ramp freshRamp, double maximumDb) {
            this(reason, heldPcm, freshPcm, heldGain, freshGain, heldRamp, freshRamp, maximumDb,
                    new double[0], Double.NaN);
        }

        Result(String reason, short[] heldPcm, short[] freshPcm, double[] heldGain,
                double[] freshGain, Ramp heldRamp, Ramp freshRamp, double maximumDb,
                double[] originalFreshLevels, double plateauStartMs) {
            this.originalFreshLevels = originalFreshLevels;
            this.plateauStartMs = plateauStartMs;
            this.applied = reason == null;
            this.reason = reason;
            this.heldPcm = heldPcm;
            this.freshPcm = freshPcm;
            this.heldGain = heldGain;
            this.freshGain = freshGain;
            this.heldRamp = heldRamp;
            this.freshRamp = freshRamp;
            this.maximumDb = maximumDb;
        }

        String summary() {
            if (!applied) return "gain correction none (" + reason + ")" + measurements();
            return String.format(Locale.ROOT,
                    "gain correction applied; held ramp start %.1f ms duration %.1f ms depth %.1f dB; "
                    + "new ramp start %.1f ms duration %.1f ms depth %.1f dB; maximum gain %.2f dB",
                    heldRamp.startMs, heldRamp.durationMs, heldRamp.depthDb,
                    freshRamp.startMs, freshRamp.durationMs, freshRamp.depthDb, maximumDb);
        }

        String measurements() {
            if (heldRamp == null) return "";
            return "; references held " + measured(heldRamp.referenceDb) + " dBFS new "
                    + measured(freshRamp.referenceDb) + " dBFS; depths held "
                    + measured(heldRamp.depthDb) + " dB new " + measured(freshRamp.depthDb) + " dB";
        }

        private static String measured(double value) {
            return Double.isFinite(value)
                    ? String.format(Locale.ROOT, "%.1f", Math.abs(value) < .05 ? 0 : value) : "unavailable";
        }
    }

    static final class Ramp {
        final double startMs;
        final double durationMs;
        final double depthDb;
        final double referenceDb;

        Ramp(double startMs, double durationMs, double depthDb, double referenceDb) {
            this.startMs = startMs;
            this.durationMs = durationMs;
            this.depthDb = depthDb;
            this.referenceDb = referenceDb;
        }
    }

    /** Lengths are frames; a refused estimate keeps the caller's arrays untouched. */
    static Result estimate(short[] held, int heldFrames, short[] fresh, int freshFrames,
            int channels, int rate, int tailFrames, boolean acceptedPause) {
        if (channels < 1 || rate < 1000 || heldFrames < 0 || freshFrames < 0
                || heldFrames > held.length / channels || freshFrames > fresh.length / channels) {
            throw new IllegalArgumentException("PCM dimensions");
        }
        if (!acceptedPause) return refused("no accepted television PAUSE");
        double tailMs = tailFrames * 1000.0 / rate;
        if (tailMs < 150 || tailMs > 400) return refused("ordered tail outside 150..400 ms");
        int bin = rate * BIN_MS / 1000;
        int tailBins = (tailFrames + bin - 1) / bin;
        int heldBins = heldFrames / bin;
        int newBins = Math.min(20, freshFrames / bin);
        if (heldBins < tailBins + REFERENCE_BINS) return refused("held reference incomplete");
        if (newBins < 16) return refused("new plateau incomplete");
        int heldFirst = heldFrames - heldBins * bin;
        double[] before = levels(held, heldFirst, heldBins, bin, channels);
        double[] after = levels(fresh, 0, newBins, bin, channels);
        int tailAt = heldBins - tailBins;
        double heldRef = median(before, tailAt - REFERENCE_BINS, tailAt);
        if (heldRef < -70) return refused("reference too quiet", heldRef, Double.NaN, Double.NaN, Double.NaN);
        Plateau plateau = plateau(after);
        if (plateau == null) return refused("new plateau not established", heldRef, Double.NaN, Double.NaN, Double.NaN);
        double freshRef = Math.min(heldRef + 3, plateau.reference);
        if (freshRef < -70) return refused("reference too quiet", heldRef, freshRef, Double.NaN, Double.NaN);
        if (fallStartsBeforeTail(before, tailAt - REFERENCE_BINS, heldFirst, bin,
                heldFrames - tailFrames, heldRef)) {
            return refused("fall starts before ordered tail", heldRef, freshRef, Double.NaN, Double.NaN);
        }
        double[] falling = Arrays.copyOfRange(before, tailAt, heldBins);
        double[] rising = Arrays.copyOf(after, plateau.bins);
        monotone(falling, false);
        monotone(rising, true);
        double heldDepth = heldRef - falling[tailBins - 1];
        double freshDepth = freshRef - rising[0];
        if (heldDepth < MIN_DEPTH_DB) return refused("held fall below 12 dB", heldRef, freshRef, heldDepth, freshDepth);
        if (freshDepth < MIN_DEPTH_DB) return refused("new rise below 12 dB", heldRef, freshRef, heldDepth, freshDepth);
        if (rising[1] - rising[0] < .1 || rising[2] - rising[0] < 1) {
            return refused("new rise does not start at first frame", heldRef, freshRef, heldDepth, freshDepth);
        }
        if (falling[tailBins - 3] - falling[tailBins - 1] < 1) {
            return refused("fall does not end at held boundary", heldRef, freshRef, heldDepth, freshDepth);
        }
        int fallStart = 0;
        while (fallStart < tailBins - 1 && falling[fallStart] >= heldRef - 1) fallStart++;
        int riseEnd = 0;
        while (riseEnd < rising.length - 1 && rising[riseEnd] < freshRef - 1) riseEnd++;
        if (riseEnd < 2) return refused("new rise shorter than 40 ms", heldRef, freshRef, heldDepth, freshDepth);
        // Later bins may confirm the plateau, but the entrance gain ends within 240 ms.
        riseEnd = Math.min(riseEnd, 11);
        double[] gains = new double[heldFrames + freshFrames];
        double[] fallDb = correction(falling, heldRef);
        double[] riseDb = correction(rising, freshRef);
        int start = heldFrames - tailBins * bin;
        interpolate(gains, start, tailBins * bin, fallDb, bin, false);
        interpolate(gains, heldFrames, Math.min(freshFrames, rising.length * bin), riseDb, bin, true);
        // A later musical dip is not part of the sender's entrance ramp. The slope passes
        // make a continuous return to unity within this detected support.
        Arrays.fill(gains, heldFrames + (riseEnd + 1) * bin, gains.length, 0);
        int fallFirst = Math.max(heldFrames - tailFrames, start + fallStart * bin);
        MusicJoinBoundary.refine(gains, held, heldFrames, fresh, channels, rate, heldRef, freshRef);
        Arrays.fill(gains, 0, fallFirst, 0);
        // Both passes only lower excessive gains; never invent gain before the allowed tail.
        limitSlope(gains, rate, heldFrames);
        ceiling(gains, held, heldFrames, channels, 0, heldFirst, heldBins, bin, heldRef);
        ceiling(gains, fresh, freshFrames, channels, heldFrames, 0, newBins, bin, heldRef);
        limitSlope(gains, rate, heldFrames);
        // Support the accepted envelope against its own reference on each side. A
        // quieter return keeps its level; the held reference must not lift it above
        // its established fresh plateau. Support, dates and original samples are unchanged.
        for (int pass = 0; pass < 2; pass++) {
            MusicJoinFloor.restore(gains, held, fresh, heldFrames, channels, rate, heldRef, freshRef,
                    fallFirst, heldFrames + (riseEnd + 1) * bin);
            limitSlope(gains, rate, heldFrames);
            MusicJoinCeiling.limit(gains, held, fresh, heldFrames, channels, rate, heldRef);
            limitSlope(gains, rate, heldFrames);
        }
        MusicJoinBoundary.match(gains, held, fresh, heldFrames, channels, rate);
        short[] correctedHeld = apply(held, heldFrames, channels, gains, 0);
        short[] correctedFresh = apply(fresh, freshFrames, channels, gains, heldFrames);
        double maximum = 0;
        for (double gain : gains) maximum = Math.max(maximum, gain);
        return new Result(null, correctedHeld, correctedFresh,
                Arrays.copyOfRange(gains, 0, heldFrames),
                Arrays.copyOfRange(gains, heldFrames, gains.length),
                new Ramp(-(heldFrames - fallFirst) * 1000.0 / rate,
                        (heldFrames - fallFirst) * 1000.0 / rate, heldDepth, heldRef),
                new Ramp(0, (riseEnd + 1) * BIN_MS, freshDepth, freshRef), maximum,
                after, (plateau.bins - 3) * BIN_MS);
    }

    private static Result refused(String reason) {
        return new Result(reason, null, null, null, null, null, null, 0);
    }

    private static Result refused(String reason, double heldRef, double freshRef,
            double heldDepth, double freshDepth) {
        return new Result(reason, null, null, null, null,
                new Ramp(Double.NaN, Double.NaN, heldDepth, heldRef),
                new Ramp(Double.NaN, Double.NaN, freshDepth, freshRef), 0);
    }

    private record Plateau(double reference, int bins) {}

    /** Pool the reference and tail together before locating the first -3 dB crossing. */
    private static boolean fallStartsBeforeTail(double[] before, int first, int offset,
            int bin, int boundary, double reference) {
        double[] fitted = Arrays.copyOfRange(before, first, before.length);
        monotone(fitted, false);
        double threshold = reference - 3;
        for (int i = 0; i < fitted.length; i++) {
            if (fitted[i] >= threshold) continue;
            double crossing = offset + (first + i + .5) * bin;
            if (i > 0) crossing -= bin * (threshold - fitted[i]) / (fitted[i - 1] - fitted[i]);
            return crossing < boundary;
        }
        return false;
    }

    /**
     * Look for the end of the initial rise, before a later musical attack. A 60 ms
     * plateau must both fit within 3 dB and rise at less than half the initial slope:
     * a single-slope crescendo is therefore not an entrance envelope. A two-slope
     * crescendo is indistinguishable from a sender entrance and remains accepted.
     * Candidate windows start at 100..240 ms. Their continuation guard reads one
     * further bin, through 320 ms, to confirm that the rise has slowed.
     */
    private static Plateau plateau(double[] after) {
        double initialSlope = (after[2] - after[0]) / 2;
        Plateau best = null;
        for (int first = 5; first <= 12 && first + 2 < after.length; first++) {
            double low = Math.min(after[first], Math.min(after[first + 1], after[first + 2]));
            double high = Math.max(after[first], Math.max(after[first + 1], after[first + 2]));
            if (high - low > 3 || (after[first + 2] - after[first]) / 2 > initialSlope / 2) {
                // One near-threshold trio may contain ordinary texture. Keep looking
                // through it; a distinct attack still closes the established plateau.
                if (best != null && (high - low > 3.5
                        || (after[first + 2] - after[first]) / 2 > initialSlope / 2)) break;
                continue;
            }
            // A still rising trio followed by the same gradual rise is not a plateau.
            // A separate, steeper attack is allowed after an established plateau.
            double continuation = first + 3 < after.length ? after[first + 3] - after[first + 2] : 0;
            if (after[first + 2] - after[first] > 1 && continuation > 1 && continuation < 4) continue;
            double reference = median(after, first, first + 3);
            Plateau candidate = new Plateau(reference, first + 3);
            if (best == null || reference > best.reference) best = candidate;
        }
        return best;
    }

    static double[] levels(short[] pcm, int first, int count, int bin, int channels) {
        double[] levels = new double[count];
        for (int i = 0; i < count; i++) {
            double sum = 0;
            int end = (first + (i + 1) * bin) * channels;
            for (int at = (first + i * bin) * channels; at < end; at++) {
                sum += (double) pcm[at] * pcm[at];
            }
            levels[i] = sum == 0 ? -120 : 10 * Math.log10(sum / (bin * channels * 1073741824.0));
        }
        return levels;
    }

    private static double median(double[] values, int from, int to) {
        double[] sorted = Arrays.copyOfRange(values, from, to);
        Arrays.sort(sorted);
        return (sorted[(sorted.length - 1) / 2] + sorted[sorted.length / 2]) / 2;
    }

    /** Equal-weight isotonic regression pools local musical reversals instead of following them. */
    static void monotone(double[] values, boolean increasing) {
        double[] means = new double[values.length];
        int[] counts = new int[values.length];
        int blocks = 0;
        for (double value : values) {
            means[blocks] = increasing ? value : -value;
            counts[blocks++] = 1;
            while (blocks > 1 && means[blocks - 2] > means[blocks - 1]) {
                int total = counts[blocks - 2] + counts[blocks - 1];
                means[blocks - 2] = (means[blocks - 2] * counts[blocks - 2]
                        + means[blocks - 1] * counts[blocks - 1]) / total;
                counts[blocks - 2] = total;
                blocks--;
            }
        }
        int at = 0;
        for (int block = 0; block < blocks; block++) {
            for (int j = 0; j < counts[block]; j++) {
                values[at++] = increasing ? means[block] : -means[block];
            }
        }
    }

    static double[] correction(double[] envelope, double reference) {
        double[] gain = new double[envelope.length];
        for (int i = 0; i < gain.length; i++) gain[i] = Math.min(MAX_DB, Math.max(0, reference - envelope[i]));
        return gain;
    }

    /** Cubic smoothstep between the bin centres; derivative is zero at each knot. */
    private static void interpolate(double[] gain, int offset, int frames, double[] db,
            int bin, boolean rising) {
        for (int i = 0; i < frames; i++) {
            double position = (i + .5) / bin - .5;
            int left = (int) Math.floor(position);
            double t = position - left;
            double a = left < 0 ? (rising ? db[0] : 0) : db[Math.min(left, db.length - 1)];
            double b = left + 1 >= db.length ? (rising ? 0 : db[db.length - 1]) : db[left + 1];
            gain[offset + i] = a + (b - a) * t * t * (3 - 2 * t);
        }
    }

    private static void limitSlope(double[] gain, int rate, int join) {
        for (int i = 1; i < gain.length; i++) {
            gain[i] = Math.min(gain[i], gain[i - 1] + MusicJoinBoundary.step(i, join, rate));
        }
        for (int i = gain.length - 2; i >= 0; i--) {
            gain[i] = Math.min(gain[i], gain[i + 1] + MusicJoinBoundary.step(i + 1, join, rate));
        }
    }

    /** Limits added gain per bin; existing musical peaks are never attenuated. */
    private static void ceiling(double[] gain, short[] pcm, int frames, int channels,
            int gainOffset, int first, int bins, int bin, double reference) {
        for (int b = 0; b < bins; b++) {
            int begin = first + b * bin;
            int end = Math.min(frames, begin + bin);
            double energy = 0;
            for (int f = begin; f < end; f++) {
                double factor = Math.pow(10, gain[gainOffset + f] / 20);
                for (int c = 0; c < channels; c++) {
                    double sample = pcm[f * channels + c] * factor;
                    energy += sample * sample;
                }
            }
            double db = 10 * Math.log10(energy / ((end - begin) * channels * 1073741824.0));
            double excess = Math.max(0, db - reference - 2.95);
            if (excess > 0) for (int f = begin; f < end; f++) {
                gain[gainOffset + f] = Math.max(0, gain[gainOffset + f] - excess);
            }
        }
    }

    private static short[] apply(short[] source, int frames, int channels, double[] gain, int offset) {
        short[] pcm = Arrays.copyOf(source, frames * channels);
        for (int f = 0; f < frames; f++) {
            double factor = Math.pow(10, gain[offset + f] / 20);
            for (int c = 0; c < channels; c++) {
                int at = f * channels + c;
                pcm[at] = (short) Math.max(Short.MIN_VALUE,
                        Math.min(Short.MAX_VALUE, Math.round(source[at] * factor)));
            }
        }
        return pcm;
    }
}
