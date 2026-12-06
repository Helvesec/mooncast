package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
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

/** Session arrival is timed from its first sound, including a delayed first stream. */
public class SessionArrivalDeadlineTest {
    private static final class Fixture implements AutoCloseable, SoundFocus.Platform {
        final HandRunThread main = new HandRunThread();
        final SharedFocus shared = new SharedFocus(this, main);
        final List<Long> requests = new ArrayList<>();
        final List<Long> endedAt = new ArrayList<>();
        final List<Long> musicScreens = new ArrayList<>();
        final List<Long> mirrorScreens = new ArrayList<>();
        final boolean mirrors;
        final SessionDesk desk;
        boolean silenced;

        Fixture(boolean mirrors) {
            this.mirrors = mirrors;
            VolumeBoard volumes = new VolumeBoard(new WhileInFront.Timer() {
                @Override public void after(long delayMs, Runnable task) {
                    main.postDelayed(task, delayMs);
                }
                @Override public void cancel(Runnable task) { main.removeCallbacks(task); }
            }, main::nowMs, ReceiverLog.NONE);
            desk = new SessionDesk(main, ReceiverLog.NONE, () -> "",
                    new KeptScreen.Holder() {
                        @Override public boolean holdsScreen() { return false; }
                        @Override public void giveKeptScreenBack(String why) {}
                        @Override public void picturesUnder(BooleanSupplier waits) {}
                    }, () -> 0, volumes, shared.part(), image -> null,
                    () -> new SessionDesk.Cards() {
                        @Override public void openMirror() { mirrorScreens.add(main.nowMs()); }
                        @Override public void openMusic() { musicScreens.add(main.nowMs()); }
                        @Override public NowPlaying.Screen layMusicCard() { return null; }
                    }, new SessionDesk.Host() {
                        @Override public void onSession(boolean open) {}
                        @Override public void lookAtLifetime() {}
                        @Override public void picturesHidden(boolean hidden) {}
                        @Override public void soundSilenced(boolean silent) { silenced = silent; }
                        @Override public void endSession(SessionInfo target) {
                            endedAt.add(main.nowMs());
                        }
                    });
            desk.onSessionOpened(TestSessions.of("sender"));
            if (mirrors) desk.onPictureSize(1280, 720);
            main.pass(0);
        }

        @Override public boolean request() { requests.add(main.nowMs()); return true; }
        @Override public void abandon() {}

        @Override public void close() {
            desk.onSessionClosed();
            main.pass(0);
            desk.ending();
        }

        void until(long atMs) {
            assertTrue("the scenario clock only goes forward", atMs >= main.nowMs());
            main.pass(atMs - main.nowMs());
        }

        void firstSound(long atMs) {
            until(atMs);
            assertTrue("opening the session alone does not request focus", requests.isEmpty());
            openSound();
            assertEquals(List.of(atMs), requests);
        }

        void openSound() {
            desk.onSoundOpened();
            main.pass(0);
        }

        void closeSound() {
            desk.onSoundClosed();
            main.pass(0);
        }

        void showScreen() {
            if (mirrors) {
                assertFalse(mirrorScreens.isEmpty());
                assertTrue(desk.attachScreen(new ReceiverService.Screen() {
                    @Override public void onPictureSize(int width, int height) {}
                    @Override public void onSessionEnded() {}
                }));
            } else {
                assertFalse(musicScreens.isEmpty());
                assertTrue(desk.music().attach(new NowPlaying.Screen() {
                    @Override public void onTrackChanged() {}
                    @Override public void onMusicEnded() {}
                }));
            }
            shared.screenInFront(true);
        }
    }

    @Test public void aLateFirstSoundKeepsItsArrivalUntilTheRequestedScreenComes() {
        for (boolean mirrors : new boolean[] {false, true}) {
            for (long firstSound : new long[] {0, 128, 1_500, 3_600, 3_649}) {
                for (long lossAfterSound : new long[] {560, 563}) {
                    try (Fixture f = new Fixture(mirrors)) {
                        f.firstSound(firstSound);
                        f.until(firstSound + lossAfterSound);
                        f.shared.onLost();
                        assertTrue(f.endedAt.isEmpty());
                        f.until(firstSound + 2_400);
                        assertTrue("the first sound still has its arrival window",
                                f.endedAt.isEmpty());
                        if (!mirrors) {
                            assertEquals(List.of(firstSound + 1_000), f.musicScreens);
                        }
                        f.showScreen();
                        assertEquals(List.of(firstSound, firstSound + 2_400), f.requests);
                        assertTrue(f.endedAt.isEmpty());
                        assertFalse(f.silenced);
                        f.until(firstSound + 3_000);
                        assertTrue("presentation cancelled the deadline", f.endedAt.isEmpty());
                        f.until(firstSound + 3_100);
                        f.shared.onLost();
                        assertEquals(List.of(firstSound + 3_100), f.endedAt);
                    }
                }
            }
        }
    }

    @Test public void aPendingLossEndsTheSessionExactlyThreeSecondsAfterItsFirstSound() {
        for (boolean mirrors : new boolean[] {false, true}) {
            try (Fixture f = new Fixture(mirrors)) {
                long firstSound = 3_649;
                f.firstSound(firstSound);
                f.until(firstSound + 563);
                f.shared.onLost();
                f.until(firstSound + 2_999);
                assertTrue(f.endedAt.isEmpty());
                assertTrue("the session waits silently for its window", f.silenced);
                f.until(firstSound + 3_000);
                assertEquals(List.of(firstSound + 3_000), f.endedAt);
                assertTrue(f.silenced);
                assertEquals(List.of(firstSound), f.requests);
                f.until(firstSound + 3_500);
                f.showScreen();
                f.shared.onRegained();
                assertEquals("a late window cannot reclaim the lost focus",
                        List.of(firstSound), f.requests);
                assertEquals(List.of(firstSound + 3_000), f.endedAt);
                assertTrue(f.silenced);
            }
        }
    }

    @Test public void aLossAfterTheFirstSoundsDeadlineIsDeliveredImmediately() {
        for (boolean mirrors : new boolean[] {false, true}) {
            try (Fixture f = new Fixture(mirrors)) {
                long firstSound = 3_600;
                f.firstSound(firstSound);
                f.until(firstSound + 3_000);
                assertTrue("expiry alone is not a loss", f.endedAt.isEmpty());
                f.until(firstSound + 3_001);
                f.shared.onLost();
                assertEquals(List.of(firstSound + 3_001), f.endedAt);
                assertTrue(f.silenced);
                f.until(firstSound + 4_000);
                f.showScreen();
                assertEquals(List.of(firstSound), f.requests);
            }
        }
    }

    @Test public void aTrackGapDoesNotMoveTheFirstSoundsDeadline() {
        for (boolean mirrors : new boolean[] {false, true}) {
            try (Fixture f = new Fixture(mirrors)) {
                long firstSound = 3_600;
                f.firstSound(firstSound);
                f.until(firstSound + 900);
                f.closeSound();
                f.until(firstSound + 1_400);
                f.openSound();
                assertEquals(List.of(firstSound, firstSound + 1_400), f.requests);
                f.until(firstSound + 2_000);
                f.shared.onLost();
                f.until(firstSound + 2_999);
                assertTrue(f.endedAt.isEmpty());
                f.until(firstSound + 3_000);
                assertEquals("the second stream has no new arrival window",
                        List.of(firstSound + 3_000), f.endedAt);
                assertEquals(List.of(firstSound, firstSound + 1_400), f.requests);
            }
        }
    }

    @Test public void reopeningSoundAfterAClosedStreamStillMakesANewFocusRequest() {
        for (boolean mirrors : new boolean[] {false, true}) {
            for (boolean known : new boolean[] {false, true}) {
                try (Fixture f = new Fixture(mirrors)) {
                    if (known) f.desk.onTrackInfo(new TrackInfo("Track", "Artist", "Album"));
                    long firstSound = 3_649;
                    f.firstSound(firstSound);
                    f.until(firstSound + 1_000);
                    f.closeSound();
                    f.until(firstSound + 5_000);
                    assertTrue("a close without a loss leaves the session open",
                            f.endedAt.isEmpty());
                    f.openSound();
                    assertEquals(List.of(firstSound, firstSound + 5_000), f.requests);
                    assertTrue(f.endedAt.isEmpty());
                    assertFalse(f.silenced);
                    f.until(firstSound + 5_100);
                    f.shared.onLost();
                    assertEquals("the reopened stream did not rearm arrival protection",
                            List.of(firstSound + 5_100), f.endedAt);
                    assertEquals(List.of(firstSound, firstSound + 5_000), f.requests);
                }
            }
        }
    }

    @Test public void aClosedPausedArrivalKeepsItsShareButNeverExtendsItsDeadline() {
        for (boolean known : new boolean[] {false, true}) {
            for (boolean arrives : new boolean[] {false, true}) {
                try (Fixture f = new Fixture(false)) {
                    if (known) f.desk.onTrackInfo(new TrackInfo("Track", "Artist", "Album"));
                    f.firstSound(3_600);
                    f.until(4_163);
                    f.shared.onLost();
                    f.until(4_600);
                    f.desk.onTrackPlaybackState(TrackPlaybackState.STOPPED);
                    f.closeSound();
                    if (arrives) {
                        f.until(6_000);
                        f.showScreen();
                        assertEquals(List.of(3_600L, 6_000L), f.requests);
                    }
                    f.until(6_599);
                    assertTrue(f.endedAt.isEmpty());
                    f.until(6_600);
                    assertEquals(arrives ? List.of() : List.of(6_600L), f.endedAt);
                    assertEquals(arrives ? List.of(3_600L, 6_000L) : List.of(3_600L),
                            f.requests);
                }
            }
        }
    }

    @Test public void aLoanDoesNotTurnAnUnseenArrivalIntoAPresentedMusicScreen() {
        for (boolean video : new boolean[] {false, true}) {
            try (Fixture f = new Fixture(false)) {
                f.desk.onTrackInfo(new TrackInfo("Track", "Artist", "Album"));
                f.firstSound(0);
                f.until(563);
                f.shared.onLost();
                f.until(1_001);
                f.desk.onSessionCovered(video, 1);
                f.main.pass(0);
                f.closeSound();
                f.until(5_000);
                assertEquals("giving up the unseen arrival delivers its retained loss",
                        List.of(1_001L), f.endedAt);
                assertEquals(List.of(0L), f.requests);
                assertTrue(f.silenced);
            }
        }
    }

    @Test public void aMirrorAlreadyShownBeforeItsSoundHasNoLaterArrivalExemption() {
        try (Fixture f = new Fixture(true)) {
            f.until(300);
            f.showScreen();
            f.firstSound(3_649);
            f.until(3_649 + 563);
            f.shared.onLost();
            assertEquals(List.of(3_649L + 563), f.endedAt);
            assertEquals(List.of(3_649L), f.requests);
            assertTrue(f.silenced);
        }
    }
}
