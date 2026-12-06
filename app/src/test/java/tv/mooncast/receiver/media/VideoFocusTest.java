package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.view.SurfaceHolder;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.music.SoundFocus;

/**
 * The audio focus of a video played from its address: the code of the app from the
 * request of a sender and from the news of the focus to the player and to what the
 * sender is told, run on a thread the test drives, with a player and a focus that note
 * what they are told. Who may go on after a pause is also {@link PlayerProgressTest}.
 */
public class VideoFocusTest implements SoundFocus.Platform {
    private final HandRunThread thread = new HandRunThread();
    private final List<NotingPlayer> players = new ArrayList<>();
    private final List<PlaybackStatus> told = new ArrayList<>();
    /** "request" and "abandon", in the order the focus was asked for and given back. */
    private final List<String> focus = new ArrayList<>();
    private boolean granted = true;
    private int yielded;
    private int screensEnded;
    private final MediaPresenter presenter = new MediaPresenter(thread, reports -> {
        NotingPlayer made = new NotingPlayer(reports);
        players.add(made);
        return made;
    }, new MediaPresenter.Host() {
        @Override public void openMediaScreen() {}

        @Override public void onViewerLeft() {}

        @Override public void onPlaybackTaken() { yielded++; }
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

        @Override public void onMediaEnded() { screensEnded++; }
    };
    /** Where the news of the focus go, as the platform gives them. */
    private Presence presence;

    @Override public boolean request() {
        focus.add("request");
        return granted;
    }

    @Override public void abandon() { focus.add("abandon"); }

    @Before public void aFocusThatNotesAndNoHeldStart() {
        presence = presenter.presentOn(new Presence.Session() {
            @Override public void open(SessionFacts initial) {}

            @Override public void say(SessionFacts facts) {}

            @Override public void close() {}
        }, this);
        presenter.trial().holdStarts(0);
    }

    private NotingPlayer ask(String location, double rate) {
        presenter.onPlay(new PlaybackRequest(location, 0, 0, rate, Collections.emptyMap()),
                told::add);
        thread.pass(0);
        return players.get(players.size() - 1);
    }

    /** A video of 45 s that plays on its screen. */
    private NotingPlayer playing() {
        NotingPlayer player = ask("http://192.0.2.1/clip.mp4", 1);
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        player.reports.onLoaded(45_000, 1280, 720);
        assertTrue(player.running);
        told.clear();
        return player;
    }

    @Test public void theFocusIsAskedForWithTheVideoAndGivenBackWhenItEnds() {
        NotingPlayer player = ask("http://192.0.2.1/clip.mp4", 1);
        assertEquals(Arrays.asList("request"), focus);
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        player.reports.onLoaded(45_000, 1280, 720);
        thread.pass(20_000);
        presenter.onViewer(ViewerCommand.PAUSE);
        presenter.onViewer(ViewerCommand.PLAY);
        assertEquals("held from the request to the end, pauses included",
                Arrays.asList("request"), focus);
        player.reports.onEnd();
        assertEquals(Arrays.asList("request", "abandon"), focus);
    }

    @Test public void theFocusIsGivenBackWhenTheVideoFailsIsStoppedOrIsLeft() {
        playing().reports.onError(FailureCause.REFUSED, "its link has expired");
        assertEquals(Arrays.asList("request", "abandon"), focus);

        focus.clear();
        playing();
        presenter.onStop();
        thread.pass(0);
        assertEquals(Arrays.asList("request", "abandon"), focus);

        focus.clear();
        playing();
        presenter.detach(screen, true);
        assertEquals(Arrays.asList("request", "abandon"), focus);

        focus.clear();
        playing();
        presenter.shutdown();
        assertEquals(Arrays.asList("request", "abandon"), focus);
    }

    @Test public void anotherAppThatTakesTheFocusForAMomentPausesTheVideoUntilItIsBack() {
        NotingPlayer player = playing();
        presence.onLostForAMoment();
        assertFalse(player.running);
        assertEquals(Arrays.asList(PlaybackStatus.PAUSED), told);
        thread.pass(8_000);
        assertFalse(player.running);

        presence.onRegained();
        assertTrue(player.running);
        assertEquals(Arrays.asList(PlaybackStatus.PAUSED, PlaybackStatus.PLAYING), told);
        assertEquals("the focus was never given back meanwhile",
                Arrays.asList("request"), focus);
    }

    @Test public void repeatedTemporaryLossesDuringPreparationResumeOnlyOnRegain() {
        NotingPlayer player = ask("https://cdn.example/clip.mp4", 1);
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        presence.onLostForAMoment();
        presence.onLostForAMoment();
        player.reports.onLoaded(45_000, 1280, 720);
        assertFalse(player.running);
        assertEquals(0, yielded);
        presence.onRegained();
        assertTrue(player.running);
        assertEquals(0, yielded);
        assertEquals(Arrays.asList("request"), focus);
    }

    @Test public void aPermanentLossAfterATemporaryOneEndsInsteadOfKeepingAPause() {
        NotingPlayer player = playing();
        presence.onLostForAMoment();
        assertFalse(player.running);
        presence.onLost();
        assertTrue(player.released);
        assertEquals(1, yielded);
        assertEquals(1, screensEnded);
        presence.onRegained();
        assertFalse(player.running);
        assertFalse(presenter.showing());
    }

    @Test public void anotherAppThatTakesTheFocusForGoodEndsTheVideoAndItsScreen() {
        NotingPlayer player = playing();
        presence.onLost();
        assertFalse(player.running);
        assertTrue(player.released);
        assertEquals(1, yielded);
        assertEquals(1, screensEnded);
        assertFalse(presenter.showing());
        assertFalse(presenter.attach(screen));
        assertFalse("a permanent loss is no longer reported as a resumable pause",
                told.contains(PlaybackStatus.PAUSED));
        presence.onRegained();
        presence.onLost();
        thread.pass(60_000);
        assertFalse(player.running);
        assertEquals("late focus news cannot yield twice", 1, yielded);
    }

    @Test public void aYieldedVideoNeedsANewPlayRequestToStartAgain() {
        NotingPlayer player = playing();
        presence.onLost();
        presenter.onViewer(ViewerCommand.PLAY_PAUSE);
        presenter.onRate(1);
        presence.onRegained();
        thread.pass(0);
        assertFalse(player.running);
        assertTrue(player.released);
        assertEquals(Arrays.asList("request"), focus);
        assertEquals(1, players.size());

        NotingPlayer next = playing();
        assertTrue(next.running);
        assertEquals(Arrays.asList("request", "request"), focus);
        assertEquals(1, yielded);
        next.reports.onEnd();
        assertEquals(Arrays.asList("request", "request", "abandon"), focus);
    }

    @Test public void aFocusTakenForGoodIsNotGivenBackAtTheEnd() {
        NotingPlayer player = playing();
        presence.onLost();
        presenter.onStop();
        thread.pass(0);
        assertTrue(player.released);
        assertEquals(Arrays.asList("request"), focus);
    }

    @Test public void theViewerWhoPausedDuringTheMomentKeepsTheVideoPaused() {
        NotingPlayer player = playing();
        presence.onLostForAMoment();
        presenter.onViewer(ViewerCommand.PAUSE);
        presence.onRegained();
        assertFalse(player.running);
        assertEquals(Arrays.asList(PlaybackStatus.PAUSED), told);
    }

    @Test public void aVideoThatWasPausedAlreadyDoesNotStartWhenTheFocusIsBack() {
        NotingPlayer player = playing();
        presenter.onRate(0);
        thread.pass(0);
        presence.onLostForAMoment();
        presence.onRegained();
        assertFalse(player.running);
        assertEquals(Arrays.asList(PlaybackStatus.PAUSED), told);
    }

    @Test public void anInitiallyRefusedVideoStartsSilentAndCanRetryOnResume() {
        granted = false;
        NotingPlayer player = ask("http://192.0.2.1/clip.mp4", 1);
        assertEquals("the player loads at zero gain", 0f, player.volume, 0f);
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        player.reports.onLoaded(45_000, 1280, 720);
        assertTrue(player.running);
        assertEquals(0f, player.volume, 0f);
        // Asked with the request, and once more as the video started to play.
        assertEquals(Arrays.asList("request", "request"), focus);
        thread.pass(30_000);
        assertEquals(2, focus.size());

        granted = true;
        presenter.onViewer(ViewerCommand.PAUSE);
        presenter.onViewer(ViewerCommand.PLAY);
        assertEquals(Arrays.asList("request", "request", "request"), focus);
        assertEquals(1f, player.volume, 0f);
        player.reports.onEnd();
        assertEquals(Arrays.asList("request", "request", "request", "abandon"), focus);
    }

    /** The news of the focus after the video is gone find nothing to pause or start. */
    @Test public void newsOfTheFocusAfterTheVideoIsGoneChangeNothing() {
        NotingPlayer player = playing();
        player.reports.onEnd();
        told.clear();
        presence.onLostForAMoment();
        presence.onRegained();
        presence.onLost();
        assertTrue(told.isEmpty());
        assertEquals(Arrays.asList("request", "abandon"), focus);
    }

    /** A video replaces another: the focus changes hands within the receiver. */
    @Test public void aVideoThatReplacesAnotherHasTheFocusInItsTurn() {
        playing();
        playing();
        assertEquals(Arrays.asList("request", "abandon", "request"), focus);
    }
}
