package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

public final class BarAimResumeExpiryTest {
    @Test public void reopeningWithoutOutputCannotKeepAnUnmovedAimAlive() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(60_000);
        rig.tap(true);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        rig.advance(500);
        rig.state(true);
        rig.closeStream();
        rig.advance(9_500);
        rig.music.onViewerCommand(MusicCommand.PLAY);
        rig.replyLast(MusicCommand.Result.ACCEPTED);
        rig.reopenStream();
        rig.state(false);
        rig.playing = false;
        assertNull(rig.audioPosition());
        rig.report(rig.music.positionMs(), BarAimMusicRig.LENGTH, 0);
        rig.advance(50);
        rig.playing = true;
        rig.advance(30_000);
        assertEquals(rig.music.positionMs(), rig.music.barAim().shownPositionMs());
        assertTrue(rig.confirmed.isEmpty());
    }

    @Test public void naturalPlaybackAfterResumeCannotConfirmAnOldOrder() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.tap(0, true);
        rig.at(500);
        rig.pause(true);
        rig.at(10_000);
        rig.pause(false);
        rig.at(20_000);
        rig.report(70_500);
        assertEquals(BarAim.AppState.UNKNOWN, rig.aim.appState());
        assertTrue(rig.accepted.isEmpty());
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
    }
}
