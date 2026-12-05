package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

public final class BarAimClosedNaturalTest {
    @Test public void aClosedSendersNaturalPositionCannotProveAThreePressReversal() {
        check(false, true);
    }

    @Test public void aClosedSendersNaturalPositionCannotProveATwoPressReversal() {
        check(false, false);
    }

    @Test public void acceptedPlayCannotTurnClosedClockDriftIntoMovement() {
        check(true, true);
    }

    private static void check(boolean play, boolean third) {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(60_000);
        rig.advance(2_000);
        rig.state(true);
        rig.advance(50);
        rig.state(false);
        rig.advance(2_000);
        rig.closeStream();
        long place = rig.music.positionMs();
        rig.advance(100);
        rig.tap(true);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        rig.advance(800);
        rig.tap(false);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        if (third) {
            rig.advance(800);
            rig.tap(true);
            rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        }
        rig.advance(third ? 1_300 : 2_100);
        assertTrue(rig.music.knownPaused());
        rig.advance(5_000);
        if (play) {
            rig.music.onViewerCommand(MusicCommand.PLAY);
            rig.replyLast(MusicCommand.Result.ACCEPTED);
        }
        rig.reopenStream();
        rig.state(false);
        for (int elapsed = 0; elapsed <= 2_000; elapsed += 250) {
            rig.report(place + elapsed, BarAimMusicRig.LENGTH, 0);
            assertNotEquals(BarAim.AppState.MOVING, rig.music.barAim().appState());
            assertTrue(rig.confirmed.isEmpty());
            rig.advance(250);
        }
    }
}
