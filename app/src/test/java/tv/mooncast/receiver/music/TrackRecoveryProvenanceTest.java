package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import org.junit.Test;

/** A recovered stream remains claimable for the same bounded window through refreshes. */
public class TrackRecoveryProvenanceTest {
    @Test public void aPositionRefreshDoesNotForgetWhichSpanWasRecovered() throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.first();
        r.simple(20_000, 1_882_000, 0, 249_000);
        r.tick(21_500); r.shown(249_000);
        r.simple(21_800, 1_882_000, 1_800, 249_000);
        r.sheet(22_000, "B"); r.shown(249_000);
        assertEquals(2_000, r.music.positionMs(), 1);
        for (long at : new long[] {24_000, 30_000, 60_000}) {
            r.simple(at, 1_882_000, at - 20_000, 249_000);
            r.shown(249_000);
        }
    }

    @Test public void aQuestionHidesTimesWithoutForgettingARecoveryStillWithinItsWindow()
            throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.first();
        r.simple(57_600, 3_540_160, 0, 249_000);
        r.tick(59_100); r.shown(249_000);
        r.sheet(59_700, ""); assertFalse(r.music.timesShown());
        r.tick(59_999); assertFalse(r.music.timesShown());
        r.sheet(60_000, "B"); r.shown(249_000);
        r.simple(60_800, 3_540_160, 3_200, 249_000); r.shown(249_000);
    }

    @Test public void neitherRefreshNorQuestionExtendsTheOriginalReclaimDeadline()
            throws Exception {
        for (boolean question : new boolean[] {false, true}) {
            TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.first();
            r.simple(0, 30_000_000, 0, 249_000);
            r.tick(1_500); r.shown(249_000);
            r.simple(2_800, 30_000_000, 2_800, 249_000);
            if (question) r.sheet(2_900, "");
            r.sheet(3_001, "B"); assertFalse(r.music.timesShown());
        }
    }

    @Test public void anotherBoundAssociationInvalidatesTheRecoveredSpan() throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.first();
        r.simple(0, 30_000_000, 0, 249_000); r.tick(1_500);
        r.simple(1_800, 30_000_000, 1_800, 200_000); r.shown(200_000);
        r.sheet(2_000, "B"); assertFalse(r.music.timesShown());
    }

    @Test public void claimingARecoveredSpanDoesNotOfferItToAnotherTitle() throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.first();
        r.simple(0, 30_000_000, 0, 249_000); r.tick(1_500);
        r.simple(1_800, 30_000_000, 1_800, 249_000);
        r.sheet(2_000, "B"); r.shown(249_000);
        r.sheet(2_100, "C"); r.tick(4_000); assertFalse(r.music.timesShown());
    }
}
