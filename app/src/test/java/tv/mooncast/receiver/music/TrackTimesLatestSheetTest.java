package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import java.lang.reflect.Field;
import org.junit.Test;

/** A delayed own report follows a repeated sheet before the spectator skips again. */
public class TrackTimesLatestSheetTest {
    @Test public void twoSkipsNeverHandTheMiddleTitlesLateOwnReportToTheThird()
            throws Exception {
        for (long delay : new long[] {513, 573, 883, 931, 2_622}) {
            for (long gap : new long[] {20, 110, 287}) {
                for (boolean stale : new boolean[] {false, true}) {
                    TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.first();
                    r.sheet(0, "B"); r.sheet(delay - 3, "B");
                    r.simple(delay, 30_000_000, delay, 249_000); r.shown(249_000);
                    long next = delay + gap;
                    r.sheet(next, "C");
                    if (stale) r.simple(next + 4, 30_000_000, next + 4, 249_000);
                    r.tick(next + 300); assertFalse(r.music.timesShown());
                    r.sheet(next + 510, "C");
                    r.simple(next + 513, 60_000_000, 513, 200_000);
                    r.shown(200_000); assertEquals(713, r.music.positionMs(), 1);
                }
            }
        }
    }

    @Test public void aLoneReportUnderAnOldSpanlessSheetStillGoesToTheAdjacentTitle()
            throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig();
        r.sheet(-21_000, "A"); r.simple(-13, 30_000_000, 32_000, 249_000);
        r.sheet(0, "B"); r.tick(299); assertFalse(r.music.timesShown());
        r.tick(300); r.shown(249_000);
    }

    @Test public void endingTheSessionForgetsBothSheetAgeMarkers() throws Exception {
        TrackTimes times = new TrackTimes(new TrackClock(() -> null));
        for (String name : new String[] {"sheetNs", "firstSpanAfterSheetNs"}) {
            Field field = TrackTimes.class.getDeclaredField(name); field.setAccessible(true);
            field.setLong(times, 123);
        }
        times.forget();
        for (String name : new String[] {"sheetNs", "firstSpanAfterSheetNs"}) {
            Field field = TrackTimes.class.getDeclaredField(name); field.setAccessible(true);
            assertEquals(name, Long.MIN_VALUE, field.getLong(times));
        }
    }
}
