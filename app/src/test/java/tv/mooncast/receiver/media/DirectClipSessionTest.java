package tv.mooncast.receiver.media;

import static org.junit.Assert.*;

import org.junit.Test;
import tv.mooncast.receiver.media.DirectMusicClipTest.Fixture;

public class DirectClipSessionTest {
    @Test public void endingTheSessionWhileVisibleForgetsTheDirectMusicDepartureRule() {
        for (boolean closing : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                NotingPlayer first = f.play();
                f.attach();
                f.prepare(first);
                f.media.onSessionEnded();
                assertFalse(first.released);
                f.leave(closing);
                assertTrue(first.released);
                assertTrue(f.cards.isEmpty());
                assertEquals(1, f.viewerLeft);
                assertEquals(1, f.sessionCloses);
            }
        }
    }
}
