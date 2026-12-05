package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;

public final class BarAimQueuedResetTest {
    @Test public void aQueuedImmobilePressSurvivesSetupWithoutExposingItsTarget() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.tap(0, true);
        rig.tap(3_000, true);
        rig.at(5_000);
        assertEquals(BarAim.AppState.IMMOBILE, rig.aim.appState());
        rig.tap(6_000, true);
        rig.tap(6_400, true);
        rig.at(6_500);
        rig.aim.streamOpened();
        for (long at = 6_500; at <= 7_000; at += 50) {
            rig.at(at);
            assertEquals("hidden target at " + at, rig.positionMs(), rig.aim.shownPositionMs());
        }
        assertEquals(4, rig.orders.size());
        assertEquals(6_710, rig.orders.get(3).atMs());
        assertFalse(rig.journal.stream().anyMatch(s -> s.contains("dropped reason=inactive")));
        assertTrue(rig.journal.contains("Bar aim clock reason=capability_reset pending=true"));
        long from = rig.positionMs();
        rig.down(7_000, true, 0);
        assertEquals(from + 10_000, rig.aim.shownPositionMs());
    }
}
