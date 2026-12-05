package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

public final class BarAimRefusalTest {
    @Test public void aDefinitiveRefusalExpiresEvenInPause() {
        for (MusicCommand.Result result : new MusicCommand.Result[] {
                MusicCommand.Result.REJECTED, MusicCommand.Result.CLOSED,
                MusicCommand.Result.UNAVAILABLE}) {
            MeasuredBarSender rig = new MeasuredBarSender();
            rig.pause(true);
            rig.delayedRefusal = result;
            rig.refusedAfterMs = 5;
            rig.tap(0, true);
            rig.at(10_000);
            assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
            assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
            assertTrue(rig.journal.stream().anyMatch(line -> line.startsWith(
                    "Bar aim expiration reason=transport_" + result.name().toLowerCase(java.util.Locale.ROOT))));
        }
    }
}
