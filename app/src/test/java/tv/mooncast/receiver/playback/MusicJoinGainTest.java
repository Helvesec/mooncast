package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.Arrays;
import org.junit.Test;

public class MusicJoinGainTest {
    private static final int RATE = MusicJoinGainFixtures.RATE;
    private static final int JOIN = RATE;
    private static final int BIN = RATE / 50;

    @Test public void restoresTwentyTruncatedEnvelopeWitnessesWithoutRemovingOrReducingSamples() {
        for (int fixture = 0; fixture < 5; fixture++) {
            for (int music = 0; music < 4; music++) {
                short[] original = MusicJoinGainFixtures.pcm(MusicJoinGainFixtures.envelope(fixture), music, false);
                assertRestored(original, MusicJoinGainFixtures.REF[fixture], 280);
            }
        }
    }

    @Test public void restoresNinetySixAnalyticalEnvelopesWithContinuousBoundedGain() {
        for (int duration = 120; duration <= 260; duration += 20) {
            for (int shape = 0; shape < 3; shape++) {
                for (int music = 0; music < 4; music++) {
                    assertRestored(MusicJoinGainFixtures.pcm(analytical(duration, shape), music, false), -20, 280);
                }
            }
        }
    }

    @Test public void capsGainAndLimitsMusicalReboundsWithoutAttenuatingOriginal() {
        double[] bins = analytical(260, 2);
        for (int i = 37; i < 63; i++) bins[i] = -20 + (bins[i] + 20) * 1.5;
        MusicJoinGain.Result deep = estimate(MusicJoinGainFixtures.pcm(bins, 1, false), 280, true);
        assertTrue(deep.reason, deep.applied);
        assertEquals(30, deep.maximumDb, .001);
        bins = analytical(200, 2);
        double[] rebound = {-20, -22, -25, -29, -35, -26, -39, -40, -43, -48};
        System.arraycopy(rebound, 0, bins, 40, rebound.length);
        assertRestored(MusicJoinGainFixtures.pcm(bins, 1, false), -20, 280);
    }

    @Test public void requiresThisAcceptedTelevisionPauseAndTheBoundedTail() {
        short[] pcm = MusicJoinGainFixtures.pcm(analytical(120, 2), 1, false);
        assertRefused(pcm, 280, false, "no accepted television PAUSE");
        for (int tail : new int[] {40, 45, 50, 55, 149, 401, 500}) {
            assertRefused(pcm, tail, true, "outside 150..400 ms");
        }
        for (int tail : new int[] {150, 151, 159, 399, 400}) {
            MusicJoinGain.Result result = estimate(pcm, tail, true);
            assertTrue(result.reason, result.applied);
            assertTrue(result.summary(), result.heldRamp.startMs >= -tail);
            assertTrue(result.summary(), result.heldRamp.durationMs <= tail);
            for (int frame = 0; frame < JOIN - RATE * tail / 1000; frame++) {
                assertEquals("before P+A", 0, result.heldGain[frame], 0);
                assertEquals(pcm[frame * 2], result.heldPcm[frame * 2]);
                assertEquals(pcm[frame * 2 + 1], result.heldPcm[frame * 2 + 1]);
            }
        }
    }

    @Test public void reportsTheExactAllowedBoundaryWhenTheTailIsNotAWholeBin() {
        double[] bins = analytical(180, 2);
        Arrays.fill(bins, 0, 50, -20);
        short[] pcm = MusicJoinGainFixtures.pcm(bins, 1, false);
        int tail = RATE * 151 / 1000;
        for (int f = JOIN - tail; f < JOIN; f++) {
            double db = -60 * (f - JOIN + tail) / (double) tail;
            for (int c = 0; c < 2; c++) pcm[f * 2 + c] = (short) Math.round(pcm[f * 2 + c] * Math.pow(10, db / 20));
        }
        MusicJoinGain.Result result = estimate(pcm, 151, true);
        assertTrue(result.reason, result.applied);
        assertEquals(-tail * 1000.0 / RATE, result.heldRamp.startMs, .001);
        assertEquals(tail * 1000.0 / RATE, result.heldRamp.durationMs, .001);
    }

    @Test public void refusesMissingSidesSmallRampsNaturalStartsAndCrescendos() {
        double[] bins = analytical(180, 2);
        short[] pcm = MusicJoinGainFixtures.pcm(bins, 1, false);
        for (int i = 0; i < 30; i++) bins[50 + i] = -44 + 24 * (i + .5) / 30;
        assertRefused(MusicJoinGainFixtures.pcm(bins, 1, false), 280, true, "plateau not established");
        short[] held = Arrays.copyOf(pcm, JOIN * 2);
        MusicJoinGain.Result absent = MusicJoinGain.estimate(held, JOIN, new short[0], 0,
                2, RATE, RATE * 280 / 1000, true);
        assertFalse(absent.applied);
        assertTrue(absent.reason, absent.reason.contains("incomplete"));
        short[] prefix = Arrays.copyOfRange(pcm, JOIN * 2, (JOIN + RATE / 5) * 2);
        assertFalse(MusicJoinGain.estimate(held, JOIN, prefix, prefix.length / 2,
                2, RATE, RATE * 280 / 1000, true).applied);
        for (String name : new String[] {"none", "soft", "attack", "crescendo", "weakFall", "weakRise"}) {
            Arrays.fill(bins, -20);
            if (name.equals("soft")) for (int i = 0; i < 8; i++) bins[50 + i] = -44 + 24 * (i + .5) / 8;
            if (name.equals("attack")) bins[50] = -44;
            if (name.equals("crescendo")) for (int i = 0; i < 30; i++) bins[50 + i] = -44 + 24 * (i + .5) / 30;
            if (name.startsWith("weak")) {
                for (int i = 0; i < 9; i++) bins[49 - i] = -20 - (name.equals("weakFall") ? 11 : 24) * (1 - (i + .5) / 9);
                for (int i = 0; i < 8; i++) bins[50 + i] = -20 - (name.equals("weakRise") ? 11 : 24) * (1 - (i + .5) / 8);
            }
            short[] natural = MusicJoinGainFixtures.pcm(bins, 1, false);
            assertFalse(name, estimate(natural, 280, true).applied);
        }
    }

    @Test public void refusesAFallAlreadyUnderWayBeforeTheTailOrFinishedBeforeTheJoin() {
        short[] crossing = ambiguous(48000, 72000);
        MusicJoinGain.Result crossed = MusicJoinGain.estimate(Arrays.copyOf(crossing, 48000), 48000,
                Arrays.copyOfRange(crossing, 48000, crossing.length), crossing.length - 48000,
                1, 48000, 48000 * 151 / 1000, true);
        assertFalse(crossed.summary(), crossed.applied);
        assertTrue(crossed.reason, crossed.reason.contains("starts before ordered tail"));
        double[] bins = analytical(260, 2);
        assertRefused(MusicJoinGainFixtures.pcm(bins, 1, false), 150, true, "starts before ordered tail");
        bins = analytical(180, 2);
        System.arraycopy(bins, 50, bins, 53, 27);
        bins[50] = bins[51] = bins[52] = -50;
        assertRefused(MusicJoinGainFixtures.pcm(bins, 1, false), 280, true, "does not start at first frame");
        bins = analytical(180, 2);
        bins[48] = bins[49];
        bins[47] = bins[49];
        assertRefused(MusicJoinGainFixtures.pcm(bins, 1, false), 280, true, "does not end");
    }

    @Test public void identicalNaturalReleaseAndSenderFadeAreChangedOnlyInsideSignature() {
        int rate = 48000, frames = rate * 3 / 2;
        short[] original = ambiguous(rate, frames);
        short[] held = Arrays.copyOf(original, rate);
        short[] fresh = Arrays.copyOfRange(original, rate, frames);
        MusicJoinGain.Result result = MusicJoinGain.estimate(held, rate, fresh, frames - rate,
                1, rate, rate * 280 / 1000, true);
        assertTrue(result.reason, result.applied);
        assertFalse(Arrays.equals(held, result.heldPcm));
        assertFalse(Arrays.equals(fresh, result.freshPcm));
        assertEquals(24, result.heldRamp.depthDb, 2);
        assertEquals(24, result.freshRamp.depthDb, 2);
        System.out.println("Ambiguous natural release: " + result.summary());
        assertFalse(MusicJoinGain.estimate(held, rate, fresh, frames - rate,
                1, rate, rate * 280 / 1000, false).applied);
        assertFalse(MusicJoinGain.estimate(held, rate, fresh, frames - rate,
                1, rate, rate * 55 / 1000, true).applied);
        assertArrayEquals(held, Arrays.copyOf(original, rate));
        assertArrayEquals(fresh, Arrays.copyOfRange(original, rate, frames));
    }

    static short[] ambiguous(int rate, int frames) {
        short[] original = new short[frames];
        for (int frame = 0; frame < frames; frame++) {
            double t = frame / (double) rate;
            double signal;
            if (frame < rate) {
                double first = 0;
                double[] weights = {1, .36, .15, .08};
                for (int h = 1; h <= 4; h++) first += weights[h - 1] * Math.sin(2 * Math.PI * 220 * h * t + h * .17);
                signal = 5400 * (first + .30 * Math.sin(2 * Math.PI * 330 * t + .6))
                        * Math.exp(-Math.max(0, t - .6) / 5);
            } else {
                signal = 4900 * (Math.sin(2 * Math.PI * 200 * t + .2)
                        + .43 * Math.sin(2 * Math.PI * 300 * t + .7)
                        + .20 * Math.sin(2 * Math.PI * 450 * t + 1.3));
            }
            double ms = (frame - rate) * 1000.0 / rate;
            double gain = ms < -180 || ms >= 160 ? 1 : Math.pow(10,
                    (ms < 0 ? -24 * (ms + 180) / 180 : -24 + 24 * ms / 160) / 20);
            original[frame] = (short) Math.round(signal * gain);
        }
        return original;
    }

    static double[] analytical(int duration, int shape) {
        double[] bins = new double[80];
        Arrays.fill(bins, -20);
        int count = duration / 20;
        for (int i = 0; i < count; i++) {
            double t = (i + .5) / count;
            double factor = shape == 0 ? Math.max(Math.pow(10, -1.5), t)
                    : shape == 1 ? Math.max(Math.pow(10, -1.5), Math.pow(Math.sin(t * Math.PI / 2), 2))
                    : Math.pow(10, -1.5 * (1 - t));
            bins[49 - i] = bins[50 + i] = -20 + 20 * Math.log10(factor);
        }
        return bins;
    }

    private static MusicJoinGain.Result estimate(short[] pcm, int tailMs, boolean accepted) {
        return MusicJoinGain.estimate(Arrays.copyOf(pcm, JOIN * 2), JOIN,
                Arrays.copyOfRange(pcm, JOIN * 2, pcm.length), pcm.length / 2 - JOIN,
                2, RATE, RATE * tailMs / 1000, accepted);
    }

    private static void assertRefused(short[] pcm, int tail, boolean accepted, String reason) {
        short[] saved = pcm.clone();
        MusicJoinGain.Result result = estimate(pcm, tail, accepted);
        assertFalse(result.summary(), result.applied);
        assertTrue(result.summary(), result.reason.contains(reason));
        assertArrayEquals(saved, pcm);
        assertNull(result.heldPcm);
        assertNull(result.freshPcm);
    }

    private static void assertRestored(short[] original, double reference, int tail) {
        short[] saved = original.clone();
        MusicJoinGain.Result result = estimate(original, tail, true);
        assertTrue(result.reason, result.applied);
        assertArrayEquals(saved, original);
        short[] pcm = new short[original.length];
        System.arraycopy(result.heldPcm, 0, pcm, 0, result.heldPcm.length);
        System.arraycopy(result.freshPcm, 0, pcm, result.heldPcm.length, result.freshPcm.length);
        assertEquals(original.length, result.heldPcm.length + result.freshPcm.length);
        for (int i = 0; i < original.length; i++) {
            assertTrue("no attenuation", Math.abs((int) pcm[i]) >= Math.abs((int) original[i]));
        }
        double[] gains = new double[original.length / 2];
        System.arraycopy(result.heldGain, 0, gains, 0, result.heldGain.length);
        System.arraycopy(result.freshGain, 0, gains, result.heldGain.length, result.freshGain.length);
        for (int i = 0; i < gains.length; i++) {
            assertTrue("gain cap", gains[i] >= 0 && gains[i] <= MusicJoinGain.MAX_DB);
            if (i > 0) assertTrue("gain slew across every boundary", Math.abs(gains[i] - gains[i - 1])
                    <= (Math.abs(i - JOIN) <= RATE * 40 / 1000 ? 1764 : 441) / (double) RATE + 1e-12);
        }
        assertEquals("return to unchanged PCM", 0, gains[gains.length - 1], 0);
        for (int from = JOIN - RATE / 5; from < JOIN + RATE / 5; from += BIN) {
            double power = 0;
            for (int i = from * 2; i < (from + BIN) * 2; i++) power += (double) pcm[i] * pcm[i];
            double level = 10 * Math.log10(power / (BIN * 2 * 1073741824.0));
            assertTrue("20 ms below reference: " + level + " vs " + reference, level >= reference - 6);
            assertTrue("20 ms above reference: " + level + " vs " + reference, level <= reference + 3);
        }
    }
}
