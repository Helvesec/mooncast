package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;
import java.util.Arrays;
import org.junit.Test;

public class MusicJoinTruthAudibilityTest {
    @Test public void inaudibleHeldReferenceCannotBorrowAudibilityFromTheFreshMusic() {
        double[] bins = MusicJoinGainTest.analytical(180, 2);
        for (int b = 0; b < bins.length; b++) bins[b] -= b < 50 ? 51.5 : 40;
        short[] pcm = MusicJoinGainFixtures.pcm(bins, 1, false);
        int join = MusicJoinGainFixtures.RATE;
        MusicJoinGain.Result fit = MusicJoinGain.estimate(Arrays.copyOf(pcm, join * 2), join,
                Arrays.copyOfRange(pcm, join * 2, pcm.length), pcm.length / 2 - join,
                2, join, join * 280 / 1000, true);
        assertFalse(fit.summary(), fit.applied);
        assertEquals("reference too quiet", fit.reason);
        assertTrue("held reference is above the fresh cap's quiet boundary",
                fit.heldRamp.referenceDb > -73 && fit.heldRamp.referenceDb < -70);
    }
}
