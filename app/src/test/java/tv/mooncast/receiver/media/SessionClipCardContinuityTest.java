package tv.mooncast.receiver.media;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.media.DirectMusicClipTest.Fixture;
import tv.mooncast.receiver.music.MusicHost;
import tv.mooncast.receiver.music.NowPlaying;

/** Exercise the real music card model at the media/core notification boundary. */
public class SessionClipCardContinuityTest {
    private static final class Card implements NowPlaying.Screen {
        boolean ended;
        @Override public void onTrackChanged() {}
        @Override public void onMusicEnded() { ended = true; }
    }

    private NowPlaying<String> music(Fixture f, List<Card> cards) {
        NowPlaying<String> music = new NowPlaying<>(new MusicHost() {
                    @Override public void openMusicScreen() { fail("no music screen in the bubble"); }
                    @Override public NowPlaying.Screen layMusicCard() {
                        assertTrue("the first card face already sees the awaited sound",
                                f.media.unseenUnpaused());
                        Card card = new Card();
                        cards.add(card);
                        return card;
                    }
                    @Override public void later(Runnable task, long delay) {
                        f.main.postDelayed(task, delay);
                    }
                    @Override public void onViewerSilenced(boolean silent) {}
                }, f.media);
        f.showing = music::onMediaShowing;
        f.clip = music::onClipUnseen;
        return music;
    }

    @Test public void stopAndNaturalEndKeepTheRealMusicCardThroughTheNextCover() {
        for (boolean natural : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                List<Card> cards = new ArrayList<>();
                NowPlaying<String> music = music(f, cards);
                f.music = true;
                music.onSessionOpened("Test sender");
                music.onScreenLent();
                music.onSoundOpened();
                NotingPlayer first = f.play();
                f.attach();
                f.prepare(first);
                f.leave(false);
                assertEquals(1, cards.size());
                Card original = cards.get(0);
                if (natural) first.reports.onEnd();
                else { f.media.onTakenBack(); f.main.pass(0); }
                // Even an early uncover must not clear the card's unseen state.
                music.onScreenReturned();
                f.main.pass(700);
                assertTrue("the retained clip is sound on its way", f.media.unseenUnpaused());
                // The core posts the next cover before it posts the new play request.
                music.onScreenLent();
                assertFalse(original.ended);
                assertEquals(1, cards.size());
                NotingPlayer next = f.play();
                f.prepare(next);
                assertFalse(next.picturesAtLoad);
                assertFalse(original.ended);
                assertEquals(1, cards.size());
                assertEquals(1, f.initial.size());
                assertEquals(1, f.requests);
                assertEquals(0, f.sessionCloses);
                f.media.onTakenBack();
                f.main.pass(0);
                f.media.giveKeptScreenBack("the sound of its session is back");
                assertFalse(f.media.showing());
                assertEquals(1, f.sessionCloses);
                music.onScreenReturned();
                music.onSoundOpened();
                f.main.pass(2_000);
                assertFalse(original.ended);
                assertEquals(1, cards.size());
            }
        }
    }
    @Test public void leavingTheKeptScreenKeepsOneMusicCardThroughTheNextCover() {
        for (boolean natural : new boolean[] {false, true}) {
            for (boolean closing : new boolean[] {false, true}) {
                try (Fixture f = new Fixture()) {
                    List<Card> cards = new ArrayList<>();
                    NowPlaying<String> music = music(f, cards);
                    f.music = true;
                    music.onSessionOpened("Test sender");
                    music.onScreenLent();
                    music.onSoundOpened();
                    NotingPlayer first = f.play();
                    f.attach();
                    f.prepare(first);
                    if (natural) first.reports.onEnd();
                    else { f.media.onTakenBack(); f.main.pass(0); }
                    f.main.pass(500);
                    f.media.leaveKeptScreen(f, ScreenStop.VIEWER_LEFT, closing, () -> true);
                    f.focus.screenInFront(false);
                    music.onScreenReturned();
                    assertTrue("the music's screen stays lent", f.media.showing());
                    assertTrue(f.media.unseenUnpaused());
                    assertFalse(f.media.keepsScreen());
                    assertEquals(1, cards.size());
                    Card original = cards.get(0);
                    f.main.pass(300);
                    music.onScreenLent();
                    assertFalse(original.ended);
                    NotingPlayer next = f.play();
                    f.prepare(next);
                    f.main.pass(2_000);
                    assertTrue(next.running);
                    assertFalse(next.picturesAtLoad);
                    assertFalse(original.ended);
                    assertEquals(1, cards.size());
                    assertEquals("the first player had closed its presence", 2, f.initial.size());
                    assertEquals(2, f.requests);
                }
            }
        }
    }

    @Test public void leavingLateDoesNotRestartTheWindowAndReturnsTheMusicOnlyOnce() {
        try (Fixture f = new Fixture()) {
            f.music = true;
            NotingPlayer first = f.play();
            f.attach();
            f.prepare(first);
            first.reports.onEnd();
            f.main.pass(1_100);
            f.media.leaveKeptScreen(f, ScreenStop.VIEWER_LEFT, false, () -> true);
            f.main.pass(399);
            assertTrue(f.media.showing());
            f.main.pass(1);
            assertFalse(f.media.showing());
            assertFalse(f.media.unseenUnpaused());
            assertEquals(1, f.sessionCloses);
        }
    }

}
