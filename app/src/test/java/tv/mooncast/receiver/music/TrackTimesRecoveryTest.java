package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackProgress;

/** Recovery stays bounded when a stream or version changes without a different title. */
public class TrackTimesRecoveryTest {
    @Test public void anEarlySkipRejectsThePreviousStartEvenAfterItsGrace() throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig();
        r.sheet(0, "A"); r.simple(10, 1_000_000, 10, 307_000);
        r.sheet(3_000, "B"); r.simple(3_004, 1_000_000, 3_000, 307_000);
        r.tick(6_500); assertFalse(r.music.timesShown());
        r.simple(6_600, 30_000_000, 3_600, 249_000); r.shown(249_000);
        r.sheet(63_000, "C");
        r.simple(63_011, 40_000_000, 11, 249_000);
        assertFalse(r.music.timesShown());
        r.simple(63_513, 40_000_000, 513, 200_000); r.shown(200_000);
        r.sheet(93_000, "D");
        r.simple(93_011, 50_000_000, 11, 200_000);
        assertFalse(r.music.timesShown());
        r.simple(93_513, 50_000_000, 513, 180_000); r.shown(180_000);
    }

    @Test public void anOldStartIsStillOldWhenHandledAfterThreeHundredMilliseconds()
            throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.first(); r.sheet(0, "B");
        r.simple(350, 1_000_000, 244_000, 307_000);
        r.tick(4_000); assertFalse(r.music.timesShown());
        r.simple(4_100, 30_000_000, 4_100, 249_000); r.shown(249_000);
    }

    @Test public void theInheritedWindowUsesReceptionInsteadOfTheMainQueueDelay()
            throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.first(); r.sheet(0, "B");
        r.at(4);
        TrackProgress received = new TrackProgress(0, 307_000, r.ns, 30_000_000, 44_100);
        r.at(350); r.hear(30_008_820); r.music.onProgress(received, r.ns);
        assertFalse(r.music.timesShown());
        r.simple(520, 30_000_000, 520, 249_000); r.shown(249_000);
    }

    @Test public void theReopenedStreamReanchorsTheSameTitleWithoutAHeldReport()
            throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig();
        r.sheet(-20_000, "A"); r.simple(-19_000, 1_000_000, 87_000, 329_741);
        r.music.onSoundClosed(); r.music.onSoundOpened();
        r.report(-9, 3668800636L, 3672646092L, 3683341288L);
        r.sheet(0, "A"); r.tick(1_490); r.shown(329_720);
        r.at(1_491);
        long heard = 3672655101L + (1_491 + 26 + 5) * 44_100L / 1000;
        r.hear(heard); r.tick(1_491); r.shown(329_720);
        assertEquals((heard - 3668800636L) * 1000 / 44_100, r.music.positionMs(), 1);
        r.at(3_000); heard = 3672787400L + 31 * 44_100L / 1000;
        r.hear(heard); r.tick(3_000);
        assertEquals((heard - 3668800636L) * 1000 / 44_100, r.music.positionMs(), 1);
    }

    @Test public void anOldHeldReportCannotBecomeTheNextTitlesTimes() throws Exception {
        for (boolean tick : new boolean[] {false, true}) {
            TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.first();
            r.simple(0, 30_000_000, 1_000, 70_000);
            if (tick) r.tick(1_500);
            r.sheet(30_000, "B"); assertFalse(r.music.timesShown());
            r.simple(30_513, 40_000_000, 513, 323_000); r.shown(323_000);
        }
    }

    @Test public void aRecentlyRecoveredReportCanStillBeClaimedByItsOwnNewSheet()
            throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.first();
        r.simple(0, 30_000_000, 0, 249_000);
        r.tick(1_500); r.shown(249_000);
        r.sheet(2_400, "B"); r.shown(249_000);
        r.tick(60_000); r.shown(249_000);
    }

    @Test public void repeatedReportsCannotKeepAReopenedStreamWaitingForever() throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.first();
        r.simple(0, 30_000_000, 0, 249_000);
        r.simple(1_000, 30_000_000, 1_000, 249_000);
        r.tick(1_500); r.shown(249_000);
    }

    @Test public void aLocalPlayerDoesNotEraseThePreviousTracksRtpStart() throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.first();
        r.music.onProgress(new TrackProgress(25_000, 307_020, r.ns), r.ns);
        r.sheet(0, "B");
        r.simple(350, 1_000_000, 3_000, 307_000);
        r.tick(60_000); assertFalse(r.music.timesShown());
    }

    @Test public void aLateSheetRejectsBothSpansFromThePreviousRecovery() throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig();
        r.sheet(0, "A"); r.simple(10, 1_000_000, 10, 307_000);
        r.simple(30_000, 30_000_000, 29_000, 70_000);
        r.tick(31_500); r.shown(70_000);
        r.sheet(60_000, "B");
        r.simple(60_011, 40_000_000, 11, 307_000);
        assertFalse(r.music.timesShown());
        r.simple(60_513, 40_000_000, 513, 323_000); r.shown(323_000);
    }

    @Test public void aRecoveryDoesNotRejectARealEqualLengthTrackPastTheShortWindow()
            throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig();
        r.sheet(0, "A"); r.simple(10, 1_000_000, 10, 307_000);
        r.simple(30_000, 30_000_000, 29_000, 70_000); r.tick(31_500);
        r.sheet(60_000, "B");
        r.simple(60_011, 40_000_000, 11, 307_000);
        assertFalse(r.music.timesShown());
        r.simple(60_301, 40_000_000, 301, 307_000); r.shown(307_000);
    }

    @Test public void aSoleEarlyEqualLengthReportIsKeptThroughTheRecoveryGrace()
            throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig();
        r.sheet(0, "A"); r.simple(10, 1_000_000, 10, 307_000);
        r.simple(30_000, 30_000_000, 29_000, 70_000); r.tick(31_500);
        r.sheet(60_000, "B"); r.simple(60_011, 40_000_000, 11, 307_000);
        r.tick(63_010); assertFalse(r.music.timesShown());
        r.tick(63_011); r.shown(307_000);
    }

    @Test public void aStalePreRecoverySpanCannotReplaceTheCorrectReportsTimes()
            throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig();
        r.sheet(0, "A"); r.simple(10, 1_000_000, 10, 307_000);
        r.simple(30_000, 30_000_000, 29_000, 70_000); r.tick(31_500);
        r.sheet(60_000, "B"); r.simple(60_011, 40_000_000, 11, 307_000);
        r.simple(60_513, 40_000_000, 513, 323_000); r.shown(323_000);
        r.simple(61_200, 40_000_000, 1_200, 307_000);
        r.tick(65_000); r.shown(323_000);
    }

    @Test public void anAdmittedEqualLengthTrackStillAcceptsRefreshAndSeek() throws Exception {
        for (boolean grace : new boolean[] {false, true}) {
            TrackTimesTest.Rig r = new TrackTimesTest.Rig();
            r.sheet(0, "A"); r.simple(10, 1_000_000, 10, 307_000);
            r.simple(30_000, 30_000_000, 29_000, 70_000); r.tick(31_500);
            r.sheet(60_000, "B");
            r.simple(grace ? 60_011 : 60_301, 40_000_000, grace ? 11 : 301, 307_000);
            if (grace) r.tick(63_011);
            r.shown(307_000);
            r.simple(64_000, 40_000_000, 4_000, 307_000); r.shown(307_000);
            r.simple(65_000, 50_000_000, 90_000, 307_000); r.shown(307_000);
            assertEquals(90_200, r.music.positionMs(), 1);
        }
    }

}
