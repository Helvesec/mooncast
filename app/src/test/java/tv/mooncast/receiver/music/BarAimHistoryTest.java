package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;

public final class BarAimHistoryTest {
    @Test public void aLongPausedSeriesClosesOnlyUnreachableOrdersWithoutCountingThem() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.pause(true);
        for (int i = 0; i < 12; i++) rig.tap(i * 800L, i % 2 == 0);
        rig.at(40_000);
        assertEquals(10, count(rig, "reason=superseded"));
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
        rig.pause(false);
        rig.at(45_000);
        assertTrue(count(rig, "Bar aim expiration reason=no_confirmation") <= 2);
        assertEquals(12, count(rig, "Bar aim expiration"));
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
    }

    @Test public void busyCanRestoreTheOrderWhosePredecessorStillProvesMovement() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.tap(1_000, true);
        rig.tap(1_750, false);
        rig.busyUntil = 2_600;
        rig.down(2_500, true, 0);
        rig.at(2_520);
        rig.report(72_405);
        assertEquals(BarAim.AppState.MOVING, rig.aim.appState());
    }

    @Test public void pausingAThreeOrderChainDoesNotCountADetachedOrder() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.tap(1_000, true);
        rig.tap(1_750, false);
        rig.tap(2_500, true);
        rig.at(2_600);
        rig.pause(true);
        rig.at(30_000);
        rig.pause(false);
        rig.at(35_000);
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
        rig.tap(36_000, true);
        rig.at(39_000);
        assertEquals("only this new unpaused expiry counts", BarAim.AppState.UNKNOWN,
                rig.aim.appState());
    }

    @Test public void aPreviousConfirmationCannotOrphanAPausedAncestorWhileLastIsInFlight() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.pause(true);
        rig.tap(0, true);
        rig.tap(800, true);
        rig.acknowledges = false;
        rig.tap(1_600, true);
        rig.at(1_650);
        rig.report(80_015);
        rig.at(1_700);
        rig.orders.get(2).completion().accept(tv.mooncast.receiver.airplay.MusicCommand.Result.ACKNOWLEDGED);
        assertEquals(1, count(rig, "reason=superseded"));
        rig.at(30_000);
        rig.pause(false);
        rig.at(35_000);
        assertEquals(2, count(rig, "Bar aim expiration"));
    }

    private static long count(MeasuredBarSender rig, String text) {
        return rig.journal.stream().filter(s -> s.contains(text)).count();
    }
}
