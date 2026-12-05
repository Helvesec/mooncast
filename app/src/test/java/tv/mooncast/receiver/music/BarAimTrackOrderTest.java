package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackInfo;

public final class BarAimTrackOrderTest {
    @Test public void progressBeforeMetadataDoesNotEraseTheFirstGesture() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(60_000);
        long duration = 300_000;
        rig.report(1_000, duration, -230);
        TrackInfo next = new TrackInfo("\u25cb", "", "");
        rig.music.onTrackInfo(next, rig.nanoTime());
        rig.tap(true);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        rig.advance(115);
        rig.tap(true);
        long aim = rig.music.barAim().shownPositionMs();
        rig.music.onTrackInfo(next, rig.nanoTime());
        assertEquals(aim, rig.music.barAim().shownPositionMs());
        rig.report(rig.targets().get(0) + 15, duration, -230);
        assertEquals(BarAim.AppState.MOVING, rig.music.barAim().appState());
        assertEquals(aim, rig.music.barAim().shownPositionMs());
        rig.advance(600);
        assertEquals(2, rig.targets().size());
        assertTrue(rig.targets().get(1) > rig.targets().get(0) + 9_000);
    }
}
