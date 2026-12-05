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
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.music.SharedFocus;
import tv.mooncast.receiver.music.SoundFocus;

/** Choosing a sound card does not make a held web sound ready to be heard. */
public class WebSoundStartupFocusTest implements SoundFocus.Platform {
    private final HandRunThread main = new HandRunThread();
    private final SharedFocus shared = new SharedFocus(this, main);
    private final List<NotingPlayer> players = new ArrayList<>();
    private final List<PlaybackStatus> told = new ArrayList<>();
    private int requests;
    private int cards;
    private int yielded;
    private boolean granted = true;
    private Runnable whenPaused;
    private final MediaPresenter presenter = new MediaPresenter(main, reports -> {
        NotingPlayer player = new NotingPlayer(reports);
        players.add(player);
        return player;
    }, new MediaPresenter.Host() {
        @Override public void openMediaScreen() {}
        @Override public void onViewerLeft() {}
        @Override public void onPlaybackTaken() { yielded++; }
        @Override public boolean mayLaySoundCards() { return true; }
        @Override public SoundCard laySoundCard() {
            cards++;
            return new SoundCard() {
                @Override public void show(Overlay now) {}
                @Override public void lift() {}
            };
        }
    }, ReceiverLog.NONE, 1920, 1080);
    private final SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
            SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
            (proxy, method, arguments) -> null);
    private final MediaPresenter.Screen screen = new MediaPresenter.Screen() {
        @Override public void onVideo() {}
        @Override public void onVideoSize(int width, int height) {}
        @Override public void onSoundOnly(boolean sound) {}
        @Override public void onOverlay(Overlay shown) {}
        @Override public void onPhoto(Bitmap photo) {}
        @Override public void onMediaEnded() {}
    };

    @Override public boolean request() { requests++; return granted; }
    @Override public void abandon() {}

    @Before public void connectFocus() {
        SharedFocus.Part part = shared.part();
        part.tell(presenter.presentOn(new Presence.Session() {
            @Override public void open(SessionFacts initial) {}
            @Override public void say(SessionFacts facts) {}
            @Override public void close() {}
        }, part));
    }

    @After public void close() { presenter.shutdown(); }

    private NotingPlayer ask(double start) {
        presenter.onPlay(new PlaybackRequest("http://192.0.2.1/sound.mp3", 0, start, 1,
                Map.of("clientBundleID", "com.apple.WebKit.GPU")), status -> {
                    told.add(status);
                    if (status == PlaybackStatus.PAUSED && whenPaused != null) {
                        Runnable next = whenPaused;
                        whenPaused = null;
                        next.run();
                    }
                });
        main.pass(0);
        return players.get(players.size() - 1);
    }

    private NotingPlayer prepareInCard() {
        NotingPlayer player = ask(0);
        main.pass(200);
        player.reports.onLoaded(40_000, 0, 0);
        assertEquals("the card is chosen at preparation", 1, cards);
        assertFalse(player.running);
        assertEquals(List.of(PlaybackStatus.LOADING), told);
        return player;
    }

    private void loseDuringHold() {
        main.pass(563 - main.nowMs());
        shared.onLost();
        assertEquals("the held sound has not reclaimed yet", 1, requests);
    }

    private void assertStartsAtTheEndOfItsHold(NotingPlayer player) {
        main.pass(1_499 - main.nowMs());
        assertFalse(player.running);
        assertEquals(1, requests);
        main.pass(1);
        assertTrue(player.running);
        assertEquals(PlaybackStatus.PLAYING, told.get(told.size() - 1));
        assertEquals(2, requests);
        shared.onLost();
        assertFalse("a loss after the sound starts is permanent", player.running);
        shared.onRegained();
        assertFalse(player.running);
        assertEquals(2, requests);
    }

    @Test public void aCardChosenBeforeTheHoldEndsStillProtectsItsSound() {
        NotingPlayer player = prepareInCard();
        loseDuringHold();
        assertStartsAtTheEndOfItsHold(player);
    }

    @Test public void aLoadingSurfaceDoesNotPresentTheSoundWhileItsCardIsHeld() {
        NotingPlayer player = ask(0);
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        shared.screenInFront(true);
        main.pass(200);
        player.reports.onLoaded(40_000, 0, 0);
        assertEquals(1, cards);
        // Card readiness owns presentation even if a former surface remains recorded.
        loseDuringHold();
        assertStartsAtTheEndOfItsHold(player);
    }

    @Test public void aLateLoadingWindowDoesNotEndTheSoundCardArrival() {
        NotingPlayer player = prepareInCard();
        main.pass(250);
        assertFalse(presenter.attach(screen));
        shared.screenInFront(true);
        shared.screenInFront(false);
        loseDuringHold();
        assertStartsAtTheEndOfItsHold(player);
    }

    @Test public void aWindowAlreadyInFrontStillMakesTheLossPermanent() {
        shared.screenInFront(true);
        NotingPlayer player = prepareInCard();
        loseDuringHold();
        main.pass(1_500 - main.nowMs());
        assertFalse(player.running);
        assertTrue(player.released);
        assertEquals(1, yielded);
        assertEquals(1, requests);
    }

    @Test public void aTemporaryLossBeforeThePermanentOneDoesNotBlockTheHeldSound() {
        NotingPlayer player = prepareInCard();
        shared.onLostForAMoment();
        loseDuringHold();
        assertStartsAtTheEndOfItsHold(player);
    }

    private NotingPlayer pauseUntilTheHoldEnds() {
        NotingPlayer player = prepareInCard();
        main.pass(563 - main.nowMs());
        shared.onLostForAMoment();
        main.pass(1_500 - main.nowMs());
        assertFalse("readiness alone does not resume a temporary focus pause", player.running);
        assertEquals(PlaybackStatus.PAUSED, told.get(told.size() - 1));
        assertEquals(1, requests);
        return player;
    }

    private void assertArrivalThenOrdinaryLoss(NotingPlayer player) {
        assertTrue(player.running);
        assertEquals(PlaybackStatus.PLAYING, told.get(told.size() - 1));
        assertEquals(2, requests);
        shared.onRegained();
        shared.onLost();
        assertFalse("the next permanent loss follows ordinary playback rules", player.running);
        shared.onRegained();
        assertFalse(player.running);
        assertEquals(2, requests);
    }

    @Test public void aPermanentLossAfterTheHoldReleasesTheTemporaryPauseOnce() {
        NotingPlayer player = pauseUntilTheHoldEnds();
        main.pass(100);
        shared.onLost();
        assertArrivalThenOrdinaryLoss(player);
    }

    @Test public void aTemporaryLossAloneWaitsForItsGainAfterTheHoldEnds() {
        NotingPlayer player = pauseUntilTheHoldEnds();
        main.pass(500);
        assertFalse(player.running);
        assertEquals(1, requests);
        shared.onRegained();
        assertTrue(player.running);
        assertEquals(1, requests);
        shared.onLost();
        shared.onRegained();
        assertFalse(player.running);
        assertEquals(1, requests);
    }

    @Test public void aNewDataWaitWithdrawsReadinessBeforeAPermanentLoss() {
        NotingPlayer player = pauseUntilTheHoldEnds();
        main.pass(50);
        player.reports.onNews(PlayerNews.STALLED, "");
        main.pass(50);
        shared.onLost();
        assertFalse(player.running);
        assertEquals("readiness at 1500 no longer applies at 1600", 1, requests);
        player.reports.onNews(PlayerNews.RESUMED, "");
        assertArrivalThenOrdinaryLoss(player);
    }

    @Test public void picturesWithdrawCardReadinessUntilTheirSurfaceComes() {
        NotingPlayer player = pauseUntilTheHoldEnds();
        main.pass(50);
        player.reports.onPictureSize(1920, 1080);
        main.pass(50);
        shared.onLost();
        assertFalse(player.running);
        assertEquals(1, requests);
        assertTrue(presenter.attach(screen));
        shared.screenInFront(true);
        assertEquals("a window without its surface is still loading", 1, requests);
        presenter.setDisplay(surface);
        assertArrivalThenOrdinaryLoss(player);
    }

    @Test public void aReplacedPlayerCannotWithdrawItsSuccessorsReadiness() {
        prepareInCard();
        main.pass(563 - main.nowMs());
        shared.onLostForAMoment();
        whenPaused = () -> {
            presenter.onPlay(new PlaybackRequest("http://192.0.2.1/next.mp3", 0, 0, 1,
                    Map.of()), told::add);
            main.pass(0);
            shared.onLostForAMoment();
            players.get(1).reports.onLoaded(40_000, 0, 0);
        };
        main.pass(1_500 - main.nowMs());
        assertEquals(2, players.size());
        NotingPlayer next = players.get(1);
        assertFalse(next.running);
        assertEquals(2, requests);
        main.pass(100);
        shared.onLost();
        assertTrue("the old report must not erase the new card's readiness", next.running);
        assertEquals(3, requests);
        shared.onLost();
        shared.onRegained();
        assertFalse(next.running);
        assertEquals(3, requests);
    }

    @Test public void aReplacedPlayerCannotMakeItsHeldSuccessorReady() {
        prepareInCard();
        main.pass(563 - main.nowMs());
        shared.onLostForAMoment();
        whenPaused = () -> {
            NotingPlayer next = ask(0);
            shared.onLostForAMoment();
            next.reports.onLoaded(40_000, 0, 0);
        };
        main.pass(1_500 - main.nowMs());
        assertEquals(2, players.size());
        NotingPlayer next = players.get(1);
        main.pass(100);
        shared.onLost();
        assertFalse(next.running);
        assertEquals("the old report must not mark the new held card ready", 2, requests);
        main.pass(3_000 - main.nowMs());
        assertTrue(next.running);
        assertEquals(3, requests);
    }

    @Test public void readinessInAnExistingWindowDoesNotProtectALaterLoss() {
        shared.screenInFront(true);
        NotingPlayer player = pauseUntilTheHoldEnds();
        main.pass(100);
        shared.onLost();
        shared.onRegained();
        assertFalse(player.running);
        assertEquals(1, requests);
    }

    @Test public void aSenderPauseDuringTheHoldRemainsPausedAtPresentation() {
        NotingPlayer player = prepareInCard();
        loseDuringHold();
        presenter.onRate(0);
        main.pass(1_500 - main.nowMs());
        assertFalse(player.running);
        assertEquals(PlaybackStatus.PAUSED, told.get(told.size() - 1));
        assertEquals(2, requests);
        shared.onLost();
        shared.onRegained();
        presenter.onRate(1);
        main.pass(0);
        assertFalse(player.running);
        assertTrue(player.released);
        assertEquals("a yielded sound needs a new play request", 2, requests);
        assertEquals(1, yielded);
    }

    @Test public void aRefusedReclaimDoesNotCauseASecondRequestAtThePlayingReport() {
        NotingPlayer player = prepareInCard();
        shared.onLostForAMoment();
        loseDuringHold();
        granted = false;
        main.pass(1_500 - main.nowMs());
        assertTrue(player.running);
        assertEquals(2, requests);
        main.pass(500);
        assertEquals(2, requests);
    }

    @Test public void theInitialSeekMustFinishAsWellAsTheHold() {
        NotingPlayer player = ask(3);
        loseDuringHold();
        main.pass(1_400 - main.nowMs());
        player.reports.onLoaded(40_000, 0, 0);
        assertEquals(List.of(3_000L), player.moves);
        assertEquals(1, cards);
        main.pass(1_500 - main.nowMs());
        assertFalse(player.running);
        assertEquals(1, requests);
        player.reports.onMoved();
        assertTrue(player.running);
        assertEquals(2, requests);
    }

    @Test public void aSoundStillWaitingForDataIsNotPresentedWhenTheHoldEnds() {
        NotingPlayer player = prepareInCard();
        player.reports.onNews(PlayerNews.STALLED, "");
        loseDuringHold();
        main.pass(1_500 - main.nowMs());
        assertEquals(PlaybackStatus.LOADING, told.get(told.size() - 1));
        assertEquals(1, requests);
        main.pass(300);
        player.reports.onNews(PlayerNews.RESUMED, "");
        assertTrue(player.running);
        assertEquals(PlaybackStatus.PLAYING, told.get(told.size() - 1));
        assertEquals(2, requests);
        shared.onLost();
        assertFalse(player.running);
    }

    @Test public void aFocusPauseDoesNotHideTheDataWaitFromPresentation() {
        NotingPlayer player = prepareInCard();
        shared.onLostForAMoment();
        player.reports.onNews(PlayerNews.STALLED, "");
        loseDuringHold();
        main.pass(1_500 - main.nowMs());
        assertFalse(player.running);
        assertEquals(1, requests);
        main.pass(300);
        player.reports.onNews(PlayerNews.RESUMED, "");
        assertTrue(player.running);
        assertEquals(PlaybackStatus.PLAYING, told.get(told.size() - 1));
        assertEquals(2, requests);
        shared.onLost();
        assertFalse(player.running);
    }

    @Test public void anExplicitPauseDoesNotWaitForDataThatItWillNotPlay() {
        NotingPlayer player = prepareInCard();
        player.reports.onNews(PlayerNews.STALLED, "");
        presenter.onRate(0);
        loseDuringHold();
        main.pass(1_500 - main.nowMs());
        assertFalse(player.running);
        assertEquals(PlaybackStatus.PAUSED, told.get(told.size() - 1));
        assertEquals(2, requests);
        shared.onLost();
        player.reports.onNews(PlayerNews.RESUMED, "");
        presenter.onRate(1);
        main.pass(0);
        assertFalse(player.running);
        assertTrue(player.released);
        assertEquals(2, requests);
        assertEquals(1, yielded);
    }
}
