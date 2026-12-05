package tv.mooncast.receiver.playback;

import org.junit.Test;
import static org.junit.Assert.*;

public class MusicJoinSupportTest {
    @Test public void everyWindowReceivingLateEntranceGainKeepsTheHeldCeiling() {
        short[] carrier = MusicJoinEdgeFixtures.carrier(0);
        int shift = MusicJoinMeasuredFixtures.RATE * 490 / 1000;
        short[] pcm = java.util.Arrays.copyOfRange(carrier, shift * 2, (shift + 60 * MusicJoinMeasuredFixtures.BIN) * 2);
        int join = MusicJoinMeasuredFixtures.JOIN, rate = MusicJoinMeasuredFixtures.RATE;
        for (int f = 0; f < pcm.length / 2; f++) {
            double ms = (f - join) * 1000.0 / rate;
            double factor = Math.min(1, Math.abs(ms) / 260) * (f >= join ? Math.pow(10, 3.0 / 20) : 1);
            for (int c = 0; c < 2; c++) pcm[f * 2 + c] = (short) Math.round(pcm[f * 2 + c] * factor);
        }
        MusicJoinGain.Result fit = MusicJoinMeasuredFixtures.estimate(pcm, 251);
        assertTrue(fit.summary(), fit.applied);
        short[] corrected = MusicJoinMeasuredFixtures.corrected(fit, pcm);
        double maximum = Double.NEGATIVE_INFINITY;
        int windows = 0;
        for (int start = rate * 180 / 1000; start < rate * 240 / 1000; start++) {
            boolean gained = false;
            for (int f = start; f < start + rate / 50; f++) gained |= fit.freshGain[f] > 0;
            if (!gained) continue;
            double level = MusicJoinMeasuredFixtures.level(corrected, join + start, rate / 50);
            maximum = Math.max(maximum, level - fit.heldRamp.referenceDb);
            windows++;
        }
        assertTrue("late supported windows", windows > 0);
        System.out.println("Late supported-window maximum=" + maximum + " dB, windows=" + windows);
        assertTrue("late supported-window maximum=" + maximum, maximum <= 3);
    }
}
