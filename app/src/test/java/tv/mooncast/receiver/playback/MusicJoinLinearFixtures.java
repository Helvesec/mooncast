package tv.mooncast.receiver.playback;


/** An independent reconstruction with an explicit zero on both sides of the join. */
final class MusicJoinLinearFixtures {
    private static final int RATE = MusicJoinMeasuredFixtures.RATE;
    private static final int BIN = MusicJoinMeasuredFixtures.BIN;
    private static final int JOIN = MusicJoinMeasuredFixtures.JOIN;
    private MusicJoinLinearFixtures() {}

    static short[] pcm(int fixture, int kind) {
        double[] measured = MusicJoinMeasuredFixtures.ORDERED[fixture];
        double[] knots = measured.clone();
        double[] carrier = MusicJoinSourceFixtures.carrier(kind, 0, measured.length * BIN);
        short[] pcm = new short[carrier.length * 2];
        int out = MusicJoinMeasuredFixtures.TAIL_MS[fixture];
        // RMS of the first 20 ms of a linear amplitude ramp is 20 / sqrt(3) / duration.
        // Estimate its duration from the observed start and the established entrance level.
        double[] plateauDb = {-28.9, -25.9, -19.3, -20.7, -16.7};
        double in = 20 / Math.sqrt(3) * Math.pow(10, (plateauDb[fixture] - measured[40]) / 20);
        for (int b = 0; b < knots.length; b++) {
            if (Double.isNaN(knots[b])) { knots[b] = -120; continue; }
            double ms = (b + .5) * 20 - 800;
            double fade = Math.min(1, ms < 0 ? -ms / out : ms / in);
            knots[b] -= 20 * Math.log10(fade);
        }
        for (int pass = 0; pass < 200; pass++) {
            render(pcm, carrier, knots, measured, out, in);
            double error = 0;
            double[] changes = new double[knots.length];
            for (int b = 0; b < knots.length; b++) {
                if (Double.isNaN(measured[b])) continue;
                double difference = measured[b] - MusicJoinMeasuredFixtures.level(pcm, b * BIN, BIN);
                error = Math.max(error, Math.abs(difference));
                changes[b] = Math.max(-3, Math.min(3, difference * .85));
            }
            if (error < .025) return pcm;
            for (int b = 0; b < knots.length; b++) knots[b] += changes[b];
        }
        throw new AssertionError("zero-at-join envelope did not converge");
    }

    private static void render(short[] pcm, double[] carrier, double[] knots,
            double[] measured, double out, double in) {
        for (int f = 0; f < carrier.length; f++) {
            if (Double.isNaN(measured[f / BIN])) continue;
            double point = (f + .5) / BIN - .5;
            int left = (int) Math.floor(point);
            double t = point - left;
            int a = Math.max(0, left), b = Math.min(knots.length - 1, left + 1);
            if (Double.isNaN(measured[a])) a = b;
            double db = knots[a] + (knots[b] - knots[a]) * t * t * (3 - 2 * t);
            double ms = (f - JOIN) * 1000.0 / RATE;
            double fade = Math.min(1, ms < 0 ? -ms / out : ms / in);
            int sample = (int) Math.round(carrier[f] * 32768 * Math.pow(10, db / 20) * fade);
            sample = Math.max(-32767, Math.min(32767, sample));
            pcm[f * 2] = (short) sample;
            pcm[f * 2 + 1] = (short) -sample;
        }
    }

}
