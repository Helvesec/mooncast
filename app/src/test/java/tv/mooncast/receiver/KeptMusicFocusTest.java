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

/** The real session desk retains its acquired share while its music presentation stays. */
public class KeptMusicFocusTest {
    private static final class Face implements NowPlaying.Screen {
        int ended;
        @Override public void onTrackChanged() {}
        @Override public void onMusicEnded() { ended++; }
    }

    private static final class Fixture implements AutoCloseable, SoundFocus.Platform {
        final HandRunThread main = new HandRunThread();
        final SharedFocus shared = new SharedFocus(this, main);
        final List<String> focus = new ArrayList<>();
        final Face screen = new Face();
        final Face card = new Face();
        final SessionDesk desk;
        int screens;
        int cards;
        int ended;
        boolean silenced;
        boolean media;

        Fixture(boolean inCard) {
            VolumeBoard volumes = new VolumeBoard(new WhileInFront.Timer() {
                @Override public void after(long delay, Runnable task) {
                    main.postDelayed(task, delay);
                }
                @Override public void cancel(Runnable task) { main.removeCallbacks(task); }
            }, main::nowMs, ReceiverLog.NONE);
            desk = new SessionDesk(main, ReceiverLog.NONE, () -> "", new KeptScreen.Holder() {
                @Override public boolean holdsScreen() { return media; }
            }, () -> 0, volumes, shared.part(), image -> null, () -> new SessionDesk.Cards() {
                @Override public void openMirror() {}
                @Override public void openMusic() { screens++; }
                @Override public NowPlaying.Screen layMusicCard() { cards++; return card; }
            }, new SessionDesk.Host() {
                @Override public void onSession(boolean open) {}
                @Override public void lookAtLifetime() {}
                @Override public void picturesHidden(boolean hidden) {}
                @Override public void soundSilenced(boolean silent) { silenced = silent; }
                @Override public void endSession(SessionInfo target) { ended++; }
                @Override public void onPlaybackTaken(SessionInfo target) {
                    ended++;
                    // The service clears local presentation before the asynchronous core close.
                    takePlayback();
                }
            });
            desk.onSessionOpened(TestSessions.of("Sender"));
            desk.onTrackInfo(new TrackInfo("Track", "Artist", "Album"));
            desk.onSoundOpened();
            main.pass(NowPlaying.OPEN_DELAY_MS);
            assertTrue(desk.music().attach(screen));
            shared.screenInFront(true);
            if (inCard) desk.music().detach(screen, true);
        }

        private void takePlayback() { desk.onPlaybackTaken(); }
        @Override public boolean request() { focus.add("request"); return true; }
        @Override public void abandon() { focus.add("abandon"); }
        @Override public void close() { desk.onSessionClosed(); main.pass(0); desk.ending(); }

        void pause() { desk.onTrackPlaybackState(TrackPlaybackState.STOPPED); main.pass(0); }
        void streamCloses() { desk.onSoundClosed(); main.pass(0); }
        void keptPause() { pause(); main.pass(7_000); streamCloses(); main.pass(10_000); }
        void assertKept() {
            assertEquals(List.of("request"), focus);
            assertEquals(0, ended);
            assertEquals(0, card.ended);
            assertEquals(0, screen.ended);
            assertEquals(1, screens);
        }
        void cover(boolean video) {
            media = true;
            desk.onSessionCovered(video, 1);
            main.pass(0);
            desk.onMediaShowing(true);
        }
        void uncover() {
            desk.onSessionUncovered(1);
            main.pass(0);
            media = false;
            desk.onMediaShowing(false);
        }
    }

    @Test public void aLongPauseKeepsItsFocusAndYieldsItsScreenOrCardOnPermanentLoss() {
        for (boolean card : new boolean[] {false, true}) {
            try (Fixture f = new Fixture(card)) {
                f.keptPause();
                f.main.pass(60_000);
                f.assertKept();
                assertTrue(f.desk.inSession());
                f.shared.onLost();
                assertEquals(1, f.ended);
                assertFalse(f.desk.inSession());
                assertEquals(1, card ? f.card.ended : f.screen.ended);
                assertFalse(f.desk.music().attach(new Face()));
                f.shared.onRegained();
                f.main.pass(10_000);
                assertEquals(List.of("request"), f.focus);
                assertEquals(1, f.ended);
            }
        }
    }

    @Test public void aMomentaryLossLeavesThePauseAndItsReopeningSilentUntilTheGain() {
        for (boolean card : new boolean[] {false, true}) {
            try (Fixture f = new Fixture(card)) {
                f.keptPause();
                f.shared.onLostForAMoment();
                f.main.pass(20_000);
                f.assertKept();
                f.desk.onSoundOpened();
                f.desk.onTrackPlaybackState(TrackPlaybackState.PLAYING);
                f.main.pass(0);
                assertTrue("reopening is not a gain of the retained focus", f.silenced);
                f.shared.onRegained();
                assertFalse(f.silenced);
                f.assertKept();
            }
        }
    }

    @Test public void aPauseSaidDuringTheClosingGraceKeepsTheAlreadyAcquiredShare() {
        try (Fixture f = new Fixture(true)) {
            f.streamCloses();
            f.main.pass(NowPlaying.CLOSE_DELAY_MS - 1);
            f.pause();
            f.main.pass(60_000);
            f.assertKept();
            f.shared.onLost();
            assertEquals(1, f.ended);
            assertEquals(1, f.card.ended);
        }
    }

    @Test public void anUnidentifiedTrackStillEndsItsPresentationAndFocusAtThreeSeconds() {
        for (boolean paused : new boolean[] {false, true}) {
            try (Fixture f = new Fixture(true)) {
                f.desk.onTrackInfo(new TrackInfo("", "", ""));
                if (paused) f.pause();
                f.streamCloses();
                f.main.pass(NowPlaying.CLOSE_DELAY_MS - 1);
                f.assertKept();
                f.main.pass(1);
                assertEquals(List.of("request", "abandon"), f.focus);
                assertEquals(1, f.card.ended);
                f.shared.onLost();
                assertEquals("a presentation already gone does not end its session", 0, f.ended);
            }
        }
    }

    @Test public void aStreamClosedWithoutAPauseKeepsItsPausedTrackAndItsFocus() {
        for (boolean card : new boolean[] {false, true}) {
            try (Fixture f = new Fixture(card)) {
                f.streamCloses();
                f.main.pass(60_000);
                f.assertKept();
                assertTrue(f.desk.music().knownPaused());
                f.shared.onLost();
                assertEquals("another app takes the sound: the session ends", 1, f.ended);
                assertEquals(1, card ? f.card.ended : f.screen.ended);
            }
        }
    }

    @Test public void sessionEndAndHidingThePausedCardGiveBackItsShare() {
        for (boolean endSession : new boolean[] {false, true}) {
            try (Fixture f = new Fixture(true)) {
                f.keptPause();
                if (endSession) f.desk.onSessionClosed();
                else f.desk.music().onViewerHidTheCard();
                f.main.pass(0);
                assertEquals(List.of("request", "abandon"), f.focus);
                assertEquals(1, f.card.ended);
                f.shared.onLost();
                assertEquals(0, f.ended);
            }
        }
    }

    @Test public void aMirrorEndsTheRetainedPauseButKeepsItsOwnOpenSound() {
        for (boolean sound : new boolean[] {false, true}) {
            try (Fixture f = new Fixture(false)) {
                f.keptPause();
                if (sound) f.desk.onSoundOpened();
                f.desk.onPictureSize(1280, 720);
                f.main.pass(0);
                assertEquals(1, f.screen.ended);
                assertEquals(sound ? List.of("request") : List.of("request", "abandon"), f.focus);
                f.shared.onLost();
                assertEquals(sound ? 1 : 0, f.ended);
            }
        }
    }

    @Test public void temporaryCoversAndSleepKeepTheSamePausedPresentationAndShare() {
        for (boolean video : new boolean[] {false, true}) {
            for (boolean card : new boolean[] {false, true}) {
                try (Fixture f = new Fixture(card)) {
                    f.keptPause();
                    f.cover(video);
                    if (card) {
                        // Opening the app during the loan promises the large music screen
                        // for its return; no screen or card is currently attached.
                        assertFalse(f.desk.music().onAppOpened());
                    }
                    if (!card) {
                        assertFalse(f.desk.music().onScreenHidden(f.screen, false, false));
                    }
                    f.main.pass(10_000);
                    assertEquals(List.of("request"), f.focus);
                    f.uncover();
                    f.main.pass(10_000);
                    assertEquals(List.of("request"), f.focus);
                    assertEquals(0, f.ended);
                    f.shared.onLost();
                    assertEquals(1, f.ended);
                    assertFalse(f.desk.inSession());
                }
            }
        }
    }

    @Test public void theMusicCardUnderAnotherCardDoesNotGiveItsFocusBack() {
        try (Fixture f = new Fixture(true)) {
            f.keptPause();
            f.desk.music().onOtherCard(true);
            f.main.pass(10_000);
            assertEquals(List.of("request"), f.focus);
            f.shared.onLost();
            assertEquals(1, f.ended);
            f.desk.music().onOtherCard(false);
            assertEquals("the ended music card is not laid again", 1, f.cards);
        }
    }
}
