package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import org.junit.Test;

/** A new output relation for the same item is never held for the next title. */
public class TrackTimesReanchorTest {
    @Test public void theReopenedTrackNeverLendsItsRetouchedLengthToTheNextTitle()
            throws Exception {
        for (long next : new long[] {1_000, 1_800, 2_400, 3_400, 4_500}) {
            TrackTimesTest.Rig r = new TrackTimesTest.Rig();
            r.sheet(-20_000, "A"); r.simple(-19_990, 1_000_000, 60_000, 329_740);
            r.music.onSoundClosed(); r.music.onSoundOpened();
            r.simple(0, 900_000_000, 80_000, 329_720); r.shown(329_720);
            assertEquals(80_200, r.music.positionMs(), 1);
            r.sheet(9, "A"); r.tick(500);
            r.sheet(next, "B"); assertFalse(r.music.timesShown());
            r.simple(next + 11, 910_000_000, 11, 329_720);
            assertFalse(r.music.timesShown());
            r.simple(next + 513, 910_000_000, 513, 249_000); r.shown(249_000);
            assertEquals(713, r.music.positionMs(), 1);
        }
    }

    @Test public void smallRetouchesBelongToTheShownTrackDespiteTheirNewStreamBase()
            throws Exception {
        for (long correction : new long[] {-150, -119, -21, 21, 119, 150}) {
            TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.first();
            r.simple(0, 30_000_000, 70_000, 307_000 + correction);
            r.shown((307_000 + correction) * 44_100 / 1000 * 1000 / 44_100);
            assertEquals(70_200, r.music.positionMs(), 1);
        }
    }
}
