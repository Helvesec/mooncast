package tv.mooncast.receiver.playback;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class MusicJoinQuietReturnTest {
    @Test public void anEstablishedQuietPlateauKeepsItsOwnLevel() {
        double[] bins = MusicJoinGainTest.analytical(180, 2);
        double[] entrance = {-44, -40, -36, -32, -30, -30, -30, -30, -30, -30, -24, -20};
        System.arraycopy(entrance, 0, bins, 50, entrance.length);
        short[] pcm = MusicJoinGainFixtures.pcm(bins, 1, false);
        int join = MusicJoinGainFixtures.RATE;
        MusicJoinGain.Result fit = MusicJoinGain.estimate(Arrays.copyOf(pcm, join * 2), join,
                Arrays.copyOfRange(pcm, join * 2, pcm.length), pcm.length / 2 - join, 2, join, join * 280 / 1000, true);
        assertTrue(fit.summary(), fit.applied);
        for (int b = 0; b < 5; b++) assertTrue("quiet bin " + b,
                MusicJoinMeasuredFixtures.level(fit.freshPcm, b * (join / 50), join / 50) <= -29);
    }

    @Test public void aQuieterLinearEntranceNeverExceedsItsUnfadedMusicByOneDecibel() {
        for (int kind = 0; kind < 4; kind++) for (int quieter : new int[] {10, 15}) {
            short[] original = MusicJoinSourceFixtures.flat(kind, 0, -18);
            int join = MusicJoinMeasuredFixtures.JOIN, rate = MusicJoinMeasuredFixtures.RATE;
            for (int i = join * 2; i < original.length; i++)
                original[i] = (short) Math.round(original[i] * Math.pow(10, -quieter / 20.0));
            short[] pcm = original.clone();
            for (int f = 0; f < pcm.length / 2; f++) {
                double ms = (f - join) * 1000.0 / rate;
                double fade = Math.min(1, ms < 0 ? -ms / 270 : ms / 200);
                for (int c = 0; c < 2; c++) pcm[f * 2 + c] = (short) Math.round(pcm[f * 2 + c] * fade);
            }
            MusicJoinGain.Result fit = MusicJoinMeasuredFixtures.estimate(pcm, 280);
            assertTrue(fit.summary(), fit.applied);
            short[] corrected = MusicJoinMeasuredFixtures.corrected(fit, pcm);
            int window = rate / 50;
            double maximum = Double.NEGATIVE_INFINITY;
            for (int f = join; f + window <= join + rate * 240 / 1000; f++) {
                double difference = MusicJoinMeasuredFixtures.level(corrected, f, window)
                        - MusicJoinMeasuredFixtures.level(original, f, window);
                maximum = Math.max(maximum, difference);
            }
            assertTrue("carrier=" + kind + " quieter=" + quieter + " excess=" + maximum, maximum <= 1);
            double reference = Math.min(fit.heldRamp.referenceDb, fit.freshRamp.referenceDb);
            assertTrue("quiet minimum", MusicJoinMeasuredFixtures.bounds(corrected, 20)[0] >= reference - 6);
        }
    }
}
