package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackProgress;

/** A first span adjacent to its sheet is reconsidered without another sender report. */
public class TrackTimesFreshCandidateTest {
    @Test public void theOnlyReportBeforeASheetSurvivesItsThreeHundredMillisecondWait()
            throws Exception {
        for (long lead : new long[] {13, 57, 110}) {
            for (boolean lengthless : new boolean[] {false, true}) {
                TrackTimesTest.Rig r = new TrackTimesTest.Rig();
                r.sheet(-1_000, "A");
                if (lengthless) {
                    r.at(-900);
                    r.music.onProgress(new TrackProgress(0, 0, r.ns), r.ns);
                }
                r.simple(-lead, 30_000_000, 0, 249_000);
                r.sheet(0, "B");
                r.tick(299); assertFalse(r.music.timesShown());
                r.tick(300); r.shown(249_000);
                r.tick(22_000); r.shown(249_000);
            }
        }
    }

    @Test public void aReportRefusedAfterTheSheetIsAlsoReconsideredWithoutRepetition()
            throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig();
        r.sheet(-1_000, "A"); r.simple(-13, 30_000_000, 0, 249_000);
        r.sheet(0, "B"); r.simple(4, 30_000_000, 4, 249_000);
        r.tick(299); assertFalse(r.music.timesShown());
        r.tick(300); r.shown(249_000);
        assertEquals(204, r.music.positionMs(), 1);
    }

    @Test public void aCorrectionOrExplicitMissingDurationCancelsTheCandidate()
            throws Exception {
        for (boolean lengthless : new boolean[] {false, true}) {
            TrackTimesTest.Rig r = new TrackTimesTest.Rig();
            r.sheet(-1_000, "A"); r.simple(-13, 30_000_000, 0, 249_000);
            r.sheet(0, "B");
            if (lengthless) {
                r.at(100); r.music.onProgress(new TrackProgress(0, 0, r.ns), r.ns);
            } else r.simple(100, 30_000_000, 100, 200_000);
            r.tick(300);
            if (lengthless) assertFalse(r.music.timesShown());
            else r.shown(200_000);
        }
    }

    @Test public void anEstablishedPredecessorsReportIsStillEntirelyOld() throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.first();
        r.sheet(0, "B"); r.simple(4, 1_000_000, 24_000, 307_000);
        r.tick(300); assertFalse(r.music.timesShown());
        r.tick(22_000); assertFalse(r.music.timesShown());
    }

    @Test public void aSpanAlreadyAdjacentToItsOwnSheetDoesNotPassToTheNextTitle()
            throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.first();
        r.sheet(0, "B"); r.simple(20, 30_000_000, 0, 249_000);
        r.sheet(100, "C"); r.tick(2_000);
        assertFalse(r.music.timesShown());
    }

    @Test public void theDelayedBindingDoesNotMakeTheOriginalReportFreshAgain()
            throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig();
        r.sheet(-1_000, "A"); r.simple(-13, 30_000_000, 0, 249_000);
        r.sheet(0, "B"); r.tick(300); r.shown(249_000);
        r.sheet(400, "C"); r.tick(2_000);
        assertFalse(r.music.timesShown());
    }
}
