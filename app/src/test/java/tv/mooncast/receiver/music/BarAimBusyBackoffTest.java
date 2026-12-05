package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import java.util.List;
import org.junit.Test;

public final class BarAimBusyBackoffTest {
    @Test public void oneBusySubmissionHasOneDepartureAndOneBusyLine() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.busyUntil = 1_000;
        rig.tap(0, true);
        rig.at(1_200);
        assertEquals(List.of(0L, 50L, 150L, 350L, 550L, 750L, 950L, 1_150L), rig.attempts);
        assertEquals(1, rig.journal.stream().filter(line -> line.startsWith("Bar aim order=")
                && line.contains(" target_ms=")).count());
        assertEquals(1, rig.journal.stream().filter(line -> line.contains(" busy reason=")).count());
        assertEquals(1, rig.orders.size());
        assertEquals("retries without display changes do not redraw", 1, rig.changes);
    }
}
