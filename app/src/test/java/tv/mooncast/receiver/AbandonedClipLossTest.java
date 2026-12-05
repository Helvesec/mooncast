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
import tv.mooncast.receiver.media.FailureCause;
import tv.mooncast.receiver.media.HandRunThread;
import tv.mooncast.receiver.media.KeptScreen;
import tv.mooncast.receiver.media.MediaPresenter;
import tv.mooncast.receiver.media.FailureNoticeBridge;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.music.SharedFocus;
import tv.mooncast.receiver.music.SoundFocus;

/** Releasing the only focus share must deliver a protected loss to its sender session. */
public class AbandonedClipLossTest {
    private static final class Face implements NowPlaying.Screen {
        int ended;
        @Override public void onTrackChanged() {}
        @Override public void onMusicEnded() { ended++; }
    }

    private static final class Fixture implements AutoCloseable, SoundFocus.Platform {
        final HandRunThread main = new HandRunThread();
        final SharedFocus shared = new SharedFocus(this, main);
        final List<String> focus = new ArrayList<>();
        final List<Face> cardsLaid = new ArrayList<>();
        final List<FailureCause> failures = new ArrayList<>();
        final SessionDesk desk;
        final FailureNoticeBridge media;
        int ended;
        int mediaYields;

        Fixture() {
            VolumeBoard volumes = new VolumeBoard(new WhileInFront.Timer() {
                @Override public void after(long delay, Runnable task) {
                    main.postDelayed(task, delay);
                }
                @Override public void cancel(Runnable task) { main.removeCallbacks(task); }
            }, main::nowMs, ReceiverLog.NONE);
            SharedFocus.Part sessionPart = shared.part();
            SharedFocus.Part mediaPart = shared.part();
            FailureNoticeBridge[] bridge = new FailureNoticeBridge[1];
            desk = new SessionDesk(main, ReceiverLog.NONE, () -> "", new KeptScreen.Holder() {
                @Override public boolean holdsScreen() {
                    return bridge[0] != null && bridge[0].presenter.holdsScreen();
                }
            }, () -> 0, volumes, sessionPart, image -> null, () -> new SessionDesk.Cards() {
                @Override public void openMirror() {}
                @Override public void openMusic() {}
                @Override public NowPlaying.Screen layMusicCard() {
                    Face card = new Face();
                    cardsLaid.add(card);
                    return card;
                }
            }, new SessionDesk.Host() {
                @Override public void onSession(boolean open) {}
                @Override public void lookAtLifetime() {}
                @Override public void picturesHidden(boolean hidden) {}
                @Override public void soundSilenced(boolean silent) {}
                @Override public void endSession(SessionInfo target) { ended++; }
                @Override public void onPlaybackTaken(SessionInfo target) {
                    bridge[0].presenter.yieldPlayback();
                }
            });
            bridge[0] = new FailureNoticeBridge(main, new MediaPresenter.Host() {
                @Override public void openMediaScreen() {}
                @Override public void onViewerLeft() {}
                @Override public boolean hasSenderSession() { return desk.inSession(); }
                @Override public void onPlaybackTaken() {
                    mediaYields++;
                    ended++;
                    desk.onPlaybackTaken();
                }
                @Override public void onShowing(boolean showing) { desk.onMediaShowing(showing); }
                @Override public void sayFailure(FailureCause cause) {
                    failures.add(cause);
                    // The service lays the failure card: one card at a time.
                    desk.music().onOtherCard(true);
                }
                @Override public void endFailure() { desk.music().onOtherCard(false); }
            }, mediaPart);
            media = bridge[0];
            desk.onSessionOpened(TestSessions.of("Sender"));
            desk.onTrackInfo(new TrackInfo("Track", "Artist", "Album"));
            desk.onSoundOpened();
            main.pass(NowPlaying.OPEN_DELAY_MS);
        }

        @Override public boolean request() { focus.add("request@" + main.nowMs()); return true; }
        @Override public void abandon() { focus.add("abandon@" + main.nowMs()); }
        @Override public void close() {
            desk.onSessionClosed();
            main.pass(0);
            desk.ending();
            media.close();
        }

        void cardLaidThenHeldPause() {
            Face screen = new Face();
            assertTrue(desk.music().attach(screen));
            shared.screenInFront(true);
            shared.screenInFront(false);
            desk.music().detach(screen, true);
            main.pass(0);
            desk.onTrackPlaybackState(TrackPlaybackState.STOPPED);
            main.pass(5_000);
            desk.onSoundClosed();
            main.pass(10_000);
            assertTrue(desk.music().knownPaused());
        }

        /** The clip of the same sender; another app takes the sound for good 0.5 s in. */
        void clipLosesFocusInItsProtectedStartThenFails() {
            media.play();
            desk.onSessionCovered(true, 1);
            main.pass(500);
            shared.onLost();
            assertEquals("the protected start holds the loss", 0, ended);
            media.error(4003);
            main.pass(0);
            assertTrue(media.released());
            // The core's show failed: it gives the screen back to the paused session.
            desk.onSessionUncovered(1);
            main.pass(0);
        }

        long requests() { return focus.stream().filter(e -> e.startsWith("request")).count(); }
    }

    /** The music still has a share when the clip releases its own. */
    @Test public void controlWithTheCardShownTheHeldLossYieldsWithoutAFailureCard() {
        try (Fixture f = new Fixture()) {
            f.cardLaidThenHeldPause();
            f.clipLosesFocusInItsProtectedStartThenFails();
            assertEquals(1, f.ended);
            assertTrue(f.failures.isEmpty());
        }
    }

    /**
     * Control, same hidden card and same loss, but the clip neither fails nor arrives within
     * its 3 s: the deadline delivers the loss, playback yields, and no failure card is said.
     */
    @Test public void controlWithTheCardHiddenAClipStillLoadingAtItsDeadlineYields() {
        try (Fixture f = new Fixture()) {
            f.cardLaidThenHeldPause();
            f.desk.music().onViewerHidTheCard();
            f.media.play();
            f.desk.onSessionCovered(true, 1);
            f.main.pass(500);
            f.shared.onLost();
            assertEquals(0, f.mediaYields);
            f.main.pass(2_499);
            assertEquals("still protected", 0, f.mediaYields);
            f.main.pass(1);
            assertEquals("the deadline delivers the loss: playback yields", 1, f.mediaYields);
            assertTrue(!f.desk.inSession());
            f.main.pass(60_000);
            assertTrue(f.failures.isEmpty());
        }
    }

    @Test public void aFailingClipWithThePausedCardHiddenDeliversItsRetainedLoss() {
        try (Fixture f = new Fixture()) {
            f.cardLaidThenHeldPause();
            f.desk.music().onViewerHidTheCard();
            assertEquals(List.of("request@0", "abandon@16000"), f.focus);
            f.clipLosesFocusInItsProtectedStartThenFails();
            assertEquals("the released clip delivers its retained loss", 1, f.ended);
            assertFalse(f.desk.inSession());
            assertTrue("no failure covers the app taking the sound", f.failures.isEmpty());
            long requests = f.requests();
            int cards = f.cardsLaid.size();
            f.desk.music().onOtherCard(false);
            f.main.pass(60_000);
            assertEquals("no paused card returns", cards, f.cardsLaid.size());
            assertEquals("nothing takes focus back", requests, f.requests());
            assertTrue(f.failures.isEmpty());
        }
    }

    @Test public void aSenderStopAlsoDeliversTheOnlyClipsRetainedLoss() {
        try (Fixture f = new Fixture()) {
            f.cardLaidThenHeldPause();
            f.desk.music().onViewerHidTheCard();
            f.media.play();
            f.desk.onSessionCovered(true, 1);
            f.main.pass(500);
            f.shared.onLost();
            f.media.presenter.onStop();
            f.main.pass(0);
            assertEquals(1, f.ended);
            assertFalse(f.desk.inSession());
            assertTrue(f.failures.isEmpty());
            f.main.pass(60_000);
            assertEquals(2, f.requests());
        }
    }

    @Test public void aStandaloneVideoFailingDuringItsProtectedLossKeepsItsFailureCard() {
        try (Fixture f = new Fixture()) {
            f.desk.onSessionClosed();
            f.main.pass(0);
            f.media.play();
            f.main.pass(500);
            f.shared.onLost();
            f.media.error(4003);
            f.main.pass(0);
            assertTrue(f.media.released());
            assertEquals("no sender session yielded", 0, f.ended);
            assertEquals(List.of(FailureCause.UNSUPPORTED), f.failures);
            f.main.pass(60_000);
            assertEquals(List.of(FailureCause.UNSUPPORTED), f.failures);
        }
    }
}
