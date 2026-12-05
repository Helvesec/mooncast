package tv.mooncast.receiver.media;

import static org.junit.Assert.*;
import org.junit.Test;
import tv.mooncast.receiver.media.DirectMusicClipTest.Fixture;

public class ClipArrivalTest {
    @Test public void aNewPresenceAfterLeavingTheKeptScreenHasItsOwnArrival() {
        for (boolean music : new boolean[] {false, true}) {
            for (boolean prepare : new boolean[] {false, true}) {
                try (Fixture f = new Fixture()) {
                    f.music = music;
                    NotingPlayer first = f.play();
                    f.attach();
                    f.prepare(first);
                    first.reports.onEnd();
                    f.main.pass(500);
                    f.media.leaveKeptScreen(f, ScreenStop.VIEWER_LEFT, false, () -> music);
                    f.focus.screenInFront(false);
                    NotingPlayer next = f.play();
                    assertEquals(2, f.initial.size());
                    assertEquals(2, f.requests);
                    f.main.pass(200);
                    f.focus.onLost();
                    assertFalse(next.released);
                    assertEquals(0, f.yielded);
                    if (prepare) {
                        f.prepare(next);
                        assertTrue(next.running);
                        assertEquals(3, f.requests);
                        f.focus.onLost();
                    } else {
                        f.main.pass(2_799);
                        assertFalse(next.released);
                        f.main.pass(1);
                    }
                    assertTrue(next.released);
                    assertEquals(1, f.yielded);
                }
            }
        }
    }

    @Test public void aPresenceRetainedInTheBubbleHasNoNewArrival() {
        for (boolean music : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                f.music = music;
                NotingPlayer first = f.play();
                f.attach();
                f.prepare(first);
                f.leave(false);
                first.reports.onEnd();
                f.main.pass(500);
                NotingPlayer next = f.play();
                assertEquals(1, f.initial.size());
                assertEquals(1, f.requests);
                f.main.pass(200);
                f.focus.onLost();
                assertTrue(next.released);
                assertEquals(1, f.yielded);
                assertTrue(f.failures.isEmpty());
            }
        }
    }
}
