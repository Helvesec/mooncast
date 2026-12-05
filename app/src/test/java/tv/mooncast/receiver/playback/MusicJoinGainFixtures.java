package tv.mooncast.receiver.playback;

import java.util.Arrays;
import java.util.Random;

/** Truncated fade witnesses; complete measured windows are covered by MusicJoinMeasuredFixtures. */
final class MusicJoinGainFixtures {
    static final int RATE = 44100, BIN = RATE / 50, HELD = RATE;
    static final int[] IDS = {1, 4, 5, 6, 7};
    static final double[] REF = {-28.7, -23.2, -16.8, -17.1, -17.2};
    static final double[][] TAIL = {
        {-28.8,-33.1,-34.2,-36.1,-38.6,-43.4},
        {-25.6,-28,-28.6,-30.8,-31,-32.5,-34.8,-37.9,-42,-50.2},
        {-22.4,-24.1,-26.7,-31,-34.9,-44.1},
        {-21.5,-22.4,-26.7,-27.2,-29.4,-32.2,-31.4,-36.6,-43.5},
        {-19.4,-22.7,-25.4,-25.4,-28.3,-32,-36.1,-43.3}};
    static final double[][] HEAD = {
        {-50.9,-41.3,-37.7,-35,-33.3,-32.1,-30.2},
        {-49.6,-41.3,-35.6,-33.5,-31.7,-30.8,-30},
        {-39.7,-35.2,-29.5,-25.8,-26.4,-24.4},
        {-47.4,-39.9,-36.2,-33.3,-28.7,-22.1},
        {-43.1,-33.4,-28.9,-26.3,-25.2,-23.8}};

    static double[] envelope(int fixture) {
        double[] bins = new double[80];
        Arrays.fill(bins, REF[fixture]);
        System.arraycopy(TAIL[fixture], 0, bins, 50-TAIL[fixture].length, TAIL[fixture].length);
        System.arraycopy(HEAD[fixture], 0, bins, 50, HEAD[fixture].length);
        return bins;
    }
    static short[] pcm(double[] bins, int kind, boolean trackChange) {
        double[] values = new double[bins.length*BIN];
        Random random = new Random(31);
        for (int i=0; i<values.length; i++) {
            double t=i/(double)RATE, beat=t%.125;
            if (trackChange && i >= HELD) t *= 1.1892;
            values[i] = switch(kind) {
                case 0 -> .55*Math.sin(2*Math.PI*75*t)*Math.exp(-beat*18)
                    + .22*(random.nextDouble()*2-1)*Math.exp(-beat*12)
                    + .13*Math.sin(2*Math.PI*180*t);
                case 1 -> (.55*Math.sin(2*Math.PI*220*t)+.32*Math.sin(2*Math.PI*277.18*t)
                    +.24*Math.sin(2*Math.PI*329.63*t)+.12*Math.sin(2*Math.PI*440*t))
                    *(.65+.35*Math.exp(-(t%.2)*8));
                case 2 -> Math.tanh(2.5*(Math.sin(2*Math.PI*110*t)
                    +.5*Math.sin(2*Math.PI*247*t)+.2*(random.nextDouble()*2-1)));
                default -> .7*Math.sin(2*Math.PI*200*t)+.3*Math.sin(2*Math.PI*300*t)
                    +.16*Math.sin(2*Math.PI*450*t);
            };
        }
        short[] pcm = new short[values.length*2];
        for (int b=0; b<bins.length; b++) {
            double energy=0;
            for (int f=0; f<BIN; f++) energy += Math.pow(values[b*BIN+f],2);
            double factor=32768*Math.pow(10,bins[b]/20)/Math.sqrt(energy/BIN);
            for (int f=0; f<BIN; f++) {
                int at=b*BIN+f;
                pcm[2*at]=(short)Math.round(values[at]*factor);
                pcm[2*at+1]=(short)(1-pcm[2*at]); // Never a digitally silent stereo frame.
            }
        }
        // Keep the existing initial output bend observable in this simulated sink.
        for (int i=0; i<RATE*5/1000; i++) { pcm[2*i]=1000; pcm[2*i+1]=-999; }
        return pcm;
    }
}
