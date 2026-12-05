package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

public final class BarAimDiscardedBusyTest {
    @Test public void aBusyStartReplacedByTheEndDoesNotGiveTheEndItsRetryReason() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.reports = false;
        rig.refusedAfterMs = 1_400;
        rig.delayedRefusal = MusicCommand.Result.BUSY;
        rig.tap(0, true);
        rig.tap(100, true);
        rig.at(1_500);
        assertEquals(1, dropped(rig, "start", "replaced"));
        assertTrue(rig.journal.stream().anyMatch(s -> s.startsWith("Bar aim order=end ")
                && s.contains(" submitted_at_ms=") && s.contains("wait_reason=in_flight")));
    }

    @Test public void aBusyEndReplacedByANewStartHasItsOwnDropLine() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.tap(0, true);
        rig.tap(100, true);
        rig.at(700);
        rig.refusedAfterMs = 200;
        rig.delayedRefusal = MusicCommand.Result.BUSY;
        rig.tap(800, true);
        rig.at(1_000);
        assertEquals(1, dropped(rig, "end", "replaced"));
        assertTrue(rig.journal.stream().anyMatch(s -> s.startsWith("Bar aim order=start ")
                && s.contains(" submitted_at_ms=") && s.contains("wait_reason=in_flight")));
    }

    @Test public void aBusyReplyFromAnAbandonedGenerationIsExplicitlyDropped() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.refusedAfterMs = 200;
        rig.delayedRefusal = MusicCommand.Result.BUSY;
        rig.tap(0, true);
        rig.aim.abandon();
        rig.tap(100, true);
        rig.at(800);
        assertEquals(1, dropped(rig, "start", "abandoned"));
        assertTrue(rig.journal.stream().anyMatch(s -> s.startsWith("Bar aim order=start ")
                && s.contains(" submitted_at_ms=") && s.contains("wait_reason=in_flight")));
    }

    private static long dropped(MeasuredBarSender rig, String phase, String reason) {
        String expected = "Bar aim order=" + phase + " dropped reason=" + reason;
        return rig.journal.stream().filter(expected::equals).count();
    }
}
