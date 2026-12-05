package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.view.SurfaceHolder;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.music.SharedFocus;
import tv.mooncast.receiver.music.SoundFocus;

/** A sender's arrival can protect its start, but cannot reclaim focus indefinitely. */
public class PlaybackArrivalDeadlineTest {
    private static final class Fixture implements AutoCloseable, SoundFocus.Platform {
        final HandRunThread main = new HandRunThread();
        final SharedFocus shared = new SharedFocus(this, main);
        final List<NotingPlayer> players = new ArrayList<>();
        final List<PlaybackStatus> told = new ArrayList<>();
        int requests;
        int cards;
        int yielded;
        boolean allowCards;
        final MediaPresenter presenter = new MediaPresenter(main, reports -> {
            NotingPlayer player = new NotingPlayer(reports);
            players.add(player);
            return player;
        }, new MediaPresenter.Host() {
            @Override public void openMediaScreen() {}
            @Override public void onViewerLeft() {}
            @Override public void onPlaybackTaken() { yielded++; }
            @Override public boolean mayLaySoundCards() { return allowCards; }
            @Override public SoundCard laySoundCard() {
                cards++;
                return new SoundCard() {
                    @Override public void show(Overlay now) {}
                    @Override public void lift() {}
                };
            }
        }, ReceiverLog.NONE, 1920, 1080);
        final SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
                SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
                (proxy, method, arguments) -> null);
        final MediaPresenter.Screen screen = new MediaPresenter.Screen() {
            @Override public void onVideo() {}
            @Override public void onVideoSize(int width, int height) {}
            @Override public void onSoundOnly(boolean sound) {}
            @Override public void onOverlay(Overlay shown) {}
            @Override public void onPhoto(Bitmap photo) {}
            @Override public void onMediaEnded() {}
        };

        Fixture() { this(true); }

        Fixture(boolean allowCards) {
            this.allowCards = allowCards;
            SharedFocus.Part part = shared.part();
            part.tell(presenter.presentOn(new Presence.Session() {
                @Override public void open(SessionFacts initial) {}
                @Override public void say(SessionFacts facts) {}
                @Override public void close() {}
            }, part));
        }

        @Override public boolean request() { requests++; return true; }
        @Override public void abandon() {}
        @Override public void close() { presenter.shutdown(); }

        NotingPlayer play(boolean web) {
            presenter.onPlay(new PlaybackRequest("http://192.0.2.1/item", 0, 0, 1,
                    Map.of("clientBundleID", web ? "com.apple.WebKit.GPU" : "music.app")),
                    told::add);
            main.pass(0);
            return players.get(players.size() - 1);
        }

        void until(long atMs) {
            assertTrue("the scenario's clock only goes forward", atMs >= main.nowMs());
            main.pass(atMs - main.nowMs());
        }

        void surface() {
            assertTrue(presenter.attach(screen));
            presenter.setDisplay(surface);
            shared.screenInFront(true);
        }

        PlaybackStatus last() { return told.get(told.size() - 1); }

        void assertYielded(NotingPlayer player, int expectedRequests) {
            assertFalse(player.running);
            assertTrue(player.released);
            assertEquals(1, yielded);
            assertFalse(presenter.showing());
            assertFalse(presenter.attach(screen));
            shared.onRegained();
            assertFalse("a gain cannot undo a permanent loss", player.running);
            assertEquals(expectedRequests, requests);
        }
    }

    @Test public void aPendingLossIsDeliveredAtThreeSecondsEvenWithoutNewPlayerReports() {
        try (Fixture f = new Fixture()) {
            NotingPlayer player = f.play(true);
            f.until(600);
            player.reports.onLoaded(40_000, 0, 0);
            f.until(1_400);
            player.reports.onNews(PlayerNews.STALLED, "");
            f.until(2_000);
            f.shared.onLost();
            f.until(2_999);
            assertTrue(player.running);
            assertEquals(PlaybackStatus.LOADING, f.last());
            assertEquals(1, f.requests);
            f.until(3_000);
            f.assertYielded(player, 1);
            f.until(12_000);
            player.reports.onNews(PlayerNews.RESUMED, "");
            f.assertYielded(player, 1);
        }
    }

    @Test public void aDataWaitCannotTakeFocusBackSecondsAfterAnotherAppTookIt() {
        for (boolean sound : new boolean[] {true, false}) {
            try (Fixture f = new Fixture()) {
                NotingPlayer player = f.play(true);
                if (!sound) {
                    f.until(450);
                    f.surface();
                }
                f.until(600);
                player.reports.onLoaded(40_000, sound ? 0 : 1280, sound ? 0 : 720);
                f.until(1_400);
                player.reports.onNews(PlayerNews.STALLED, "");
                f.until(5_000);
                f.shared.onLost();
                f.assertYielded(player, 1);
                f.until(12_000);
                player.reports.onNews(PlayerNews.RESUMED, "");
                f.assertYielded(player, 1);
                assertEquals(sound ? 1 : 0, f.cards);
            }
        }
    }

    @Test public void aLongTemporaryPauseDoesNotProtectALaterPermanentLoss() {
        for (boolean sound : new boolean[] {true, false}) {
            try (Fixture f = new Fixture()) {
                NotingPlayer player = f.play(true);
                if (!sound) {
                    f.until(450);
                    f.surface();
                }
                f.until(600);
                player.reports.onLoaded(40_000, sound ? 0 : 1280, sound ? 0 : 720);
                f.until(800);
                f.shared.onLostForAMoment();
                f.until(20_000);
                assertFalse(player.running);
                assertEquals(1, f.requests);
                f.shared.onLost();
                f.assertYielded(player, 1);
            }
        }
    }

    @Test public void aNativeSoundHasTheSameDeadlineEvenIfPreparationComesLater() {
        for (long preparedAt : new long[] {300, 4_000}) {
            try (Fixture f = new Fixture()) {
                NotingPlayer player = f.play(false);
                f.until(100);
                f.shared.onLostForAMoment();
                f.until(preparedAt);
                player.reports.onLoaded(40_000, 0, 0);
                assertFalse(player.running);
                assertEquals(1, f.cards);
                f.until(20_000);
                f.shared.onLost();
                f.assertYielded(player, 1);
            }
        }
    }

    @Test public void aSlowVideoCannotExtendItsArrivalUntilPreparationAndSurfaceFinallyMeet() {
        for (boolean surfaceFirst : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                NotingPlayer player = f.play(false);
                f.until(450);
                if (surfaceFirst) f.surface();
                else player.reports.onLoaded(40_000, 1280, 720);
                f.until(563);
                f.shared.onLost();
                f.until(4_000);
                if (surfaceFirst) player.reports.onLoaded(40_000, 1280, 720);
                else assertFalse(f.presenter.attach(f.screen));
                f.assertYielded(player, 1);
                assertFalse("the expired arrival never starts the late video",
                        f.told.contains(PlaybackStatus.PLAYING));
            }
        }
    }

    @Test public void aSoundWithoutACardHasTheSameDeadlineWhileItsSurfaceIsLate() {
        for (boolean web : new boolean[] {false, true}) {
            for (boolean lostBeforePreparation : new boolean[] {false, true}) {
                try (Fixture f = new Fixture(false)) {
                    NotingPlayer player = f.play(web);
                    if (lostBeforePreparation) {
                        f.until(400);
                        f.shared.onLost();
                    }
                    f.until(600);
                    player.reports.onLoaded(40_000, 0, 0);
                    if (!lostBeforePreparation) {
                        f.until(800);
                        f.shared.onLost();
                    }
                    f.until(2_999);
                    assertFalse(player.running);
                    assertEquals(PlaybackStatus.LOADING, f.last());
                    assertEquals(1, f.requests);
                    f.until(4_000);
                    assertFalse(f.presenter.attach(f.screen));
                    f.assertYielded(player, 1);
                    assertEquals("the sound belongs on its screen", 0, f.cards);
                    assertFalse("a late sound surface cannot revive the expired arrival",
                            f.told.contains(PlaybackStatus.PLAYING));
                }
            }
        }
    }

    @Test public void presentationBeforeTheDeadlineStillEndsProtectionAtOnce() {
        for (boolean web : new boolean[] {false, true}) {
            for (boolean sound : new boolean[] {false, true}) {
                try (Fixture f = new Fixture()) {
                    NotingPlayer player = f.play(web);
                    f.until(200);
                    if (!sound) f.surface();
                    f.until(563);
                    f.shared.onLost();
                    f.until(700);
                    player.reports.onLoaded(40_000, sound ? 0 : 1280, sound ? 0 : 720);
                    f.until(1_500);
                    assertTrue(player.running);
                    assertEquals(2, f.requests);
                    f.until(1_600);
                    f.shared.onLost();
                    f.assertYielded(player, 2);
                    f.until(3_500);
                    f.assertYielded(player, 2);
                }
            }
        }
    }

    @Test public void aGainBeforeTheDeadlineClearsTheLossThatWasBeingHeld() {
        try (Fixture f = new Fixture()) {
            NotingPlayer player = f.play(true);
            f.until(600);
            player.reports.onLoaded(40_000, 0, 0);
            f.until(1_400);
            player.reports.onNews(PlayerNews.STALLED, "");
            f.until(2_000);
            f.shared.onLost();
            f.until(2_500);
            f.shared.onRegained();
            f.until(3_000);
            assertTrue("the regained focus is not lost again at the deadline", player.running);
            assertEquals(PlaybackStatus.LOADING, f.last());
            f.until(4_000);
            player.reports.onNews(PlayerNews.RESUMED, "");
            assertTrue(player.running);
            assertEquals(PlaybackStatus.PLAYING, f.last());
            assertEquals("a gain needs no new physical request", 1, f.requests);
        }
    }

    @Test public void expiryAloneDoesNotTurnATemporaryPauseIntoAPermanentOne() {
        try (Fixture f = new Fixture()) {
            NotingPlayer player = f.play(true);
            f.until(600);
            player.reports.onLoaded(40_000, 0, 0);
            f.until(800);
            f.shared.onLostForAMoment();
            f.until(4_000);
            assertFalse(player.running);
            f.shared.onRegained();
            assertTrue(player.running);
            assertEquals(PlaybackStatus.PLAYING, f.last());
            assertEquals(1, f.requests);
        }
    }

    @Test public void aCancelledOrReplacedArrivalCannotExpireItsSuccessor() {
        for (boolean stoppedFirst : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                NotingPlayer first = f.play(true);
                f.until(600);
                first.reports.onLoaded(40_000, 0, 0);
                f.until(1_400);
                first.reports.onNews(PlayerNews.STALLED, "");
                f.until(2_000);
                f.shared.onLost();
                if (stoppedFirst) {
                    f.presenter.onStop();
                    f.main.pass(0);
                }
                f.until(2_500);
                NotingPlayer next = f.play(true);
                assertTrue(first.released);
                f.until(2_600);
                next.reports.onLoaded(40_000, 0, 0);
                f.until(2_800);
                f.shared.onLost();
                f.until(3_999);
                assertFalse(next.running);
                assertEquals(PlaybackStatus.LOADING, f.last());
                assertEquals(2, f.requests);
                f.until(4_000);
                assertTrue("the old deadline must not consume the new arrival", next.running);
                assertEquals(PlaybackStatus.PLAYING, f.last());
                assertEquals(3, f.requests);
                f.until(5_500);
                assertTrue("presentation also cancels the new deadline", next.running);
                assertEquals(3, f.requests);
            }
        }
    }

    @Test public void aReplacementGetsItsDeadlineFromItsOwnPlayRequest() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = f.play(false);
            f.until(2_500);
            NotingPlayer next = f.play(true);
            assertTrue(first.released);
            f.until(2_600);
            next.reports.onLoaded(40_000, 0, 0);
            f.until(2_800);
            f.shared.onLost();
            f.until(3_900);
            next.reports.onNews(PlayerNews.STALLED, "");
            f.until(5_499);
            assertTrue(next.running);
            assertEquals(PlaybackStatus.LOADING, f.last());
            assertEquals(2, f.requests);
            f.until(5_500);
            f.assertYielded(next, 2);
        }
    }
}
