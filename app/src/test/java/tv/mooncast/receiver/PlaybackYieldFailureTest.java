package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.media.FailureCause;
import tv.mooncast.receiver.media.FailureNoticeBridge;
import tv.mooncast.receiver.media.HandRunThread;
import tv.mooncast.receiver.media.MediaPresenter;
import tv.mooncast.receiver.music.MusicHost;
import tv.mooncast.receiver.music.NowPlaying;

/** Removing a failure card while yielding must not recreate the music card it covered. */
public class PlaybackYieldFailureTest {
    private static final class Face implements NowPlaying.Screen {
        boolean ended;
        @Override public void onTrackChanged() {}
        @Override public void onMusicEnded() { ended = true; }
    }

    private static final class Fixture implements MusicHost, AutoCloseable {
        final HandRunThread main = new HandRunThread();
        final List<Face> laid = new ArrayList<>();
        final NowPlaying<String> music = new NowPlaying<>(this, () -> false);
        final OneCardAtATime cards = new OneCardAtATime(this::endFailure, music::onOtherCard);
        final FailureBoard failures = new FailureBoard(new FailureBoard.Host() {
            @Override public void openCard() {}
            @Override public void onSays(boolean says) { cards.onFailure(says); }
            @Override public void after(long delay, Runnable task) {
                main.postDelayed(task, delay);
            }
            @Override public void cancel(Runnable task) { main.removeCallbacks(task); }
        });
        final FailureNoticeBridge media = new FailureNoticeBridge(main, new MediaPresenter.Host() {
            @Override public void openMediaScreen() {}
            @Override public void onViewerLeft() { viewerLeft++; }
            @Override public void onPlaybackTaken() {
                yielded++;
                // SessionDesk ends the local music before the asynchronous core closure.
                music.onSessionClosed();
            }
            @Override public void onShowing(boolean showing) { music.onMediaShowing(showing); }
            @Override public void sayFailure(FailureCause cause) { failures.say(cause); }
            @Override public void endFailure() { Fixture.this.endFailure(); }
        });
        int yielded;
        int viewerLeft;

        @Override public void openMusicScreen() {}
        @Override public NowPlaying.Screen layMusicCard() {
            Face card = new Face();
            laid.add(card);
            return card;
        }
        @Override public void later(Runnable task, long delayMs) {
            main.postDelayed(task, delayMs);
        }
        @Override public void onViewerSilenced(boolean silenced) {}
        @Override public void close() { music.onSessionClosed(); media.close(); }

        void endFailure() { failures.over(); }

        void pausedUnderFailure() {
            music.onSessionOpened("Sender");
            music.onTrackInfo(new TrackInfo("Track", "Artist", "Album"));
            music.onSoundOpened();
            main.pass(NowPlaying.OPEN_DELAY_MS);
            Face screen = new Face();
            assertTrue(music.attach(screen));
            music.detach(screen, true);
            music.onPlaybackState(TrackPlaybackState.STOPPED, main.nowMs() * 1_000_000L);
            music.onSoundClosed();
            main.pass(10_000);
            assertTrue(music.knownPaused());
            assertEquals(1, laid.size());
            media.failAddress();
            assertTrue(failures.says());
            assertTrue("the failure hides the music card", laid.get(laid.size() - 1).ended);
        }
    }

    @Test public void yieldingCannotLayThePausedMusicCardWhileRemovingItsFailureCover() {
        try (Fixture f = new Fixture()) {
            f.pausedUnderFailure();
            int before = f.laid.size();
            f.media.presenter.yieldPlayback();
            assertEquals("no new window, media session or remote registration",
                    before, f.laid.size());
            assertEquals(1, f.yielded);
            assertEquals(0, f.viewerLeft);
            assertFalse(f.failures.says());
            assertFalse(f.music.knownPaused());
            f.main.pass(60_000);
            assertEquals("neither closing deadline can restore the card", before, f.laid.size());
        }
    }

    @Test public void anOrdinaryFailureDismissalStillRestoresThePausedMusicCard() {
        try (Fixture f = new Fixture()) {
            f.pausedUnderFailure();
            int before = f.laid.size();
            f.failures.over();
            assertEquals(before + 1, f.laid.size());
            assertFalse(f.laid.get(before).ended);
            assertTrue(f.music.knownPaused());
            assertEquals(0, f.yielded);
        }
    }
}
