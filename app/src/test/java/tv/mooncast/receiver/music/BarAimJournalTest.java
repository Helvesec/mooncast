package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

public final class BarAimJournalTest {
    @Test public void arrowLinesContainOnlyTheActionSideAndRepeatCount() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.down(0, true, 0);
        rig.down(400, true, 1);
        rig.up(450, true);
        rig.down(500, false, 0);
        rig.up(540, false);
        assertEquals(List.of(
                "Bar aim DOWN direction=right repeatCount=0",
                "Bar aim DOWN direction=right repeatCount=1",
                "Bar aim UP direction=right repeatCount=0",
                "Bar aim DOWN direction=left repeatCount=0",
                "Bar aim UP direction=left repeatCount=0"), rig.journal.stream()
                .filter(line -> line.startsWith("Bar aim DOWN") || line.startsWith("Bar aim UP"))
                .toList());
    }

    @Test public void ordersDescribeTheirTargetReasonAndImposedWait() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.tap(0, true);
        rig.tap(115, true);
        rig.at(720);
        assertTrue(rig.journal.contains("Bar aim step direction=right target_ms=70000"));
        assertTrue(rig.journal.contains(
                "Bar aim order=start target_ms=70000 reason=press wait_ms=0 wait_reason=none submitted_at_ms=0 result=acknowledged"));
        assertTrue(rig.journal.contains("Bar aim order=end reason=released queued=true wait_reason=gap"));
        assertTrue(rig.journal.contains(
                "Bar aim order=end target_ms=80710 reason=released wait_ms=255 wait_reason=gap submitted_at_ms=710 result=acknowledged"));
    }

    @Test public void onlyPendingProgressGivesItsPositionVerdictAndAge() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.tap(0, true);
        rig.at(130);
        rig.at(200);
        rig.report(60_000);
        assertTrue(rig.journal.contains(
                "Bar aim progress verdict=confirmation position_ms=70015 age_ms=130"));
        assertFalse(rig.journal.contains(
                "Bar aim progress verdict=older position_ms=60000 age_ms=200"));
        assertTrue(rig.journal.contains("Bar aim app=MOVING"));
        rig.closeStream();
        rig.reopenStream();
        assertTrue(rig.journal.contains("Bar aim app=UNKNOWN"));
    }

    @Test public void expirationAndClockReturnHaveTheSameReason() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.tap(0, true);
        rig.at(2_000);
        assertTrue(rig.journal.contains("Bar aim expiration reason=no_confirmation age_ms=2000 provable=true"));
        assertTrue(rig.journal.contains("Bar aim clock reason=no_confirmation"));
        rig.tap(3_000, true);
        rig.at(5_000);
        assertTrue(rig.journal.contains("Bar aim app=IMMOBILE"));
    }

    @Test public void aMissingAckIsDistinguishableFromAnUnconfirmedAck() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.reports = false;
        rig.acknowledges = false;
        rig.tap(0, true);
        rig.at(1_000);
        assertTrue(rig.journal.contains("Bar aim expiration reason=no_ack age_ms=1000 provable=true"));
        assertTrue(rig.journal.contains("Bar aim clock reason=no_ack"));
    }
}
