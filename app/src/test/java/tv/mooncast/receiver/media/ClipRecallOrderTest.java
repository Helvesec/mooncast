package tv.mooncast.receiver.media;

import static org.junit.Assert.*;

import org.junit.Test;
import tv.mooncast.receiver.media.DirectMusicClipTest.Fixture;

public class ClipRecallOrderTest {
    @Test public void bothReturningScenesMarkTheRecallBeforeTellingTheMusicHost() {
        for (boolean musicScreen : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                f.music = true;
                NotingPlayer first = f.play();
                f.attach();
                f.prepare(first);
                f.leave(false);
                f.seen = () -> {
                    f.media.onSessionEnded();
                    assertTrue("the recall is still heard alone inside the host callback",
                            first.released);
                };
                if (musicScreen) f.media.onMusicScreenInFront(true);
                else f.media.onAppHome(true, false);
                assertEquals("an ended player cannot ask for its screen", 1, f.screens);
                assertFalse(f.media.showing());
            }
        }
    }
}
