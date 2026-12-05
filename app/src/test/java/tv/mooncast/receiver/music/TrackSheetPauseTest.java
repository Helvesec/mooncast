package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackPlaybackState;

/** The sheet is shown before its state, but its own audio anchor survives that pause. */
public class TrackSheetPauseTest {
    @Test public void nextDuringPauseKeepsItsReportWhenTheSheetPrecedesItsPause()
            throws Exception {
        for (boolean sheetFirst : new boolean[] {false, true}) {
            for (boolean repeated : new boolean[] {false, true}) {
                TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.first();
                r.at(0); r.state(TrackPlaybackState.PAUSED);
                r.simple(5_000, 30_000_000, 0, 249_000);
                r.at(5_010);
                if (!sheetFirst) r.state(TrackPlaybackState.PAUSED);
                r.sheet(5_010, "B");
                if (sheetFirst) r.state(TrackPlaybackState.PAUSED);
                assertFalse(r.music.timesShown());
                r.at(10_000); r.state(TrackPlaybackState.PLAYING);
                if (repeated) r.simple(10_005, 30_000_000, 205, 249_000);
                r.at(10_100); r.hear(30_000_000 + 600 * 44_100 / 1000);
                r.tick(10_100); r.shown(249_000);
                assertEquals(600, r.music.positionMs(), 1);
            }
        }
    }

    @Test public void aPauseWithoutANewSheetStillDiscardsTheOldPendingSeek() throws Exception {
        TrackTimesTest.Rig r = new TrackTimesTest.Rig(); r.first();
        r.at(0);
        long heard = r.output.samplePosition;
        r.music.onProgress(new tv.mooncast.receiver.airplay.TrackProgress(90_000, 307_000,
                r.ns, heard + 44_100, 44_100), r.ns);
        r.state(TrackPlaybackState.PAUSED);
        r.at(2_000); r.state(TrackPlaybackState.PLAYING);
        r.hear(heard + 44_100); r.tick(2_000);
        assertTrue("a prior seek does not become the pause's own anchor",
                r.music.positionMs() < 30_000);
    }
}
