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

/** An explicit pause retains an identified track, never the unknown sound marked "?". */
public class KnownPauseTest {
    private static final TrackInfo TRACK = new TrackInfo("Track", "Artist", "Album");
    private static final TrackInfo EMPTY = new TrackInfo("", "", "");

    private static final class Shown implements NowPlaying.Screen {
        final HandRunThread main;
        final List<Long> endedAt = new ArrayList<>();
        Shown(HandRunThread main) { this.main = main; }
        @Override public void onTrackChanged() {}
        @Override public void onMusicEnded() { endedAt.add(main.nowMs()); }
    }

    private static final class Fixture implements MusicHost, AutoCloseable {
        final HandRunThread main = new HandRunThread();
        final NowPlaying<String> music = new NowPlaying<>(this, () -> false);
        Shown card;
        @Override public void openMusicScreen() {}
        @Override public NowPlaying.Screen layMusicCard() { return card = new Shown(main); }
        @Override public void later(Runnable task, long delayMs) { main.postDelayed(task, delayMs); }
        @Override public void onViewerSilenced(boolean silenced) {}
        @Override public void close() { music.onSessionClosed(); }

        long nowNs() { return main.nowMs() * 1_000_000L; }
        void state(TrackPlaybackState state) { music.onPlaybackState(state, nowNs()); }
        void progress(TrackProgress.Range range) {
            music.onProgress(new TrackProgress(range == TrackProgress.Range.MISMATCH ? 70_000 : 5_000,
                    60_000, nowNs(), -1, 0, range), nowNs());
        }
        Shown playing(boolean inCard, TrackInfo track) {
            music.onSessionOpened("Sender");
            music.onSoundOpened();
            main.pass(1_000);
            Shown screen = new Shown(main);
            assertTrue(music.attach(screen));
            if (track != null) music.onTrackInfo(track);
            if (!inCard) return screen;
            assertTrue(music.onScreenHidden(screen, false, true));
            return card;
        }
        void loseIdentity(boolean mismatch) {
            if (mismatch) progress(TrackProgress.Range.MISMATCH);
            else music.onTrackInfo(EMPTY);
        }
        void recoverIdentity(boolean mismatch) {
            if (mismatch) progress(TrackProgress.Range.IN_TRACK);
            else music.onTrackInfo(TRACK);
        }
    }

    @Test public void anUnknownPausedSoundStillClosesThreeSecondsAfterItsStream() {
        for (boolean inCard : new boolean[] {false, true}) {
            for (String identity : List.of("missing", "empty", "album", "mismatch")) {
                for (TrackPlaybackState state : new TrackPlaybackState[] {
                        TrackPlaybackState.STOPPED, TrackPlaybackState.PAUSED}) {
                    try (Fixture f = new Fixture()) {
                        TrackInfo track = identity.equals("missing") ? null
                                : identity.equals("empty") ? EMPTY
                                : identity.equals("album") ? new TrackInfo("", "", "Album") : TRACK;
                        Shown shown = f.playing(inCard, track);
                        if (identity.equals("mismatch")) f.progress(TrackProgress.Range.MISMATCH);
                        f.state(state);
                        assertFalse(f.music.knownPaused());
                        f.main.pass(7_000);
                        f.music.onSoundClosed();
                        long closedAt = f.main.nowMs();
                        f.main.pass(2_999);
                        assertTrue(shown.endedAt.isEmpty());
                        f.main.pass(1);
                        assertEquals(identity, List.of(closedAt + 3_000), shown.endedAt);
                    }
                }
            }
        }
    }

    @Test public void eitherATitleOrAnArtistIdentifiesThePausedTrack() {
        for (boolean inCard : new boolean[] {false, true}) {
            for (TrackInfo track : List.of(new TrackInfo("Track", "", ""),
                    new TrackInfo("", "Artist", ""))) {
                for (TrackPlaybackState state : new TrackPlaybackState[] {
                        TrackPlaybackState.STOPPED, TrackPlaybackState.PAUSED}) {
                    try (Fixture f = new Fixture()) {
                        Shown shown = f.playing(inCard, track);
                        f.state(state);
                        assertTrue(f.music.knownPaused());
                        f.music.onSoundClosed();
                        f.main.pass(10_000);
                        assertTrue(shown.endedAt.isEmpty());
                    }
                }
            }
        }
    }

    @Test public void anIdentityRecoveredBeforeTheDeadlineKeepsThePause() {
        for (boolean inCard : new boolean[] {false, true}) {
            for (boolean mismatch : new boolean[] {false, true}) {
                try (Fixture f = new Fixture()) {
                    Shown shown = f.playing(inCard, TRACK);
                    f.loseIdentity(mismatch);
                    f.state(TrackPlaybackState.STOPPED);
                    f.music.onSoundClosed();
                    f.main.pass(2_999);
                    f.recoverIdentity(mismatch);
                    assertTrue(f.music.knownPaused());
                    f.main.pass(10_000);
                    assertTrue(shown.endedAt.isEmpty());
                }
            }
        }
    }

    @Test public void losingIdentityBeforeTheDeadlineDoesNotPostponeIt() {
        for (boolean inCard : new boolean[] {false, true}) {
            for (boolean mismatch : new boolean[] {false, true}) {
                try (Fixture f = new Fixture()) {
                    Shown shown = f.playing(inCard, TRACK);
                    f.state(TrackPlaybackState.STOPPED);
                    f.music.onSoundClosed();
                    long closedAt = f.main.nowMs();
                    f.main.pass(2_000);
                    f.loseIdentity(mismatch);
                    assertFalse(f.music.knownPaused());
                    f.main.pass(999);
                    f.loseIdentity(mismatch);
                    f.state(TrackPlaybackState.PLAYING);
                    assertTrue(shown.endedAt.isEmpty());
                    f.main.pass(1);
                    assertEquals(List.of(closedAt + 3_000), shown.endedAt);
                }
            }
        }
    }

    @Test public void losingIdentityAfterAHeldDeadlineStartsOneNewClosingDelay() {
        for (boolean inCard : new boolean[] {false, true}) {
            for (boolean mismatch : new boolean[] {false, true}) {
                try (Fixture f = new Fixture()) {
                    Shown shown = f.playing(inCard, TRACK);
                    f.state(TrackPlaybackState.STOPPED);
                    f.music.onSoundClosed();
                    f.main.pass(10_000);
                    assertTrue(shown.endedAt.isEmpty());
                    f.loseIdentity(mismatch);
                    long unknownAt = f.main.nowMs();
                    assertFalse(f.music.knownPaused());
                    f.main.pass(2_999);
                    f.loseIdentity(mismatch);
                    f.state(TrackPlaybackState.STOPPED);
                    f.music.onArtwork("new cover");
                    assertTrue(shown.endedAt.isEmpty());
                    f.main.pass(1);
                    assertEquals(List.of(unknownAt + 3_000), shown.endedAt);
                }
            }
        }
    }

    @Test public void anEndedOrMirroringSessionHasNoKnownMusicPause() {
        for (boolean mirror : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                f.playing(false, TRACK);
                f.state(TrackPlaybackState.STOPPED);
                assertTrue(f.music.knownPaused());
                if (mirror) f.music.onPictures(); else f.music.onSessionClosed();
                assertFalse(f.music.knownPaused());
            }
        }
    }
}
