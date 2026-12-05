package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import org.junit.Test;

/** Neighbouring RTP beginnings do not make distinct track spans permanently old. */
public class TrackTimesQuickSkipTest {
    @Test public void twoQuickSkipsAcceptTheThirdTitlesOwnSpan() throws Exception {
        for (long gap : new long[] {300, 450}) {
            TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.first();
            r.sheet(0, "B"); r.simple(15, 30_000_000, 15, 249_000);
            r.sheet(gap, "C");
            long start = 30_000_000 + gap * 44_100 / 1000;
            r.simple(gap + 11, start, 11, 249_000);
            assertFalse("the previous length still waits", r.music.timesShown());
            r.simple(gap + 513, start, 513, 200_000);
            r.shown(200_000);
            assertEquals(713, r.music.positionMs(), 1);
        }
    }

    @Test public void aSpanTakenByTheSpanlessPredecessorIsNotRefusedForTheWholeTrack()
            throws Exception {
        for (long lead : new long[] {13, 57, 110}) {
            TrackTimesTest.Rig r = new TrackTimesTest.Rig();
            r.sheet(-1_000, "A");
            r.simple(-lead, 30_000_000, 0, 249_000);
            r.sheet(0, "B");
            r.simple(4, 30_000_000, 4, 249_000);
            assertFalse(r.music.timesShown());
            r.simple(301, 30_000_000, 301, 249_000);
            r.shown(249_000);
            r.tick(60_000); r.shown(249_000);
        }
    }

    @Test public void anEstablishedPreviousStartAndSpanRemainFullyOld() throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.first(); r.sheet(0, "B");
        r.simple(350, 1_000_000, 24_000, 307_000);
        r.tick(60_000); assertFalse(r.music.timesShown());
        r.simple(60_001, 1_000_000, 4_000, 249_000);
        r.shown(249_000);
    }
}
