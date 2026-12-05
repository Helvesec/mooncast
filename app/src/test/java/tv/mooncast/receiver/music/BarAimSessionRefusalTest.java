package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

public final class BarAimSessionRefusalTest {
    @Test public void aClosedOrRejectedPositionRouteDisablesSessionPreviews() {
        for (MusicCommand.Result result : new MusicCommand.Result[] {
                MusicCommand.Result.CLOSED, MusicCommand.Result.REJECTED}) {
            MeasuredBarSender rig = new MeasuredBarSender();
            rig.tap(0, true);
            rig.at(500);
            assertEquals(BarAim.AppState.MOVING, rig.aim.appState());
            rig.silent();
            rig.delayedRefusal = result;
            rig.refusedAfterMs = 5;
            rig.hold(800, 2_000, true);
            rig.at(3_500);
            rig.down(3_500, true, 0);
            assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
            rig.closeStream();
            rig.reopenStream();
            assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
            assertEquals(1, rig.journal.stream().filter(line -> line.startsWith(
                    "Bar aim unavailable reason=")).count());
        }
    }
}
