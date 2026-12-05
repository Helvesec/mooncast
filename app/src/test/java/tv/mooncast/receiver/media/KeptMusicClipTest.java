package tv.mooncast.receiver.media;

import static org.junit.Assert.*;

import org.junit.Test;
import tv.mooncast.receiver.media.DirectMusicClipTest.Fixture;

public class KeptMusicClipTest {
    @Test public void homeOrAScreenThatClosesOnEitherPathRemembersDirectAndSessionClips() {
        for (boolean music : new boolean[] {false, true}) {
            for (boolean closing : new boolean[] {false, true}) {
                for (boolean explicit : new boolean[] {false, true}) {
                    try (Fixture f = new Fixture()) {
                        f.music = music;
                        NotingPlayer first = f.play();
                        f.attach();
                        f.prepare(first);
                        f.media.onTakenBack();
                        f.main.pass(0);
                        assertTrue(f.media.keepsScreen());
                        assertTrue(f.media.keepsMusicClip());
                        if (explicit) f.media.leaveKeptScreen(f, ScreenStop.VIEWER_LEFT,
                                closing, () -> music);
                        else f.media.onScreenStopped(f, ScreenStop.VIEWER_LEFT,
                                closing, () -> music);
                        f.focus.screenInFront(false);
                        f.main.pass(500);
                        NotingPlayer next = f.play();
                        assertFalse(next.picturesAtLoad);
                        f.prepare(next);
                        assertTrue(next.running);
                        assertEquals(1, f.screens);
                        if (music) {
                            assertTrue(f.cards.isEmpty());
                            assertTrue(f.musicCards.get(f.musicCards.size() - 1));
                        } else f.assertBubble(next);
                    }
                }
            }
        }
    }

    @Test public void aSessionClipAlsoKeepsTheMusicCardAcrossNaturalEnd() {
        try (Fixture f = new Fixture()) {
            f.music = true;
            NotingPlayer first = f.play();
            f.attach();
            f.prepare(first);
            f.leave(false);
            first.reports.onEnd();
            f.main.pass(700);
            NotingPlayer next = f.play();
            f.prepare(next);
            assertFalse(next.picturesAtLoad);
            assertTrue(next.running);
            assertEquals(1, f.screens);
            assertTrue(f.cards.isEmpty());
            assertFalse(f.musicCards.contains(false));
        }
    }
    @Test public void otherAppsOverMusicKeepTheirExistingDepartureButNotTheirNextVideoInTheBubble() {
        for (String app : new String[] {"com.google.ios.youtube", "com.apple.mobilesafari"}) {
                try (Fixture f = new Fixture()) {
                    f.music = true;
                    NotingPlayer first = f.play(app, "sender-a");
                    f.attach();
                    f.prepare(first);
                    f.leave(false);
                    assertTrue("the current session clip still plays for sound", first.running);
                    assertFalse(first.picturesNeeded);
                    first.reports.onEnd();
                    assertEquals(1, f.sessionCloses);
                    f.main.pass(500);
                    NotingPlayer next = f.play(app, "sender-a");
                    assertTrue(next.picturesAtLoad);
                    assertEquals(2, f.screens);
                    assertEquals(2, f.requests);
                }
        }
    }

}
