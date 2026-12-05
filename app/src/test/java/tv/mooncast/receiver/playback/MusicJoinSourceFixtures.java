package tv.mooncast.receiver.playback;

import java.util.Random;

/** Music carriers normalized once globally, before applying any sender fade. */
final class MusicJoinSourceFixtures {
    private static final int RATE = MusicJoinMeasuredFixtures.RATE;
    private static final int BIN = MusicJoinMeasuredFixtures.BIN;
    private MusicJoinSourceFixtures() {}

    static double[] carrier(int kind, int phaseMs, int frames) {
        double[] carrier = new double[frames];
        Random random = new Random(31);
        double energy = 0;
        for (int f = 0; f < frames; f++) {
            double t = f / (double) RATE + phaseMs / 1000.0, beat = t % .125;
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
            energy += carrier[f] * carrier[f];
        }
        double rms = Math.sqrt(energy / frames);
        for (int f = 0; f < frames; f++) carrier[f] /= rms;
        return carrier;
    }

    static short[] flat(int kind, int phaseMs, double db) {
        double[] carrier = carrier(kind, phaseMs, 60 * BIN);
        short[] pcm = new short[carrier.length * 2];
        double level = 32768 * Math.pow(10, db / 20);
        for (int f = 0; f < carrier.length; f++) {
            int sample = (int) Math.round(carrier[f] * level);
            pcm[f * 2] = (short) sample;
            pcm[f * 2 + 1] = (short) -sample;
        }
        return pcm;
    }
}
