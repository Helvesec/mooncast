package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

public final class BarAimPausedPollingTest {
    @Test public void aPausedConfirmationDoesNotPollUntilPlaybackResumes() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(60_000);
        rig.state(true);
        rig.tap(true);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        long target = rig.targets().get(0);
        rig.report(target + 15, BarAimMusicRig.LENGTH, 0);
        int before = rig.hundredMsTasks;
        rig.advance(10_000);
        assertEquals("no handoff poll is useful while sender playback is paused",
                before, rig.hundredMsTasks);
        assertEquals(target, rig.music.barAim().shownPositionMs());
        rig.state(false);
        rig.advance(100);
        assertEquals(rig.music.positionMs(), rig.music.barAim().shownPositionMs());
        assertTrue("resume re-arms the handoff", rig.hundredMsTasks > before);
    }
}
