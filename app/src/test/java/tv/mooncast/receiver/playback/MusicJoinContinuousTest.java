package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;
import java.util.Arrays;
import java.util.Locale;
import org.junit.Test;

public class MusicJoinContinuousTest {
    @Test public void linearFadesThroughZeroMeetEverySlidingWindowOnBothSides() {
        double[] flat = new double[60];
        Arrays.fill(flat, -20);
        for (int kind = 0; kind < 4; kind++) {
            short[] carrier = MusicJoinMeasuredFixtures.pcm(flat, kind);
            for (int out : new int[] {120, 160, 200}) for (int in : new int[] {120, 160, 200}) {
                short[] pcm = carrier.clone();
                int join = MusicJoinMeasuredFixtures.JOIN, rate = MusicJoinMeasuredFixtures.RATE;
                for (int f = 0; f < pcm.length / 2; f++) {
                    double ms = (f - join) * 1000.0 / rate;
                    double factor = Math.min(1, ms < 0 ? -ms / out : ms / in);
                    for (int c = 0; c < 2; c++) pcm[f * 2 + c] = (short) Math.round(pcm[f * 2 + c] * factor);
                }
                MusicJoinGain.Result fit = MusicJoinMeasuredFixtures.estimate(pcm, 280);
                assertTrue(fit.summary(), fit.applied);
                short[] corrected = MusicJoinMeasuredFixtures.corrected(fit, pcm);
                double[] bounds = MusicJoinMeasuredFixtures.bounds(corrected, 20);
                double[] fine = MusicJoinMeasuredFixtures.bounds(corrected, 2);
                double reference = MusicJoinMeasuredFixtures.reference(pcm, 280);
                String context = "linear out=" + out + " in=" + in + " carrier=" + kind;
                System.out.printf(Locale.ROOT, "%s min20=%.3f max20=%.3f min2=%.3f notch2=%.3f ms%n",
                        context, bounds[0] - reference, bounds[1] - reference, fine[0] - reference,
                        MusicJoinMeasuredFixtures.notch(corrected, reference));
                assertTrue(context + " minimum=" + (bounds[0] - reference), bounds[0] >= reference - 6);
                assertTrue(context + " maximum=" + (bounds[1] - reference), bounds[1] <= reference + 3);
                for (int i = 0; i < pcm.length; i++) if (Math.abs((int) corrected[i]) < Math.abs((int) pcm[i])) {
                    fail(context + " attenuated original sample " + i);
                }
            }
        }
    }

    @Test public void everyMeasuredJoinMeetsTheCompleteSlidingWindowContract() {
        MusicJoinMeasuredTest.assertMeasuredContract();
    }

}
