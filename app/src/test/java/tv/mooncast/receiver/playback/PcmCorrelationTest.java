package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.Random;
import org.junit.Test;

public class PcmCorrelationTest {
    @Test public void agreesWithDirectChannelCentredPearsonAtEveryLag() {
        Random random = new Random(61);
        for (int channels : new int[] {1, 2, 6}) {
            for (int frames : new int[] {19, 128, 331, 1024}) {
                int window = frames / 5;
                short[] before = noise(frames * channels, random);
                short[] probe = noise(window * channels, random);
                PcmCorrelation.Match expected = bruteForce(before, probe, channels);
                PcmCorrelation.Match actual = PcmCorrelation.compare(before, probe, channels);
                assertEquals(expected.lagFrames(), actual.lagFrames());
                assertEquals(expected.score(), actual.score(), 1e-9);
            }
        }
    }

    @Test public void examinesTheEntireProbeEvenWhenSparseAnchorsWereChanged() {
        int rate = 44100, window = rate * 40 / 1000, lag = 5437;
        Random random = new Random(42);
        short[] held = new short[rate * 2];
        for (int i = 0; i < rate; i++) {
            held[i * 2] = (short) (random.nextInt(8001) - 4000);
            held[i * 2 + 1] = (short) -held[i * 2];
        }
        short[] probe = Arrays.copyOfRange(held, (rate - lag) * 2,
                (rate - lag + window) * 2);
        Random alter = new Random(999);
        for (int i = 0; i < 32; i++) {
            int at = i * (window - 1) / 31;
            probe[at * 2] = (short) (alter.nextInt(8001) - 4000);
            probe[at * 2 + 1] = (short) -probe[at * 2];
        }
        PcmCorrelation.Match result = PcmCorrelation.compare(held, probe, 2);
        assertEquals(-lag, result.lagFrames());
        assertEquals(0.983402, result.score(), 0.000001);
    }

    @Test public void includesBothEndsOfTheSearchAtAllSupportedSamplingScales() {
        for (int rate : new int[] {8000, 44100, 48000, 192000}) {
            int frames = rate * 400 / 1000, window = rate * 40 / 1000;
            short[] before = noise(frames * 2, new Random(rate));
            for (int at : new int[] {0, 173, frames - window}) {
                short[] probe = Arrays.copyOfRange(before, at * 2, (at + window) * 2);
                PcmCorrelation.Match result = PcmCorrelation.compare(before, probe, 2);
                assertEquals(at - frames, result.lagFrames());
                assertEquals(1, result.score(), 1e-9);
            }
        }
    }

    @Test public void silenceDcAndMissingWindowsHaveNoScore() {
        short[] varying = noise(200, new Random(64));
        short[] constant = new short[200];
        Arrays.fill(constant, (short) 20000);
        assertTrue(Double.isNaN(PcmCorrelation.compare(constant, varying, 2).score()));
        assertTrue(Double.isNaN(PcmCorrelation.compare(varying, constant, 2).score()));
        assertTrue(Double.isNaN(PcmCorrelation.compare(new short[0], varying, 2).score()));
        assertTrue(Double.isNaN(PcmCorrelation.compare(varying, new short[0], 2).score()));
    }

    @Test public void aSmallSignalOnLargeChannelOffsetsStillUsesItsFullVariance() {
        short[] before = noise(1200, new Random(65));
        for (int i = 0; i < before.length; i++) {
            before[i] = (short) (before[i] % 3 + (i % 2 == 0 ? 30000 : -30000));
        }
        short[] probe = Arrays.copyOfRange(before, 786, 986);
        PcmCorrelation.Match result = PcmCorrelation.compare(before, probe, 2);
        assertEquals(393 - 600, result.lagFrames());
        assertEquals(1, result.score(), 0.00001);
    }

    @Test public void fullNativeWindowsPreserveQuietVariationAndSmallDifferencesUnderDc() {
        for (int rate : new int[] {44100, 192000}) {
            int frames = rate * 400 / 1000, window = rate * 40 / 1000;
            Random random = new Random(991);
            short[] held = new short[frames * 2];
            for (int frame = 0; frame < frames; frame++) {
                held[frame * 2] = (short) (30000 + random.nextInt(3) - 1);
                held[frame * 2 + 1] = (short) (-30000 + random.nextInt(3) - 1);
            }
            int at = frames / 3;
            short[] probe = Arrays.copyOfRange(held, at * 2, (at + window) * 2);
            for (int i = 0; i < probe.length; i += 117) probe[i]++;
            // The oracle compares the known match directly after removing the DC offsets;
            // it does not use the production FFT or sliding moments.
            short[] match = Arrays.copyOfRange(held, at * 2, (at + window) * 2);
            for (int i = 0; i < probe.length; i++) {
                short dc = (short) (i % 2 == 0 ? 30000 : -30000);
                probe[i] -= dc;
                match[i] -= dc;
            }
            double expected = bruteForce(match, probe, 2).score();
            for (int i = 0; i < probe.length; i++) probe[i] += i % 2 == 0 ? 30000 : -30000;
            PcmCorrelation.Match result = PcmCorrelation.compare(held, probe, 2);
            assertEquals(at - frames, result.lagFrames());
            assertEquals(expected, result.score(), 1e-9);
        }
    }

    private static short[] noise(int count, Random random) {
        short[] pcm = new short[count];
        for (int i = 0; i < count; i++) pcm[i] = (short) (random.nextInt(16001) - 8000);
        return pcm;
    }

    private static PcmCorrelation.Match bruteForce(short[] before, short[] probe, int channels) {
        int frames = before.length / channels, window = probe.length / channels;
        int best = -1;
        double bestScore = Double.NaN;
        for (int at = 0; at <= frames - window; at++) {
            double covariance = 0, vx = 0, vy = 0;
            for (int channel = 0; channel < channels; channel++) {
                double sx = 0, sy = 0, xx = 0, yy = 0, xy = 0;
                for (int i = 0; i < window; i++) {
                    double x = before[(at + i) * channels + channel];
                    double y = probe[i * channels + channel];
                    sx += x; sy += y; xx += x * x; yy += y * y; xy += x * y;
                }
                covariance += xy - sx * sy / window;
                vx += xx - sx * sx / window;
                vy += yy - sy * sy / window;
            }
            double score = covariance / Math.sqrt(vx * vy);
            if (!Double.isNaN(score) && (best < 0 || Math.abs(score) >= Math.abs(bestScore))) {
                best = at;
                bestScore = score;
            }
        }
        return new PcmCorrelation.Match(best - frames, bestScore);
    }
}
