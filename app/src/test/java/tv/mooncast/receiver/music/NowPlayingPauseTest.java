package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.media.HandRunThread;
import tv.mooncast.receiver.playback.AudioPosition;

/** The sender's pause outlives an audio stream closed while the same session remains. */
public class NowPlayingPauseTest {
    private static final TrackInfo TRACK = new TrackInfo("Track", "Artist", "Album");
    private static final TrackInfo NEXT = new TrackInfo("Next track", "Artist", "Album");

    private static final class Shown implements NowPlaying.Screen {
        final HandRunThread main;
        final List<Long> endedAt = new ArrayList<>();
        int changes;
        Shown(HandRunThread main) { this.main = main; }
        @Override public void onTrackChanged() { changes++; }
        @Override public void onMusicEnded() { endedAt.add(main.nowMs()); }
    }

    private static final class Fixture implements MusicHost, AutoCloseable {
        final HandRunThread main = new HandRunThread();
        final List<Shown> cards = new ArrayList<>();
        boolean mediaHoldsScreen;
        final NowPlaying<String> music = new NowPlaying<>(this, () -> mediaHoldsScreen);
        int opened;
        Object generation = new Object();
        AudioPosition.Snapshot output;

        @Override public AudioPosition.Snapshot audioPosition() { return output; }
        @Override public void openMusicScreen() { opened++; }
        @Override public NowPlaying.Screen layMusicCard() {
            Shown card = new Shown(main);
            cards.add(card);
            return card;
        }
        @Override public void later(Runnable task, long delayMs) {
            main.postDelayed(task, delayMs);
        }
        @Override public void onViewerSilenced(boolean silenced) {}
        @Override public void close() { music.onSessionClosed(); }

        void pass(long ms) { main.pass(ms); }
        long nowNs() { return main.nowMs() * 1_000_000L; }
        void state(TrackPlaybackState state) { music.onPlaybackState(state, nowNs()); }
        void heard(long sample) {
            output = new AudioPosition.Snapshot(sample, 1000, nowNs(), generation);
        }
        void progress(long position, long sample) {
            music.onProgress(new TrackProgress(position, 60_000, nowNs(), sample, 1000), nowNs());
        }
        long position() {
            music.tick(nowNs(), true);
            return music.positionMs();
        }

        Shown playing(boolean inCard) {
            music.onSessionOpened("sender");
            music.onSoundOpened();
            pass(1_000);
            Shown screen = new Shown(main);
            assertTrue(music.attach(screen));
            music.onTrackInfo(TRACK, nowNs());
            music.onArtwork("cover");
            heard(1_000);
            progress(5_000, 1_000);
            if (!inCard) return screen;
            int before = cards.size();
            assertTrue(music.onScreenHidden(screen, false, true));
            assertEquals(before + 1, cards.size());
            return cards.get(before);
        }

        void pauseThenClose() {
            // caps=2 is decoded as STOPPED; the observed sender uses it for pause.
            state(TrackPlaybackState.STOPPED);
            pass(7_000);
            music.onSoundClosed();
        }

        /**
         * The deadline after a stream closed at {@code closedAt}: still unpaused just before
         * it, then paused, and kept with its session.
         */
        void heldPausedAfter(long closedAt, Shown shown) {
            pass(closedAt + NowPlaying.CLOSE_DELAY_MS - 1 - main.nowMs());
            assertFalse(music.knownPaused());
            pass(1);
            assertTrue("a stream closed with nothing after it is a pause", music.knownPaused());
            pass(60_000);
            assertTrue(shown.endedAt.isEmpty());
            assertTrue(music.knownPaused());
        }

        void lend() {
            mediaHoldsScreen = true;
            music.onScreenLent();
            music.onMediaShowing(true);
        }

        void giveBack() {
            mediaHoldsScreen = false;
            music.onMediaShowing(false);
            music.onScreenReturned();
        }
    }

    @Test public void aConfirmedPauseKeepsItsScreenOrCardAndResumesTheSamePresentation() {
        for (boolean inCard : new boolean[] {false, true}) {
            for (TrackPlaybackState paused : new TrackPlaybackState[] {
                    TrackPlaybackState.STOPPED, TrackPlaybackState.PAUSED}) {
                for (boolean stateBeforeOpening : new boolean[] {false, true}) {
                    try (Fixture f = new Fixture()) {
                        Shown shown = f.playing(inCard);
                        f.state(TrackPlaybackState.PLAYING);
                        f.pass(1_000);
                        f.heard(2_000);
                        assertEquals(6_000, f.position());
                        f.state(paused);
                        f.pass(7_000);
                        f.music.onSoundClosed();
                        f.pass(10_000);
                        assertTrue("a closed stream does not end a declared pause",
                                shown.endedAt.isEmpty());
                        assertFalse(f.music.soundOpen());
                        assertEquals(1, f.opened);
                        assertEquals(inCard ? 1 : 0, f.cards.size());
                        assertEquals(TRACK, f.music.track());
                        assertEquals("cover", f.music.artwork());
                        assertEquals(6_000, f.position());

                        int before = shown.changes;
                        f.music.onTrackInfo(NEXT, f.nowNs());
                        f.music.onArtwork("next cover");
                        f.music.onProgress(new TrackProgress(6_000, 90_000, f.nowNs(),
                                12_000, 1000), f.nowNs());
                        assertTrue("the retained presentation still receives metadata",
                                shown.changes > before);
                        if (stateBeforeOpening) f.state(TrackPlaybackState.PLAYING);
                        f.music.onSoundOpened();
                        if (!stateBeforeOpening) f.state(TrackPlaybackState.PLAYING);
                        f.generation = new Object();
                        f.heard(12_000);
                        f.music.onProgress(new TrackProgress(6_000, 90_000, f.nowNs(),
                                12_000, 1000), f.nowNs());
                        f.pass(1_000);
                        f.heard(13_000);
                        assertEquals(7_000, f.position());
                        assertEquals(NEXT, f.music.track());
                        assertEquals("next cover", f.music.artwork());
                        assertTrue(shown.endedAt.isEmpty());
                        assertEquals("resuming does not open another window", 1, f.opened);
                        assertEquals(inCard ? 1 : 0, f.cards.size());
                    }
                }
            }
        }
    }

    @Test public void playingOrUnknownStateIsPausedExactlyThreeSecondsAfterTheStream() {
        for (boolean inCard : new boolean[] {false, true}) {
            for (boolean saysPlaying : new boolean[] {false, true}) {
                try (Fixture f = new Fixture()) {
                    Shown shown = f.playing(inCard);
                    if (saysPlaying) f.state(TrackPlaybackState.PLAYING); // caps=1
                    f.music.onSoundClosed();
                    long closedAt = f.main.nowMs();
                    f.pass(2_999);
                    assertTrue(shown.endedAt.isEmpty());
                    f.music.onTrackInfo(NEXT, f.nowNs());
                    f.music.onArtwork("new cover");
                    f.progress(12_000, 8_000);
                    f.heldPausedAfter(closedAt, shown);
                    assertEquals(NEXT, f.music.track());
                    assertEquals(1, f.opened);
                    assertEquals(inCard ? 1 : 0, f.cards.size());
                }
            }
        }
    }

    @Test public void aPauseReportedBeforeTheClosingDelayEndsKeepsThePresentation() {
        for (boolean inCard : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                Shown shown = f.playing(inCard);
                f.state(TrackPlaybackState.PLAYING);
                f.music.onSoundClosed();
                f.pass(2_999);
                f.state(TrackPlaybackState.STOPPED);
                f.pass(10_000);
                assertTrue(shown.endedAt.isEmpty());
                assertEquals(1, f.opened);
                assertEquals(inCard ? 1 : 0, f.cards.size());
            }
        }
    }

    @Test public void aNewStreamWithoutAStateDoesNotInheritThePreviousPause() {
        for (boolean inCard : new boolean[] {false, true}) {
            for (boolean closedBeforeOpening : new boolean[] {false, true}) {
                for (TrackPlaybackState paused : new TrackPlaybackState[] {
                        TrackPlaybackState.STOPPED, TrackPlaybackState.PAUSED}) {
                    try (Fixture f = new Fixture()) {
                        Shown shown = f.playing(inCard);
                        f.state(paused);
                        if (closedBeforeOpening) f.music.onSoundClosed();
                        f.pass(10_000);
                        assertTrue(shown.endedAt.isEmpty());
                        f.music.onSoundOpened();
                        f.pass(1_000);
                        assertTrue(shown.endedAt.isEmpty());
                        assertEquals(1, f.opened);
                        assertEquals(inCard ? 1 : 0, f.cards.size());
                        f.music.onSoundClosed();
                        f.heldPausedAfter(f.main.nowMs(), shown);
                    }
                }
            }
        }
    }

    @Test public void aStateBetweenStreamsBelongsToTheNextOpeningOnly() {
        for (boolean inCard : new boolean[] {false, true}) {
            for (TrackPlaybackState paused : new TrackPlaybackState[] {
                    TrackPlaybackState.STOPPED, TrackPlaybackState.PAUSED}) {
                try (Fixture f = new Fixture()) {
                    Shown shown = f.playing(inCard);
                    f.music.onSoundClosed();
                    f.pass(1_000);
                    f.state(paused);
                    f.music.onSoundOpened();
                    f.pass(1_000);
                    f.music.onSoundClosed();
                    f.pass(10_000);
                    assertTrue("the new stream received a pause before its opening",
                            shown.endedAt.isEmpty());
                    f.music.onSoundOpened();
                    f.music.onSoundClosed();
                    f.heldPausedAfter(f.main.nowMs(), shown);
                    assertEquals(1, f.opened);
                    assertEquals(inCard ? 1 : 0, f.cards.size());
                }
            }
        }
    }

    @Test public void aPauseSentBeforeAnOpeningDoesNotBelongToItsReplacement() {
        for (boolean inCard : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                Shown shown = f.playing(inCard);
                f.music.onSoundClosed();
                f.state(TrackPlaybackState.STOPPED);
                f.music.onSoundOpened();
                f.music.onSoundOpened(); // A replacement need not report a separate closure.
                f.music.onSoundClosed();
                f.heldPausedAfter(f.main.nowMs(), shown);
            }
        }
    }

    @Test public void aPlayingStateBeforeOrAfterReopeningLeavesTheNewStreamItsOwnDeadline() {
        for (boolean inCard : new boolean[] {false, true}) {
            for (boolean stateFirst : new boolean[] {false, true}) {
                try (Fixture f = new Fixture()) {
                    Shown shown = f.playing(inCard);
                    f.pauseThenClose();
                    f.pass(10_000);
                    if (stateFirst) f.state(TrackPlaybackState.PLAYING); // caps=1
                    f.music.onSoundOpened();
                    if (!stateFirst) f.state(TrackPlaybackState.PLAYING);
                    f.pass(4_000);
                    assertTrue(shown.endedAt.isEmpty());
                    assertEquals(1, f.opened);
                    assertEquals(inCard ? 1 : 0, f.cards.size());
                    f.music.onSoundClosed();
                    f.heldPausedAfter(f.main.nowMs(), shown);
                }
            }
        }
    }

    @Test public void aPlayingReportWithoutSoundStartsOneDelayAfterAPause() {
        for (boolean inCard : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                Shown shown = f.playing(inCard);
                f.pauseThenClose();
                f.pass(10_000);
                assertTrue(shown.endedAt.isEmpty());
                f.state(TrackPlaybackState.PLAYING);
                long playingAt = f.main.nowMs();
                assertFalse(f.music.knownPaused());
                f.pass(2_999);
                f.state(TrackPlaybackState.PLAYING);
                f.music.onTrackInfo(NEXT, f.nowNs());
                f.music.onArtwork("new cover");
                assertTrue(shown.endedAt.isEmpty());
                // Repeated reports do not move the deadline; no stream came: paused again.
                f.heldPausedAfter(playingAt, shown);
            }
        }
    }

    @Test public void trackAndArtworkUpdatesDoNotEraseTheAnnouncedPause() {
        for (boolean inCard : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                Shown shown = f.playing(inCard);
                f.pauseThenClose();
                f.pass(2_000);
                f.music.onTrackInfo(NEXT, f.nowNs());
                f.music.onArtwork("new cover");
                f.progress(12_000, 8_000);
                f.pass(10_000);
                assertTrue("metadata cannot turn the sender's pause into a stream end",
                        shown.endedAt.isEmpty());
                assertEquals(NEXT, f.music.track());
                assertEquals("new cover", f.music.artwork());
                assertEquals(1, f.opened);
            }
        }
    }

    @Test public void anOlderClosingCallbackCannotShortenTheDelayAfterAResumedState() {
        for (boolean inCard : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                Shown shown = f.playing(inCard);
                f.music.onSoundClosed();
                f.pass(1_000);
                f.state(TrackPlaybackState.STOPPED);
                f.pass(1_000);
                f.state(TrackPlaybackState.PLAYING);
                long playingAt = f.main.nowMs();
                f.pass(1_000);
                assertFalse("the callback from the stream closure is obsolete",
                        f.music.knownPaused());
                f.heldPausedAfter(playingAt, shown);
            }
        }
    }

    @Test public void endingTheSessionStillClosesAPausedPresentationAndForgetsItsState() {
        for (boolean inCard : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                Shown shown = f.playing(inCard);
                f.pauseThenClose();
                f.pass(1_000);
                long endedAt = f.main.nowMs();
                f.music.onSessionClosed();
                assertEquals(List.of(endedAt), shown.endedAt);
                assertTrue(f.music.track().isEmpty());
                assertNull(f.music.artwork());
                Shown next = f.playing(inCard);
                f.music.onSoundClosed();
                f.heldPausedAfter(f.main.nowMs(), next);
                f.music.onSessionClosed();
                assertEquals(List.of(f.main.nowMs()), next.endedAt);
            }
        }
    }

    @Test public void mirroringStillReplacesAPausedMusicPresentationImmediately() {
        for (boolean inCard : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                Shown shown = f.playing(inCard);
                f.pauseThenClose();
                f.pass(1_000);
                long mirroredAt = f.main.nowMs();
                f.music.onPictures();
                assertEquals(List.of(mirroredAt), shown.endedAt);
                f.music.onSoundOpened();
                f.music.onScreenReturned();
                f.pass(10_000);
                assertEquals(1, f.opened);
                assertFalse(f.music.attach(new Shown(f.main)));
                assertEquals("cover", f.music.forgetUnseenArtwork());
            }
        }
    }

    @Test public void aPausedScreenSurvivesTheLoanAndReturnOfAVideoOrPhoto() {
        try (Fixture f = new Fixture()) {
            Shown screen = f.playing(false);
            f.state(TrackPlaybackState.STOPPED);
            f.lend();
            assertFalse(f.music.onScreenHidden(screen, false, false));
            f.pass(7_000);
            f.music.onSoundClosed();
            f.pass(10_000);
            assertTrue(screen.endedAt.isEmpty());
            f.giveBack();
            assertEquals("the hidden activity is brought back", 2, f.opened);
            f.music.onScreenSeen(screen);
            f.pass(10_000);
            assertTrue("returning a borrowed screen does not end its pause",
                    screen.endedAt.isEmpty());
            int before = screen.changes;
            f.music.onTrackInfo(NEXT, f.nowNs());
            assertEquals(before + 1, screen.changes);
            assertTrue(f.cards.isEmpty());
        }
    }

    @Test public void aPausedCardWaitsUnderBorrowedMediaAndStaysWhenItReturns() {
        try (Fixture f = new Fixture()) {
            Shown first = f.playing(true);
            f.state(TrackPlaybackState.STOPPED);
            f.lend();
            assertEquals(1, first.endedAt.size());
            f.pass(7_000);
            f.music.onSoundClosed();
            f.pass(10_000);
            assertEquals("nothing is drawn over the borrowed media", 1, f.cards.size());
            f.giveBack();
            assertEquals(2, f.cards.size());
            Shown back = f.cards.get(1);
            f.pass(10_000);
            assertTrue(back.endedAt.isEmpty());
            assertEquals(1, f.opened);
        }
    }

    @Test public void anUnpausedPresentationStillClosesThreeSecondsAfterItsScreenIsReturned() {
        for (boolean inCard : new boolean[] {false, true}) {
            for (boolean saysPlaying : new boolean[] {false, true}) {
                try (Fixture f = new Fixture()) {
                    Shown original = f.playing(inCard);
                    if (saysPlaying) f.state(TrackPlaybackState.PLAYING);
                    f.lend();
                    f.music.onSoundClosed();
                    f.pass(10_000);
                    f.giveBack();
                    Shown shown = inCard ? f.cards.get(1) : original;
                    long returnedAt = f.main.nowMs();
                    f.pass(2_999);
                    assertTrue(shown.endedAt.isEmpty());
                    f.pass(1);
                    assertEquals(List.of(returnedAt + 3_000), shown.endedAt);
                }
            }
        }
    }

    @Test public void sleepOrAScreenSaverHidesThePausedScreenWithoutLeavingIt() {
        try (Fixture f = new Fixture()) {
            Shown screen = f.playing(false);
            f.state(TrackPlaybackState.STOPPED);
            assertFalse(f.music.onScreenHidden(screen, false, false));
            f.pass(7_000);
            f.music.onSoundClosed();
            f.pass(10_000);
            assertTrue(screen.endedAt.isEmpty());
            assertTrue(f.cards.isEmpty());
            f.music.onScreenSeen(screen);
            f.state(TrackPlaybackState.PLAYING);
            f.music.onSoundOpened();
            int before = screen.changes;
            f.music.onArtwork("awake cover");
            assertEquals(before + 1, screen.changes);
            f.pass(4_000);
            assertTrue(screen.endedAt.isEmpty());
            assertEquals(1, f.opened);
        }
    }

    @Test public void aViewerLeavingAPausedScreenGetsItsCardWithoutTheScreenReturning() {
        try (Fixture f = new Fixture()) {
            Shown screen = f.playing(false);
            f.pauseThenClose();
            f.pass(10_000);
            assertTrue(screen.endedAt.isEmpty());
            assertTrue(f.music.onScreenHidden(screen, false, true));
            assertEquals(1, f.cards.size());
            Shown card = f.cards.get(0);
            int screenChanges = screen.changes;
            f.music.onTrackInfo(NEXT, f.nowNs());
            assertEquals("the departed screen no longer receives updates",
                    screenChanges, screen.changes);
            f.state(TrackPlaybackState.PLAYING);
            f.music.onSoundOpened();
            f.pass(4_000);
            assertTrue(card.endedAt.isEmpty());
            assertEquals(1, f.cards.size());
            assertEquals(1, f.opened);
        }
    }
}
