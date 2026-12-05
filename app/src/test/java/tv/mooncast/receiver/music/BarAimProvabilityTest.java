package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;

public final class BarAimProvabilityTest {
    @Test public void delayedReportsDuringAReversalCannotDeclareImmobile() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.reportDelayMs = 800;
        rig.tap(0, true);
        rig.tap(400, false);
        rig.at(3_000);
        assertNotEquals(BarAim.AppState.IMMOBILE, rig.aim.appState());
    }

    @Test public void aPreviousOrderCanProveMovementWithoutApplyingEitherOrder() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.tap(0, true);
        rig.down(1_000, false, 0);
        rig.at(1_015);
        rig.report(70_015);
        assertTrue(rig.journal.contains("Bar aim progress verdict=previous position_ms=70015 age_ms=1015"));
        assertEquals(BarAim.AppState.MOVING, rig.aim.appState());
        assertTrue(rig.accepted.isEmpty());
        rig.up(1_040, false);
        rig.at(1_512);
        rig.report(61_015);
        assertEquals(BarAim.AppState.MOVING, rig.aim.appState());
        assertTrue(rig.accepted.isEmpty());
        assertTrue(rig.journal.stream().anyMatch(s -> s.contains("verdict=previous")));
    }

    @Test public void anUnprovableExpiryWithoutAnyReportCannotDeclareImmobile() {
        MeasuredBarSender rig = new MeasuredBarSender(-230, 500);
        rig.silent();
        rig.tap(0, false);
        rig.at(2_500);
        rig.tap(3_000, false);
        rig.at(6_000);
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
        assertTrue(rig.journal.stream().anyMatch(s -> s.contains("expiration")
                && s.contains("provable=false")));
    }

    @Test public void twoSmallBackwardMovesAtTheStartAreNotFailedProofs() {
        MeasuredBarSender rig = new MeasuredBarSender(-230, 500);
        rig.tap(0, false);
        rig.tap(400, false);
        for (long at = 450; at <= 3_000; at += 50) {
            rig.at(at);
            assertNotEquals(BarAim.AppState.IMMOBILE, rig.aim.appState());
        }
        assertTrue(rig.journal.stream().anyMatch(s -> s.contains("expiration")
                && s.contains("provable=false")));
    }
}
