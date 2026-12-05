package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackProgress;

public final class BarAimUnanchoredSenderTest {
    @Test public void aSenderWithoutRtpInfoCanConfirmAndFinishTheNextHold() {
        BarAimMusicRig rig = new BarAimMusicRig();
        rig.open(60_000);
        rig.tap(true);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        long target = rig.targets().get(0);
        rig.music.onProgress(new TrackProgress(target + 15, BarAimMusicRig.LENGTH,
                rig.nanoTime(), -1, BarAimMusicRig.RATE), rig.nanoTime());
        assertEquals(BarAim.AppState.MOVING, rig.music.barAim().appState());
        assertEquals(List.of(MusicCommand.position(target)), rig.confirmed);
        rig.advance(800);
        rig.down(true, 0);
        rig.replyLast(MusicCommand.Result.ACKNOWLEDGED);
        int repeats = 0;
        long previous = 0;
        for (long elapsed = 400; elapsed <= 3_000; elapsed += 50) {
            rig.advance(elapsed - previous);
            previous = elapsed;
            rig.down(true, ++repeats);
        }
        rig.up(true, repeats);
        rig.advance(300);
        assertEquals("start and end of the next hold must both leave", 3, rig.targets().size());
        assertTrue(rig.targets().get(2) > rig.targets().get(1) + 10_000);
        assertTrue(rig.journal.stream().anyMatch(s -> s.startsWith("Bar aim order=end ")));
    }
}
