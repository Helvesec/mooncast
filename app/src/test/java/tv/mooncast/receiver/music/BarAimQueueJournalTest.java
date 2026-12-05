package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

public final class BarAimQueueJournalTest {
    @Test public void aTrailingOrderLogsItsActualTransportWait() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.acknowledges = false;
        rig.tap(0, true);
        rig.tap(100, true);
        rig.at(1_400);
        rig.orders.get(0).completion().accept(MusicCommand.Result.ACKNOWLEDGED);
        rig.at(2_100);
        rig.orders.get(1).completion().accept(MusicCommand.Result.ACKNOWLEDGED);
        assertTrue(rig.journal.contains("Bar aim order=end target_ms=82100 reason=released"
                + " wait_ms=1660 wait_reason=in_flight submitted_at_ms=2100 result=acknowledged"));
    }

    @Test public void aBusyRetryKeepsTheOriginalReason() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.busyUntil = 1;
        rig.tap(0, true);
        rig.at(100);
        assertTrue(rig.journal.stream().anyMatch(line -> line.contains(" busy reason=busy")));
        assertTrue(rig.journal.stream().filter(line -> line.contains("target_ms="))
                .noneMatch(line -> line.contains("reason=busy")));
    }

    @Test public void anAbandonedQueuedEndHasADropLine() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.tap(0, true);
        rig.tap(100, true);
        rig.at(440);
        rig.aim.abandon();
        assertTrue(rig.journal.contains("Bar aim order=end dropped reason=abandoned"));
    }
}
