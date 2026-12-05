package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import org.junit.Test;

/** A pre-sheet relation can be ambiguous, but its later repetition is never banned forever. */
public class TrackTimesRecentRefusalTest {
    @Test public void aNextTitleNearTheOldLengthAcceptsItsReportAfterTheInitialWindow()
            throws Exception {
        for (long delta : new long[] {-120, 60, 149}) {
            for (long lead : new long[] {10, 300, 1_499}) {
                TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.first();
                r.simple(-lead, 30_000_000, 0, 307_000 + delta);
                long span = r.music.durationMs();
                r.sheet(0, "B");
                r.simple(299, 30_000_000, 299, 307_000 + delta);
                assertFalse(r.music.timesShown());
                r.simple(301, 30_000_000, 301, 307_000 + delta);
                r.shown(span); assertEquals(501, r.music.positionMs(), 1);
                r.simple(5_000, 30_000_000, 5_000, 307_000 + delta); r.shown(span);
            }
        }
    }

    @Test public void aYoungSpanlessSheetDoesNotBanTheAdjacentTracksOnlyRelation()
            throws Exception {
        for (long age : new long[] {113, 200, 299, 300}) {
            TrackTimesTest.Rig r = new TrackTimesTest.Rig();
            r.sheet(-13 - age, "A"); r.simple(-13, 30_000_000, 2_000, 249_000);
            r.sheet(0, "B");
            r.simple(299, 30_000_000, 2_312, 249_000);
            assertFalse(r.music.timesShown());
            r.simple(301, 30_000_000, 2_314, 249_000); r.shown(249_000);
            r.simple(5_000, 30_000_000, 7_013, 249_000); r.shown(249_000);
        }
    }

    @Test public void aRecentlyRepeatedEstablishedRelationDoesNotBecomeANewTrack()
            throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.first();
        r.simple(-10, 1_000_000, 23_890, 307_000);
        r.sheet(0, "B"); r.simple(301, 1_000_000, 24_201, 307_000);
        r.tick(10_000); assertFalse(r.music.timesShown());
    }
}
