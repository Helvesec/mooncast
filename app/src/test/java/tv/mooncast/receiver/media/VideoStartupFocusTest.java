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

/** Sender requests, focus callbacks and window arrival are independently ordered here. */
public class VideoStartupFocusTest implements SoundFocus.Platform {
    private final HandRunThread thread = new HandRunThread();
    private final List<NotingPlayer> players = new ArrayList<>();
    private final List<PlaybackStatus> told = new ArrayList<>();
    private final SharedFocus shared = new SharedFocus(this, thread);
    private int requests;
    private int abandons;
    private int yielded;
    private boolean cards;
    private boolean granted = true;
    private boolean delayed;
    private final MediaPresenter presenter = new MediaPresenter(thread, reports -> {
        NotingPlayer player = new NotingPlayer(reports);
        players.add(player);
        return player;
    }, new MediaPresenter.Host() {
        @Override public void openMediaScreen() {}
        @Override public void onViewerLeft() {}
        @Override public void onPlaybackTaken() { yielded++; }
        @Override public boolean mayLaySoundCards() { return cards; }
        @Override public SoundCard laySoundCard() {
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
    @Override public boolean canPlaySound() { return !delayed; }
    @Override public void abandon() { abandons++; }

    @Before public void connectTheSharedFocus() {
        SharedFocus.Part part = shared.part();
        Presence presence = presenter.presentOn(new Presence.Session() {
            @Override public void open(SessionFacts initial) {}
            @Override public void say(SessionFacts facts) {}
            @Override public void close() {}
        }, part);
        part.tell(presence);
        presenter.trial().holdStarts(0);
    }

    @After public void close() { presenter.shutdown(); }

    private NotingPlayer ask() {
        presenter.onPlay(new PlaybackRequest("http://192.0.2.1/clip.mp4", 0, 0, 1, Map.of()),
                told::add);
        presenter.onRate(1);
        thread.pass(0);
        return players.get(players.size() - 1);
    }

    private void attachAndLoad(NotingPlayer player) {
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        player.reports.onLoaded(45_000, 1280, 720);
    }

    @Test public void aDelayedInitialFocusLeavesTheVideoSilentUntilAndroidGrantsIt() {
        delayed = true;
        NotingPlayer player = ask();
        assertEquals(0f, player.volume, 0f);
        attachAndLoad(player);
        assertTrue(player.running);
        assertEquals(0f, player.volume, 0f);
        assertEquals(1, requests);
        delayed = false;
        shared.onRegained();
        assertTrue(player.running);
        assertEquals(1f, player.volume, 0f);
        assertEquals(1, requests);
    }

    @Test public void senderPlaySurvivesFocusTakenBeforeItsWindowAndPreparedScreen() {
        for (boolean windowFirst : new boolean[] {false, true}) {
            shared.screenInFront(false);
            NotingPlayer player = ask();
            shared.onLost();
            int before = requests;
            if (windowFirst) shared.screenInFront(true);
            assertEquals("the loading window does not complete presentation", before, requests);
            attachAndLoad(player);
            assertEquals("one new physical request with the prepared screen", before + 1,
                    requests);
            if (!windowFirst) shared.screenInFront(true);
            assertEquals("later window focus does not request again", before + 1, requests);
            assertTrue("the sender still wants to play", player.running);
            thread.pass(250);
            assertEquals(1, presenter.playbackState().rate, 0);
            assertFalse("no permanent pause was reported", told.contains(PlaybackStatus.PAUSED));
            presenter.onStop();
            thread.pass(0);
        }
    }

    @Test public void aLossAfterTheLoadingWindowWaitsForBothPreparationAndItsSurface() {
        for (boolean surfaceFirst : new boolean[] {false, true}) {
            shared.screenInFront(false);
            NotingPlayer player = ask();
            shared.screenInFront(true);
            shared.onLost();
            int before = requests;
            assertTrue(presenter.attach(screen));
            if (surfaceFirst) presenter.setDisplay(surface);
            else player.reports.onLoaded(45_000, 1280, 720);
            assertEquals("neither preparation nor a surface alone is presentation", before,
                    requests);
            if (surfaceFirst) player.reports.onLoaded(45_000, 1280, 720);
            else presenter.setDisplay(surface);
            assertEquals(before + 1, requests);
            assertTrue(player.running);
            assertFalse(told.contains(PlaybackStatus.PAUSED));
            shared.onLost();
            assertFalse("a loss after presentation remains permanent", player.running);
            shared.onRegained();
            shared.screenInFront(true);
            assertFalse(player.running);
            presenter.onStop();
            thread.pass(0);
            told.clear();
        }
    }

    @Test public void aPermanentLossAfterArrivalEndsTheVideoUntilANewPlayRequest() {
        NotingPlayer player = ask();
        shared.onLost();
        attachAndLoad(player);
        shared.screenInFront(true);
        shared.onLost();
        assertFalse(player.running);
        shared.onRegained();
        shared.screenInFront(false);
        shared.screenInFront(true);
        assertFalse("returning a window does not rearm startup", player.running);
        presenter.onRate(1);
        thread.pass(0);
        assertFalse(player.running);
        assertTrue(player.released);
        assertEquals(2, requests);
        assertEquals(1, yielded);
        NotingPlayer next = ask();
        attachAndLoad(next);
        assertTrue(next.running);
        assertEquals(3, requests);
    }

    @Test public void aSenderPauseWhileTheWindowArrivesIsNotOverridden() {
        NotingPlayer player = ask();
        shared.onLost();
        presenter.onRate(0);
        thread.pass(0);
        attachAndLoad(player);
        shared.screenInFront(true);
        assertFalse(player.running);
        assertTrue(told.contains(PlaybackStatus.PAUSED));
        assertEquals(2, requests);
    }

    @Test public void aTransientLossStillWaitsForGainAcrossWindowArrival() {
        NotingPlayer player = ask();
        shared.onLostForAMoment();
        attachAndLoad(player);
        shared.screenInFront(true);
        assertFalse(player.running);
        assertEquals("a transient interruption is not stolen back", 1, requests);
        shared.onRegained();
        assertTrue(player.running);
    }

    @Test public void aRefusedArrivalKeepsPlayingAndTheSameVideoCanAskAgainOnResume() {
        for (boolean temporaryFirst : new boolean[] {false, true}) {
            shared.screenInFront(false);
            granted = true;
            int before = requests;
            NotingPlayer player = ask();
            if (temporaryFirst) shared.onLostForAMoment();
            shared.onLost();
            assertEquals("the retained loss immediately silences the video", 0f, player.volume, 0f);
            granted = false;
            attachAndLoad(player);
            shared.screenInFront(true);
            assertTrue("refusal does not pause the sender's video", player.running);
            assertEquals("the sender's video stays silent after refusal", 0f, player.volume, 0f);
            thread.pass(250);
            assertEquals("ending a transient pause must not retry the refused request",
                    before + 2, requests);
            shared.onLostForAMoment();
            shared.onLost();
            assertTrue("no focus share remains to pause playback", player.running);
            presenter.onRate(0);
            thread.pass(0);
            assertFalse(player.running);
            granted = true;
            presenter.onRate(1);
            thread.pass(0);
            assertTrue(player.running);
            assertEquals("the same video's explicit resume asks again", before + 3, requests);
            assertEquals("a granted retry restores sound", 1f, player.volume, 0f);
            presenter.onStop();
            thread.pass(0);
        }
    }

    @Test public void aStoppedStartupDoesNotTakeFocusWhenItsWindowFinallyArrives() {
        NotingPlayer player = ask();
        shared.onLost();
        presenter.onStop();
        thread.pass(0);
        shared.screenInFront(true);
        assertTrue(player.released);
        assertEquals(1, requests);
        assertEquals("the lost focus is not abandoned", 0, abandons);
    }

    @Test public void anAlreadyForegroundWindowDoesNotProtectLoadingFromPermanentLoss() {
        shared.screenInFront(true);
        NotingPlayer player = ask();
        shared.onLost();
        assertFalse(presenter.attach(screen));
        player.reports.onLoaded(45_000, 1280, 720);
        shared.screenInFront(true);
        assertFalse(player.running);
        assertTrue(player.released);
        assertEquals(1, yielded);
        assertEquals(1, requests);
    }

    @Test public void aPresentedSessionHearsTheLossWhileItsNewVideoLoads() {
        List<String> session = new ArrayList<>();
        SharedFocus.Part sound = shared.part();
        sound.tell(new SharedFocus.Listener() {
            @Override public void onLost() { session.add("lost"); }
            @Override public void onLostForAMoment() { session.add("moment"); }
            @Override public void onRegained() { session.add("regained"); }
        });
        sound.beginArrival();
        sound.request();
        shared.screenInFront(true);
        NotingPlayer player = ask();
        thread.pass(300);
        shared.onLost();
        assertEquals(List.of("lost"), session);
        assertFalse(presenter.attach(screen));
        player.reports.onLoaded(45_000, 1280, 720);
        thread.pass(250);
        assertFalse(player.running);
        assertEquals(0, presenter.playbackState().rate, 0);
        assertEquals(1, requests);
        assertEquals(List.of("lost"), session);
        sound.abandon();
    }

    @Test public void theFollowingVideoOnAKeptScreenYieldsDuringLoading() {
        NotingPlayer first = ask();
        attachAndLoad(first);
        shared.screenInFront(true);
        first.reports.onNews(PlayerNews.FIRST_PICTURE, "");
        presenter.onTakenBack();
        thread.pass(200);
        NotingPlayer following = ask();
        thread.pass(300);
        shared.onLost();
        following.reports.onLoaded(45_000, 1280, 720);
        thread.pass(250);
        assertFalse(following.running);
        assertTrue(following.released);
        assertEquals(1, yielded);
        assertEquals(0, presenter.playbackState().rate, 0);
        assertEquals("each player requests once, with no reclaim on preparation", 2, requests);
    }

    @Test public void aSoundCardCompletesStartupWithoutWaitingForAnActivityWindow() {
        cards = true;
        NotingPlayer player = ask();
        shared.onLost();
        player.reports.onLoaded(45_000, 0, 0);
        assertTrue(player.running);
        assertEquals(2, requests);
        shared.onLost();
        assertFalse("startup ended when the card was chosen", player.running);
        assertTrue(player.released);
        assertEquals(1, yielded);
    }

    @Test public void aSessionClipYieldsOnTheNextLossEvenBeforePreparation() {
        NotingPlayer player = ask();
        thread.pass(560);
        shared.onLost();
        thread.pass(1_840);
        assertTrue(presenter.attach(screen));
        presenter.onScreenStopped(screen, ScreenStop.VIEWER_LEFT, false, () -> true);
        shared.onLost();
        assertTrue(player.released);
        assertEquals(1, yielded);
        assertEquals(2, requests);
    }

    @Test public void aClipHeardWhileMusicLeavesCompletesArrivalBeforePreparation() {
        presenter.onMusicScreenInFront(true);
        NotingPlayer player = ask();
        presenter.onMusicLeaving(true);
        thread.pass(560);
        shared.onLost();
        player.reports.onPictureSize(1280, 720);
        assertEquals(2, requests);
        shared.onLost();
        assertTrue(player.released);
        assertEquals(1, yielded);
    }

    @Test public void aClipHeardWithoutItsScreenCompletesStartup() {
        NotingPlayer player = ask();
        thread.pass(560);
        shared.onLost();
        thread.pass(1_840);
        assertTrue(presenter.attach(screen));
        presenter.onScreenStopped(screen, ScreenStop.VIEWER_LEFT, false, () -> true);
        assertFalse("its pictures stop before preparation", player.picturesNeeded);
        assertEquals("a session clip completes its arrival on departure", 2, requests);
        player.reports.onLoaded(45_000, 1280, 720);
        assertTrue(player.running);
        assertFalse(player.picturesNeeded);
        assertEquals("the early focus loss is reclaimed", 2, requests);
        shared.onLost();
        assertFalse(player.running);
        assertTrue(player.released);
        assertEquals(1, yielded);
    }
}
