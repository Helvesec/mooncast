package tv.mooncast.receiver.playback;

import java.util.Arrays;

/** Separate envelopes on either side: interpolation never crosses the join. */
final class MusicJoinEdgeFixtures {
    static final int RATE = MusicJoinMeasuredFixtures.RATE;
    static final int JOIN = MusicJoinMeasuredFixtures.JOIN;
    static final int MILLISECOND = RATE / 1000;

    private MusicJoinEdgeFixtures() {}

    static short[] carrier(int kind) {
        double[] flat = new double[90];
        Arrays.fill(flat, -20);
        return MusicJoinMeasuredFixtures.pcm(flat, kind);
    }

    static short[] cut(short[] carrier, int phaseMs, int cutMs, int enteredMs) {
        short[] pcm = new short[60 * MusicJoinMeasuredFixtures.BIN * 2];
        int phase = RATE * phaseMs / 1000;
        for (int f = 0; f < pcm.length / 2; f++) {
            double ms = (f - JOIN) * 1000.0 / RATE;
            double factor = Math.min(1, ms < 0 ? (-ms + cutMs) / 229 : (ms + enteredMs) / 136);
            for (int c = 0; c < 2; c++) {
                pcm[f * 2 + c] = (short) Math.round(carrier[(f + phase) * 2 + c] * factor);
            }
        }
        return pcm;
    }

    static short[] measuredHeld(short[] carrier, short[] measured, int phaseMs) {
        short[] pcm = cut(carrier, phaseMs, 20, 0);
        System.arraycopy(measured, 0, pcm, 0, JOIN * 2);
        for (int i = JOIN * 2; i < pcm.length; i++) {
            pcm[i] = (short) Math.round(pcm[i] * Math.pow(10, -8.9 / 20));
        }
        return pcm;
    }

    static double edge(short[] pcm) {
        return Math.abs(MusicJoinMeasuredFixtures.level(pcm, JOIN - MILLISECOND, MILLISECOND)
                - MusicJoinMeasuredFixtures.level(pcm, JOIN, MILLISECOND));
    }

    /** Best possible RMS difference with unchanged sign, no attenuation and a 30 dB cap. */
    static double minimumPossibleEdge(short[] pcm) {
        double before = MusicJoinMeasuredFixtures.level(pcm, JOIN - MILLISECOND, MILLISECOND);
        double after = MusicJoinMeasuredFixtures.level(pcm, JOIN, MILLISECOND);
        short[] boosted = pcm.clone();
        int first = before > after ? JOIN : JOIN - MILLISECOND;
        for (int f = first; f < first + MILLISECOND; f++) for (int c = 0; c < 2; c++) {
            int at = f * 2 + c;
            boosted[at] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE,
                    Math.round(pcm[at] * Math.pow(10, 30 / 20.0))));
        }
        double low = MusicJoinMeasuredFixtures.level(boosted, first, MILLISECOND);
        return Math.max(0, Math.max(before, after) - low);
    }
}
