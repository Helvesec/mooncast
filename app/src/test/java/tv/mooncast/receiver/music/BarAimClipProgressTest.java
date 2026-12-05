package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackProgress;

public final class BarAimClipProgressTest {
    @Test public void localClipPositionsDoNotEnterTheSenderAim() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(60_000);
        rig.journal.clear();
        for (int n = 0; n < 40; n++) {
            rig.music.onProgress(new TrackProgress(n * 250, 30_000, rig.nanoTime()), rig.nanoTime());
            rig.advance(250);
        }
        assertFalse(rig.journal.stream().anyMatch(line -> line.startsWith("Bar aim")));
    }

    @Test public void aReportThatExpiresAnOrderDoesNotAlsoGiveItAVerdict() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.pause(true);
        rig.tap(0, true);
        rig.at(10_000);
        rig.pause(false);
        rig.journal.clear();
        rig.now = 13_000; // A report is handled before the delayed main-thread timer.
        rig.aim.progress(60_000);
        assertTrue(rig.journal.stream().anyMatch(line -> line.contains("expiration reason=resume_report")));
        assertTrue(rig.journal.stream().noneMatch(line -> line.contains("verdict=")));
    }

    @Test public void onlyAnOutstandingOrderGetsAProgressVerdict() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.report(60_000);
        assertTrue(rig.journal.stream().noneMatch(line -> line.contains("verdict=")));
        rig.tap(0, true);
        rig.at(130);
        long verdicts = rig.journal.stream().filter(line -> line.contains("verdict=")).count();
        rig.report(70_015);
        assertEquals(verdicts, rig.journal.stream().filter(line -> line.contains("verdict=")).count());
    }
}
