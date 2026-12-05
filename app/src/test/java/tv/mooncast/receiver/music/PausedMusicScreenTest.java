package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.media.HandRunThread;

/**
 * Launcher, card click and remote enlargement all open the app through onAppOpened.
 * HomeScreenTest, CardTouchTest and LaidCardRemoteTest cover those Android bindings.
 */
public class PausedMusicScreenTest {
    private static final TrackInfo TRACK = new TrackInfo("Track", "Artist", "Album");
    private static final TrackPlaybackState[] PAUSES = {
        TrackPlaybackState.STOPPED, TrackPlaybackState.PAUSED
    };

    private static final class Shown implements NowPlaying.Screen {
        int changes;
        int ended;
        @Override public void onTrackChanged() { changes++; }
        @Override public void onMusicEnded() { ended++; }
    }

    private static final class Fixture implements MusicHost, AutoCloseable {
        final HandRunThread main = new HandRunThread();
        final List<Shown> cards = new ArrayList<>();
        boolean allowCards = true;
        boolean mediaHoldsScreen;
        final NowPlaying<String> music = new NowPlaying<>(this, () -> mediaHoldsScreen);
        int opens;

        @Override public void openMusicScreen() { opens++; }
        @Override public NowPlaying.Screen layMusicCard() {
            if (!allowCards) return null;
            Shown card = new Shown();
            cards.add(card);
            return card;
        }
        @Override public void later(Runnable task, long delayMs) { main.postDelayed(task, delayMs); }
        @Override public void onViewerSilenced(boolean silenced) {}
        @Override public void close() { music.onSessionClosed(); }

        long nowNs() { return main.nowMs() * 1_000_000L; }
        void state(TrackPlaybackState state) { music.onPlaybackState(state, nowNs()); }
        void open() {
            music.onSessionOpened("Sender");
            music.onSoundOpened();
            music.onTrackInfo(TRACK);
            music.onArtwork("cover");
            state(TrackPlaybackState.PLAYING);
            music.onProgress(new TrackProgress(5_000, 60_000, nowNs(), -1, 0), nowNs());
            main.pass(NowPlaying.OPEN_DELAY_MS);
            assertEquals(1, opens);
        }
        Shown screen() {
            Shown screen = new Shown();
            assertTrue(music.attach(screen));
            return screen;
        }
        void pauseAndClose(TrackPlaybackState pause) {
            state(pause);
            main.pass(7_000);
            music.onSoundClosed();
            main.pass(10_000);
            assertFalse(music.soundOpen());
            assertTrue(music.knownPaused());
        }
        void assertTrackKept() {
            assertEquals(TRACK, music.track());
            assertEquals("cover", music.artwork());
            assertEquals(5_000, music.positionMs());
            MusicFace face = MusicFace.of(music.track(), music.senderName(), false,
                    music.silenced(), music.restored(), music.positionMs(), music.durationMs());
            assertEquals(MusicFace.State.PAUSED, face.state);
            assertEquals(MusicFace.Sign.PLAY, face.sign);
        }
    }

    @Test public void openingTheAppEnlargesAKnownPausedCardEvenWithoutOverlayPermission() {
        for (boolean allowCards : new boolean[] {false, true}) {
            for (TrackPlaybackState pause : PAUSES) {
                try (Fixture f = new Fixture()) {
                    f.allowCards = allowCards;
                    f.open();
                    Shown oldScreen = f.screen();
                    assertTrue(f.music.onScreenHidden(oldScreen, false, true));
                    assertEquals(allowCards ? 1 : 0, f.cards.size());
                    f.pauseAndClose(pause);
                    if (allowCards) assertEquals(0, f.cards.get(0).ended);

                    assertTrue(f.music.onAppOpened());
                    assertEquals(2, f.opens);
                    if (allowCards) assertEquals(1, f.cards.get(0).ended);
                    Shown enlarged = f.screen();
                    f.assertTrackKept();
                    f.main.pass(10_000);
                    assertEquals(0, enlarged.ended);
                    assertFalse(f.music.soundOpen());
                    f.music.onSoundOpened();
                    f.state(TrackPlaybackState.PLAYING);
                    f.main.pass(NowPlaying.OPEN_DELAY_MS);
                    assertEquals("resumption uses the enlarged screen", 2, f.opens);
                    assertEquals(0, enlarged.ended);
                }
            }
        }
    }

    @Test public void openingTheAppBringsAnAttachedPausedScreenInFrontWithoutReattaching() {
        for (boolean hidden : new boolean[] {false, true}) {
            for (TrackPlaybackState pause : PAUSES) {
                try (Fixture f = new Fixture()) {
                    f.open();
                    Shown screen = f.screen();
                    f.pauseAndClose(pause);
                    if (hidden) assertFalse(f.music.onScreenHidden(screen, false, false));
                    assertTrue(f.music.onAppOpened());
                    assertEquals(2, f.opens);
                    assertFalse("the same screen remains attached", f.music.attach(new Shown()));
                    f.music.onScreenSeen(screen);
                    int before = screen.changes;
                    f.music.onArtwork("next cover");
                    assertTrue(screen.changes > before);
                    assertEquals(0, screen.ended);
                    assertTrue(f.cards.isEmpty());
                }
            }
        }
    }

    @Test public void openingTheAppRetriesAPausedScreenThatAndroidNeverAttached() {
        for (boolean stateBeforeOpening : new boolean[] {false, true}) {
            for (TrackPlaybackState pause : PAUSES) {
                try (Fixture f = new Fixture()) {
                    f.allowCards = false;
                    f.open();
                    // The request was dropped by Android; nothing ever called attach.
                    f.pauseAndClose(pause);
                    assertTrue(f.music.onAppOpened());
                    assertEquals("opening is retried while the stream is closed", 2, f.opens);
                    Shown screen = f.screen();
                    f.assertTrackKept();
                    if (stateBeforeOpening) f.state(TrackPlaybackState.PLAYING);
                    f.music.onSoundOpened();
                    if (!stateBeforeOpening) f.state(TrackPlaybackState.PLAYING);
                    f.main.pass(NowPlaying.OPEN_DELAY_MS);
                    assertEquals("no duplicate request after the pending screen arrived", 2, f.opens);
                    assertEquals(0, screen.ended);
                }
            }
        }
    }

    @Test public void openingAPausedCardStillWaitsForThePhotoOrVideoHoldingTheScreen() {
        for (boolean lent : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                f.open();
                Shown screen = f.screen();
                assertTrue(f.music.onScreenHidden(screen, false, true));
                f.pauseAndClose(TrackPlaybackState.STOPPED);
                f.mediaHoldsScreen = true;
                if (lent) f.music.onScreenLent();
                f.music.onMediaShowing(true);
                assertFalse(f.music.onAppOpened());
                assertEquals(1, f.opens);
                f.mediaHoldsScreen = false;
                f.music.onMediaShowing(false);
                if (lent) f.music.onScreenReturned();
                else assertTrue(f.music.onAppOpened());
                assertEquals(2, f.opens);
                Shown returned = f.screen();
                f.assertTrackKept();
                f.main.pass(10_000);
                assertEquals(0, returned.ended);
            }
        }
    }

    @Test public void openingTheAppCanShowACardTheViewerHidDuringThePause() {
        try (Fixture f = new Fixture()) {
            f.open();
            assertTrue(f.music.onScreenHidden(f.screen(), false, true));
            f.pauseAndClose(TrackPlaybackState.STOPPED);
            f.music.onViewerHidTheCard();
            assertEquals(1, f.cards.get(0).ended);
            assertTrue(f.music.onAppOpened());
            assertEquals(2, f.opens);
            f.screen();
            f.assertTrackKept();
        }
    }

    @Test public void anEndedPresentationIsNotResurrectedByALaterPauseReport() {
        try (Fixture f = new Fixture()) {
            f.open();
            assertTrue(f.music.onScreenHidden(f.screen(), false, true));
            f.music.onTrackInfo(new TrackInfo("", "", ""));
            f.music.onSoundClosed();
            f.main.pass(NowPlaying.CLOSE_DELAY_MS);
            assertEquals(1, f.cards.get(0).ended);
            f.music.onTrackInfo(TRACK);
            f.state(TrackPlaybackState.STOPPED);
            assertTrue("the identity alone does not restore a presentation", f.music.knownPaused());
            assertFalse(f.music.onAppOpened());
            assertEquals(1, f.opens);
        }
    }

    @Test public void anUnknownEndedOrMirroringSessionDoesNotEnlargeAPausedPresentation() {
        for (String gone : List.of("unknown", "session", "mirror")) {
            try (Fixture f = new Fixture()) {
                f.open();
                assertTrue(f.music.onScreenHidden(f.screen(), false, true));
                f.pauseAndClose(TrackPlaybackState.STOPPED);
                if (gone.equals("unknown")) f.music.onTrackInfo(new TrackInfo("", "", "Album"));
                else if (gone.equals("session")) f.music.onSessionClosed();
                else f.music.onPictures();
                assertFalse(f.music.onAppOpened());
                assertEquals(1, f.opens);
            }
        }
    }
}
