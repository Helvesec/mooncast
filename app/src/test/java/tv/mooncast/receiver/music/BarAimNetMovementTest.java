package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;

public final class BarAimNetMovementTest {
    @Test public void aBackwardOrderInPauseNeedsRealMovement() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.pause(true);
        rig.tap(0, false);
        rig.at(10_000);
        rig.pause(false);
        rig.report(60_000);
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
        assertTrue(rig.accepted.isEmpty());
        rig.report(50_015);
        assertEquals(BarAim.AppState.MOVING, rig.aim.appState());
    }

    @Test public void aBackwardOrderBeforePauseNeedsRealMovement() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.tap(0, false);
        rig.at(500);
        rig.pause(true);
        rig.at(10_500);
        rig.pause(false);
        rig.report(60_500);
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
        assertTrue(rig.accepted.isEmpty());
    }

    @Test public void reversingAnUnconfirmedForwardOrderCannotProveMovement() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.tap(0, true);
        rig.tap(800, false);
        rig.at(900);
        rig.pause(true);
        rig.at(10_000);
        rig.pause(false);
        rig.report(60_900);
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
        assertTrue(rig.accepted.isEmpty());
    }
}
