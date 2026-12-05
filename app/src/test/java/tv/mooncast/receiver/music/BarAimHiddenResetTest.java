package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

public final class BarAimHiddenResetTest {
    @Test public void reopeningCannotRevealATargetMadeWhileImmobile() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.tap(0, true);
        rig.tap(3_000, true);
        rig.tap(6_000, true);
        rig.at(6_500);
        rig.pause(true);
        rig.closeStream();
        rig.at(12_000);
        rig.pause(false);
        rig.reopenStream();
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        long base = rig.positionMs();
        rig.down(12_000, true, 0);
        assertEquals(base + 10_000, rig.targets().get(3).longValue());
    }

    @Test public void aLateBusyReplyCannotRevealAnImmobileTarget() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.tap(0, true);
        rig.refusedAfterMs = 1_400;
        rig.delayedRefusal = MusicCommand.Result.BUSY;
        rig.tap(3_000, true);
        rig.at(4_400);
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        rig.at(4_500);
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        rig.down(4_600, true, 0);
        assertEquals(rig.positionMs() + 10_000, rig.aim.shownPositionMs());
    }
}
