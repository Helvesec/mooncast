package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.airplay.TestSessions;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.media.FailureCause;
import tv.mooncast.receiver.media.FailureNoticeBridge;
import tv.mooncast.receiver.media.HandRunThread;
import tv.mooncast.receiver.media.KeptScreen;
import tv.mooncast.receiver.media.MediaPresenter;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.music.SharedFocus;
import tv.mooncast.receiver.music.SoundFocus;

/** A clip's release can deliver a protected loss and yield before its failure is reported. */
public class PlaybackYieldReleaseTest {
    private static final class Face implements NowPlaying.Screen {
        @Override public void onTrackChanged() {}
        @Override public void onMusicEnded() {}
    }

    private static final class Fixture implements AutoCloseable {
        final HandRunThread main = new HandRunThread();
        final SharedFocus shared = new SharedFocus(new SoundFocus.Platform() {
            @Override public boolean request() { return true; }
            @Override public void abandon() {}
        }, main);
        final List<FailureCause> failures = new ArrayList<>();
        final SessionDesk desk;
        final FailureNoticeBridge media;
        int yielded;

        Fixture() {
            VolumeBoard volumes = new VolumeBoard(new WhileInFront.Timer() {
                @Override public void after(long delay, Runnable task) {
                    main.postDelayed(task, delay);
                }
                @Override public void cancel(Runnable task) { main.removeCallbacks(task); }
            }, main::nowMs, ReceiverLog.NONE);
            desk = new SessionDesk(main, ReceiverLog.NONE, () -> "", new KeptScreen.Holder() {
                @Override public boolean holdsScreen() { return mediaHoldsScreen(); }
            }, () -> 0, volumes, shared.part(), image -> null, () -> new SessionDesk.Cards() {
                @Override public void openMirror() {}
                @Override public void openMusic() {}
                @Override public NowPlaying.Screen layMusicCard() { return new Face(); }
            }, new SessionDesk.Host() {
                @Override public void onSession(boolean open) {}
                @Override public void lookAtLifetime() {}
                @Override public void picturesHidden(boolean hidden) {}
                @Override public void soundSilenced(boolean silent) {}
                @Override public void endSession(SessionInfo target) {
                    fail("the whole playback must yield through its host");
                }
                @Override public void onPlaybackTaken(SessionInfo target) { yieldFromFocus(); }
            });
            media = new FailureNoticeBridge(main, new MediaPresenter.Host() {
                @Override public void openMediaScreen() {}
                @Override public void onViewerLeft() { fail("the viewer did not leave"); }
                @Override public void onPlaybackTaken() {
                    yielded++;
                    desk.onPlaybackTaken();
                }
                @Override public void onShowing(boolean showing) {
                    desk.onMediaShowing(showing);
                }
                @Override public void sayFailure(FailureCause cause) { failures.add(cause); }
            }, shared.part());
            desk.onSessionOpened(TestSessions.of("Sender"));
            desk.onTrackInfo(new TrackInfo("Track", "Artist", "Album"));
            desk.onSoundOpened();
            main.pass(NowPlaying.OPEN_DELAY_MS);
            Face screen = new Face();
            assertTrue(desk.music().attach(screen));
            shared.screenInFront(true);
            shared.screenInFront(false);
            desk.music().detach(screen, true);
            desk.onTrackPlaybackState(TrackPlaybackState.STOPPED);
            main.pass(5_000);
            desk.onSoundClosed();
            main.pass(10_000);
            assertTrue(desk.music().knownPaused());
        }

        private boolean mediaHoldsScreen() {
            return media != null && media.presenter.holdsScreen();
        }

        private void yieldFromFocus() { media.presenter.yieldPlayback(); }

        void failProtectedClip(boolean loseFocus) {
            media.play();
            desk.onSessionCovered(true, 1);
            main.pass(500);
            if (loseFocus) shared.onLost();
            assertEquals("the protected start has not yielded", 0, yielded);
            media.error(4003);
            main.pass(0);
            assertTrue(media.released());
        }

        @Override public void close() {
            desk.onSessionClosed();
            main.pass(0);
            desk.ending();
            media.close();
        }
    }

    @Test public void aClipFailingDuringAProtectedLossCannotShowFailureAfterTheYield() {
        try (Fixture f = new Fixture()) {
            f.failProtectedClip(true);
            assertEquals("release delivered the held loss to the music", 1, f.yielded);
            assertFalse(f.desk.inSession());
            assertTrue("the other app gets no failure card", f.failures.isEmpty());
            f.main.pass(60_000);
            assertTrue("no deferred failure card either", f.failures.isEmpty());

            f.media.failAddress();
            assertEquals("a new play request can report its own unreadable format",
                    List.of(FailureCause.UNSUPPORTED), f.failures);
            assertEquals(1, f.yielded);
        }
    }

    @Test public void withoutACompetingAppAnUnreadableClipStillShowsItsFailure() {
        try (Fixture f = new Fixture()) {
            f.failProtectedClip(false);
            assertEquals(0, f.yielded);
            assertTrue(f.desk.inSession());
            assertEquals(List.of(FailureCause.UNSUPPORTED), f.failures);
        }
    }
}
