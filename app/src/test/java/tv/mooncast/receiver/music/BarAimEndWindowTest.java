package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;

public final class BarAimEndWindowTest {
    @Test public void aLateConfirmationCanAdvancePastTheEndGuard() {
        assertConfirms(1_015, 64_594);
    }

    @Test public void aPromptConfirmationStillMatchesTheEndGuard() {
        assertConfirms(130, 64_015);
    }

    private static void assertConfirms(long atMs, long positionMs) {
        MeasuredBarSender rig = new MeasuredBarSender(-230, 60_000);
        rig.duration = 65_000;
        rig.silent();
        rig.tap(0, true);
        assertEquals(64_000, rig.orders.get(0).targetMs());
        rig.at(atMs);
        rig.report(positionMs);
        assertEquals(BarAim.AppState.MOVING, rig.aim.appState());
        assertEquals(1, rig.accepted.size());
    }
}
