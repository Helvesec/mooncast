package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.airplay.TestSessions;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.media.HandRunThread;
import tv.mooncast.receiver.media.KeptScreen;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.music.SharedFocus;
import tv.mooncast.receiver.music.SoundFocus;

/** A retained pause owns focus when presented again, not while its screen was dropped. */
public class HeldPauseFocusTest {
    private static final class Face implements NowPlaying.Screen {
        int ended;
        @Override public void onTrackChanged() {}
        @Override public void onMusicEnded() { ended++; }
    }

    private static final class Fixture implements AutoCloseable, SoundFocus.Platform {
        final HandRunThread main = new HandRunThread();
        final SharedFocus shared = new SharedFocus(this, main);
        final List<String> focus = new ArrayList<>();
        final List<Face> cards = new ArrayList<>();
        final SessionDesk desk;
        int ended;
        int screens;
        boolean cardsAllowed = true;
        boolean holds;
        boolean granted = true;

        Fixture() {
            VolumeBoard volumes = new VolumeBoard(new WhileInFront.Timer() {
                @Override public void after(long delay, Runnable task) {
                    main.postDelayed(task, delay);
                }
                @Override public void cancel(Runnable task) { main.removeCallbacks(task); }
            }, main::nowMs, ReceiverLog.NONE);
            desk = new SessionDesk(main, ReceiverLog.NONE, () -> "", new KeptScreen.Holder() {
                @Override public boolean holdsScreen() { return holds; }
            }, () -> 0, volumes, shared.part(), image -> null, () -> new SessionDesk.Cards() {
                @Override public void openMirror() {}
                @Override public void openMusic() { screens++; }
                @Override public NowPlaying.Screen layMusicCard() {
                    if (!cardsAllowed) return null;
                    Face card = new Face();
                    cards.add(card);
                    return card;
                }
            }, new SessionDesk.Host() {
                @Override public void onSession(boolean open) {}
                @Override public void lookAtLifetime() {}
                @Override public void picturesHidden(boolean hidden) {}
                @Override public void soundSilenced(boolean silent) {}
                @Override public void endSession(SessionInfo target) { ended++; }
                @Override public void onPlaybackTaken(SessionInfo target) {
                    ended++;
                    takePlayback();
                }
            });
            desk.onSessionOpened(TestSessions.of("Sender"));
            desk.onTrackInfo(new TrackInfo("Track", "Artist", "Album"));
            desk.onSoundOpened();
            main.pass(NowPlaying.OPEN_DELAY_MS);
        }

        private void takePlayback() { desk.onPlaybackTaken(); }
        @Override public boolean request() { focus.add("request"); return granted; }
        @Override public void abandon() { focus.add("abandon"); }
        @Override public void close() { desk.onSessionClosed(); main.pass(0); desk.ending(); }

        Face showScreen() {
            Face screen = new Face();
            assertTrue(desk.music().attach(screen));
            shared.screenInFront(true);
            return screen;
        }
        void leave(Face screen) {
            shared.screenInFront(false);
            desk.music().detach(screen, true);
            main.pass(0);
        }
        void pauseAndClose() {
            desk.onTrackPlaybackState(TrackPlaybackState.STOPPED);
            desk.onSoundClosed();
            main.pass(0);
        }
        void heldPause() {
            desk.onTrackPlaybackState(TrackPlaybackState.STOPPED);
            main.pass(7_000);
            desk.onSoundClosed();
            main.pass(10_000);
            assertTrue(desk.music().knownPaused());
        }
        void hiddenPausedCard() {
            leave(showScreen());
            heldPause();
            desk.music().onViewerHidTheCard();
            assertEquals(List.of("request", "abandon"), focus);
        }
        Face latestCard() { return cards.get(cards.size() - 1); }
        void assertYielded() {
            assertEquals(1, ended);
            assertFalse(desk.inSession());
        }
    }

    @Test public void aHiddenPausedCardTakesItsShareWhenOpenedAndLeftAgain() {
        try (Fixture f = new Fixture()) {
            f.hiddenPausedCard();
            assertTrue(f.desk.music().onAppOpened());
            assertEquals("an unfulfilled request takes no focus", 2, f.focus.size());
            f.leave(f.showScreen());
            assertEquals(List.of("request", "abandon", "request"), f.focus);
            assertEquals(2, f.cards.size());
            f.shared.onLost();
            f.assertYielded();
            assertEquals("the second paused card yields immediately", 1, f.latestCard().ended);
        }
    }

    @Test public void aHiddenPauseTakesItsShareOnlyWhenItsPhotoOrClipReturnsTheCard() {
        for (boolean video : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                f.hiddenPausedCard();
                f.holds = true;
                f.desk.onSessionCovered(video, 1);
                f.main.pass(0);
                f.desk.onMediaShowing(true);
                f.main.pass(5_000);
                assertEquals("the hidden pause owns nothing during the loan",
                        List.of("request", "abandon"), f.focus);
                f.desk.onSessionUncovered(1);
                f.main.pass(0);
                f.holds = false;
                f.desk.onMediaShowing(false);
                assertEquals(List.of("request", "abandon", "request"), f.focus);
                assertEquals(2, f.cards.size());
                f.main.pass(1);
                f.shared.onLost();
                f.assertYielded();
                assertEquals("returning a card never starts another protected arrival",
                        1, f.latestCard().ended);
            }
        }
    }

    @Test public void withoutCardsThePausedScreenTakesItsShareOnlyWhenItReallyReturns() {
        try (Fixture f = new Fixture()) {
            f.cardsAllowed = false;
            Face first = f.showScreen();
            f.heldPause();
            f.leave(first);
            assertEquals(List.of("request", "abandon"), f.focus);
            f.shared.onLost();
            assertEquals("nothing shown means no share watching other apps", 0, f.ended);
            assertTrue(f.desk.music().onAppOpened());
            f.main.pass(5_000);
            assertEquals(List.of("request", "abandon"), f.focus);
            Face again = new Face();
            assertTrue(f.desk.music().attach(again));
            assertEquals(List.of("request", "abandon", "request"), f.focus);
            // Even before this window gets focus, returning the pause is not an arrival.
            f.shared.onLost();
            f.assertYielded();
            assertEquals(1, again.ended);
        }
    }

    @Test public void aDroppedScreenDoesNotKeepFocusForTheWholeKnownPause() {
        try (Fixture f = new Fixture()) {
            f.cardsAllowed = false;
            f.main.pass(30_000);
            f.desk.onTrackPlaybackState(TrackPlaybackState.STOPPED);
            f.main.pass(6_000);
            f.desk.onSoundClosed();
            f.main.pass(0);
            assertEquals("the expired opening is not a presentation",
                    List.of("request", "abandon"), f.focus);
            f.main.pass(10 * 60_000);
            f.shared.onLost();
            assertEquals(0, f.ended);
            assertTrue(f.desk.inSession());
            assertTrue(f.desk.music().onAppOpened());
            Face screen = f.showScreen();
            assertEquals(List.of("request", "abandon", "request"), f.focus);
            f.shared.onLost();
            f.assertYielded();
            assertEquals(1, screen.ended);
        }
    }

    @Test public void anUnshownPauseWaitsOnlyUntilTheFirstSoundsArrivalDeadline() {
        for (boolean loss : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                f.cardsAllowed = false;
                f.pauseAndClose();
                f.main.pass(1_000);
                if (loss) f.shared.onLost();
                f.main.pass(999);
                assertEquals(List.of("request"), f.focus);
                assertEquals(0, f.ended);
                f.main.pass(1);
                if (loss) {
                    f.assertYielded();
                    assertEquals("the retained loss precedes retiring the pending share",
                            List.of("request"), f.focus);
                } else {
                    assertEquals(List.of("request", "abandon"), f.focus);
                    assertTrue(f.desk.inSession());
                }
                f.main.pass(60_000);
                assertEquals(1, f.screens);
            }
        }
    }

    @Test public void aRefusedReturningPauseDoesNotRetryUntilItIsShownAgain() {
        try (Fixture f = new Fixture()) {
            f.hiddenPausedCard();
            f.granted = false;
            assertTrue(f.desk.music().onAppOpened());
            f.leave(f.showScreen());
            assertEquals(List.of("request", "abandon", "request"), f.focus);
            for (int count = 0; count < 3; count++) {
                f.desk.music().onOtherCard(true);
                f.desk.music().onOtherCard(false);
                f.main.pass(10_000);
            }
            assertEquals("temporary covers are not new presentations",
                    List.of("request", "abandon", "request"), f.focus);
            f.desk.music().onViewerHidTheCard();
            f.granted = true;
            assertTrue(f.desk.music().onAppOpened());
            f.showScreen();
            assertEquals(List.of("request", "abandon", "request", "request"), f.focus);
            f.shared.onLost();
            f.assertYielded();
        }
    }
}
