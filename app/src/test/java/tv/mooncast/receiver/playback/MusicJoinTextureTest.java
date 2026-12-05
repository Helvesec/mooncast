package tv.mooncast.receiver.playback;

import java.util.Arrays;
import java.util.Locale;
import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class MusicJoinTextureTest {
    @Test public void aSmallLateDipDoesNotDecideWhetherATwoSlopeRiseIsAccepted() {
        double[] bins = MusicJoinGainTest.analytical(180, 2);
        bins[50] = -44; bins[51] = -38;
        for (int i = 2; i < 30; i++) bins[50 + i] = -32 + .5 * (i - 2);
        MusicJoinGain.Result smooth = fit(MusicJoinGainFixtures.pcm(bins, 1, false), 44100, 2, 280);
        bins[62] -= .7;
        MusicJoinGain.Result textured = fit(MusicJoinGainFixtures.pcm(bins, 1, false), 44100, 2, 280);
        assertTrue(smooth.summary(), smooth.applied);
        assertEquals(smooth.applied, textured.applied);
        assertTrue(textured.maximumDb <= 30);
        assertTrue(textured.freshRamp.durationMs <= 240);
    }

    @Test public void measuredSeventhEntranceDoesNotDependOnADipAfter340Milliseconds() {
        double[] bins = MusicJoinMeasuredFixtures.ORDERED[4].clone();
        for (int b = 57; b < 60; b++) bins[b] = bins[b - 1] + .5;
        for (int kind = 0; kind < 4; kind++) {
            short[] pcm = MusicJoinMeasuredFixtures.pcm(bins, kind);
            for (int tail = 249; tail <= 269; tail++) {
                MusicJoinGain.Result result = MusicJoinMeasuredFixtures.estimate(pcm, tail);
                assertTrue(result.summary(), result.applied);
                assertTrue(result.maximumDb <= 30);
            }
        }
    }

    @Test public void aSmoothSingleSlopeCrescendoStillKeepsItsOriginalSamples() {
        double[] bins = MusicJoinGainTest.analytical(180, 2);
        for (int i = 0; i < 30; i++) bins[50 + i] = -44 + 24 * (i + .5) / 30;
        short[] pcm = MusicJoinGainFixtures.pcm(bins, 1, false), saved = pcm.clone();
        assertFalse(fit(pcm, 44100, 2, 280).applied);
        assertArrayEquals(saved, pcm);
    }

    public static void main(String[] args) {
        for (double sigma : new double[] {.5, 1}) for (int witness = 0; witness < 3; witness++) {
            Random random = new Random(211207 + witness);
            int refused = 0, total = 400;
            for (int draw = 0; draw < total; draw++) {
                int rate = witness == 1 ? 48000 : 44100, channels = witness == 1 ? 1 : 2;
                short[] pcm;
                if (witness == 1) pcm = MusicJoinGainTest.ambiguous(rate, rate * 3 / 2);
                else {
                    double[] bins = MusicJoinGainTest.analytical(witness == 2 ? 260 : 180, 2);
                    if (witness == 0) for (int i = 0; i < 30; i++) bins[50 + i] = -44 + 24 * (i + .5) / 30;
                    pcm = MusicJoinGainFixtures.pcm(bins, draw % 4, false);
                }
                int bin = rate / 50;
                for (int b = 0; b < pcm.length / channels / bin; b++) {
                    double gain = Math.pow(10, random.nextGaussian() * sigma / 20);
                    for (int i = b * bin * channels; i < (b + 1) * bin * channels; i++)
                        pcm[i] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(pcm[i] * gain)));
                }
                short[] saved = pcm.clone();
                MusicJoinGain.Result result = fit(pcm, rate, channels, witness == 0 ? 280 : witness == 1 ? 151 : 150);
                if (!result.applied) refused++;
                assertArrayEquals(saved, pcm);
            }
            System.out.printf(Locale.ROOT, "TEXTURE witness=%d sigma=%.1f refused=%d total=%d rate=%.3f%%%n",
                    witness, sigma, refused, total, refused * 100.0 / total);
        }
    }

    private static MusicJoinGain.Result fit(short[] pcm, int rate, int channels, int tail) {
        return MusicJoinGain.estimate(Arrays.copyOf(pcm, rate * channels), rate,
                Arrays.copyOfRange(pcm, rate * channels, pcm.length), pcm.length / channels - rate,
                channels, rate, rate * tail / 1000, true);
    }
}
