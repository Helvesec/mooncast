package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;
import org.junit.Test;

public class MusicJoinOnsetTest {
    @Test public void allMeasuredTailsKeepTheFallInsideTheOriginalPauseBoundary() {
        for (int fixture : new int[] {2, 3, 0, 1, 4}) for (int kind = 0; kind < 4; kind++) {
            short[] pcm = MusicJoinMeasuredFixtures.pcm(MusicJoinMeasuredFixtures.ORDERED[fixture], kind);
            for (int offset = -10; offset <= 10; offset++) {
                int tail = MusicJoinMeasuredFixtures.TAIL_MS[fixture] + offset;
                MusicJoinGain.Result fit = MusicJoinMeasuredFixtures.estimate(pcm, tail);
                assertTrue("J" + MusicJoinMeasuredFixtures.IDS[fixture] + " kind=" + kind
                        + " tail=" + tail + ": " + fit.summary(), fit.applied);
                assertTrue(fit.summary(), fit.heldRamp.startMs >= -tail);
                int boundary = MusicJoinMeasuredFixtures.JOIN - MusicJoinMeasuredFixtures.RATE * tail / 1000;
                for (int frame = 0; frame < boundary; frame++) {
                    if (fit.heldGain[frame] != 0) fail("gain before P+A at " + frame);
                }
            }
        }
    }

    @Test public void aGenuineEarlierFallStillFailsBothMeasuredBoundaryWitnesses() {
        new MusicJoinGainTest().refusesAFallAlreadyUnderWayBeforeTheTailOrFinishedBeforeTheJoin();
    }
}
