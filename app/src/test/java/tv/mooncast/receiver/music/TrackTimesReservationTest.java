package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackProgress;

/** The bubble distinguishes an awaited first duration from an explicitly absent one. */
public class TrackTimesReservationTest {
    @Test public void theFirstAnnouncedTrackReservesItsPendingTimes() {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.sheet(0, "A");
        assertFalse(r.music.timesShown()); assertTrue(r.music.timesExpected());
    }

    @Test public void aLengthlessReportJustBeforeItsSheetIsNotForgotten() {
        for (long lead : new long[] {4, 110, 831, 1_500}) {
            TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.at(0);
            r.music.onProgress(new TrackProgress(0, 0, r.ns), r.ns);
            r.sheet(lead, "A");
            assertFalse(r.music.timesShown()); assertFalse(r.music.timesExpected());
        }
    }

    @Test public void thePreviousItemsOldLengthlessReportDoesNotRemoveTheNextWait() {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.sheet(0, "A");
        r.music.onProgress(new TrackProgress(0, 0, r.ns), r.ns);
        r.sheet(1_501, "B"); assertTrue(r.music.timesExpected());
    }

    @Test public void aNewPositiveReportSupersedesTheEarlyLengthlessFact() throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.at(0);
        r.music.onProgress(new TrackProgress(0, 0, r.ns), r.ns);
        r.simple(100, 30_000_000, 0, 249_000);
        r.sheet(110, "A"); r.shown(249_000);
    }
}
