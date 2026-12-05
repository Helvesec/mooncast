package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

public final class BarAimHiddenQueueTest {
    @Test public void aPressAfterAnUnansweredHoldStartsFromTheClock() {
        MeasuredBarSender rig = unansweredHold(3_000);
        rig.down(3_500, true, 0);
        assertEquals(rig.positionMs() + 10_000, rig.aim.shownPositionMs());
    }

    @Test public void aLateReplyCannotRevealTheHiddenTrailingTarget() {
        MeasuredBarSender rig = unansweredHold(3_000);
        for (long at = 3_300; at <= 6_700; at += 50) {
            rig.at(at);
            if (at == 4_000)
                rig.orders.get(0).completion().accept(MusicCommand.Result.ACKNOWLEDGED);
            assertEquals("hidden target at " + at, rig.positionMs(), rig.aim.shownPositionMs());
        }
        assertEquals(2, rig.orders.size());
        assertEquals(4_700, rig.orders.get(1).atMs());
    }

    @Test public void aLongDelayedTrailingOrderAlsoLeavesTheClockVisible() {
        MeasuredBarSender rig = unansweredHold(3_000);
        rig.at(30_000);
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        rig.orders.get(0).completion().accept(MusicCommand.Result.ACKNOWLEDGED);
        rig.at(30_700);
        assertEquals(2, rig.orders.size());
        assertEquals(440_700, rig.orders.get(1).targetMs());
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
    }

    @Test public void aPressAfterAShortExpiredHoldDoesNotUseItsHiddenTarget() {
        MeasuredBarSender rig = unansweredHold(500);
        // No display read between expiration and the new press may repair its base.
        rig.down(1_200, true, 0);
        assertEquals(rig.positionMs() + 10_000, rig.aim.shownPositionMs());
    }

    private static MeasuredBarSender unansweredHold(long durationMs) {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.acknowledges = false;
        rig.hold(0, durationMs, true);
        return rig;
    }
}
