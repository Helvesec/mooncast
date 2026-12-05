package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;

public final class BarAimRetryJournalTruthTest {
    @Test public void theSingleDepartureDescribesTheAttemptThatPassedBusy() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.busyUntil = 1_000;
        rig.tap(0, true);
        rig.at(1_200);
        assertEquals(1, rig.orders.size());
        MeasuredBarSender.Order sent = rig.orders.get(0);
        assertTrue("departure must describe the target and actual accumulated retry wait",
                rig.journal.stream().anyMatch(line -> line.startsWith("Bar aim order=start ")
                        && line.contains("target_ms=" + sent.targetMs())
                        && line.contains("reason=press")
                        && line.contains("wait_ms=" + sent.atMs())
                        && line.contains("wait_reason=retry")));
        assertEquals(1, rig.journal.stream().filter(line -> line.startsWith("Bar aim order=")
                && line.contains(" target_ms=")).count());
    }
}
