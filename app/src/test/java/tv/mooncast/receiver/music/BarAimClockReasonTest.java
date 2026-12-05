package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;

public final class BarAimClockReasonTest {
    @Test public void aHeldGestureLogsTheExpiryAsSoonAsTheBarBecomesImmobile() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.onChanged = () -> rig.aim.shownPositionMs();
        rig.tap(0, true);
        rig.at(2_000);
        rig.down(3_000, true, 0);
        for (int i = 1; i <= 9; i++) rig.down(3_200 + i * 200L, true, i);
        assertEquals(BarAim.AppState.IMMOBILE, rig.aim.appState());
        assertEquals(2, rig.journal.stream().filter(s ->
                s.equals("Bar aim clock reason=no_confirmation")).count());
        rig.up(5_040, true);
        rig.at(5_400);
        assertFalse(rig.journal.contains("Bar aim clock reason=settled"));
    }

    @Test public void anOlderExpiryNamesTheImmediateImmobileClockHandoff() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.onChanged = () -> rig.aim.shownPositionMs();
        rig.tap(0, true);
        rig.tap(800, true);
        rig.tap(1_600, true);
        rig.at(2_800);
        assertEquals(BarAim.AppState.IMMOBILE, rig.aim.appState());
        assertTrue(rig.journal.contains("Bar aim clock reason=no_confirmation"));
        assertFalse(rig.journal.contains("Bar aim clock reason=applied"));
    }

    @Test public void aHiddenPendingEndDoesNotLogTheSameClockReturnTwice() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.tap(0, true);
        rig.at(2_000);
        rig.acknowledges = false;
        rig.down(3_000, true, 0);
        rig.down(3_400, true, 1);
        rig.up(3_450, true);
        rig.at(4_000);
        assertEquals(BarAim.AppState.IMMOBILE, rig.aim.appState());
        assertEquals(1, rig.journal.stream().filter(s ->
                s.startsWith("Bar aim clock reason=no_ack")).count());
    }

    @Test public void anImmediateScreenRefreshKeepsTheExpiryReasonWhenBecomingImmobile() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.onChanged = () -> rig.aim.shownPositionMs();
        rig.tap(0, true);
        rig.at(2_000);
        rig.tap(3_000, true);
        rig.at(5_000);
        assertEquals(BarAim.AppState.IMMOBILE, rig.aim.appState());
        assertFalse(rig.journal.contains("Bar aim clock reason=applied"));
        assertEquals(2, rig.journal.stream().filter(s ->
                s.equals("Bar aim clock reason=no_confirmation")).count());
    }
}
