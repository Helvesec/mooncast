package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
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
import tv.mooncast.receiver.airplay.PlaybackState;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.music.MusicHost;
import tv.mooncast.receiver.music.NowPlaying;

/**
 * What becomes of a video that cannot be played, from what its player reports: its screen
 * closes at once, and its host is told why, for the card that says it over what the screen
 * covered; what is shown next takes that card away. The code of the app, run on a thread
 * the test drives, with a player that notes its orders. How long the card stays has its own
 * test ({@code FailureBoardTest}), and which cause an error is too ({@link FailuresTest}).
 */
public class FailureNoticeTest {
    private final HandRunThread thread = new HandRunThread();
    private final List<NotingPlayer> players = new ArrayList<>();
    private final List<PlaybackStatus> told = new ArrayList<>();
    private int screensAsked;
    private int viewerLeft;
    /** What the card was told, in order: the cause it says, or "over". */
    private final List<Object> card = new ArrayList<>();
    private final MediaPresenter presenter = new MediaPresenter(thread, reports -> {
        NotingPlayer made = new NotingPlayer(reports);
        players.add(made);
        return made;
    }, new MediaPresenter.Host() {
        @Override public void openMediaScreen() { screensAsked++; }

        @Override public void onViewerLeft() { viewerLeft++; }

        @Override public void sayFailure(FailureCause cause) { card.add(cause); }

        @Override public void endFailure() { card.add("over"); }
    }, ReceiverLog.NONE, 1920, 1080);
    private final SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
            SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
            (proxy, method, arguments) -> null);

    @Before public void holdNoVideo() {
        presenter.trial().holdStarts(0);
    }

    private static final class NotingScreen implements MediaPresenter.Screen {
        /** What the screen shows: "video" or "photo". */
        final List<Object> shown = new ArrayList<>();
        boolean ended;

        @Override public void onVideo() { shown.add("video"); }

        @Override public void onVideoSize(int width, int height) {}

        @Override public void onSoundOnly(boolean sound) {}

        @Override public void onOverlay(Overlay laid) {}

        @Override public void onPhoto(Bitmap photo) { shown.add("photo"); }

        @Override public void onMediaEnded() { ended = true; }
    }

    private NotingPlayer play(String location) {
        presenter.onPlay(new PlaybackRequest(location, 0, 0, 1, Collections.emptyMap()),
                told::add);
        thread.pass(0);
        return players.get(players.size() - 1);
    }

    private NotingScreen screenUp() {
        NotingScreen screen = new NotingScreen();
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        return screen;
    }

    @Test public void theScreenClosesAtOnceAndTheCardSaysWhy() {
        NotingPlayer player = play("https://cdn.example/v/expired.mp4?token=s3cr3t");
        NotingScreen screen = screenUp();
        thread.pass(900);
        player.reports.onError(FailureCause.REFUSED, "media3 error 2004 "
                + "(ERROR_CODE_IO_BAD_HTTP_STATUS): InvalidResponseCodeException Response "
                + "code: 403");

        // Its sender is told at once, as it always was, and reads a video that is gone.
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.FAILED), told);
        assertTrue(player.released);
        assertSame(PlaybackState.NOT_READY, presenter.playbackState());
        // Its screen closes, and lets what it covered be seen under the card.
        assertTrue(screen.ended);
        assertFalse(presenter.showing());
        assertEquals(Collections.singletonList(FailureCause.REFUSED), card);
        assertEquals("nobody left: the video was over already", 0, viewerLeft);
        // The presenter keeps no time of its own for the card.
        thread.pass(60_000);
        assertEquals(Collections.singletonList(FailureCause.REFUSED), card);
    }

    /** A video is refused in 35 ms to 2 s; its screen takes about as long to open. */
    @Test public void aVideoThatFailsBeforeItsScreenOpensIsSaidOnTheCard() {
        NotingPlayer player = play("http://192.0.2.1/sound.aiff");
        assertEquals(1, screensAsked);
        thread.pass(170);
        player.reports.onError(FailureCause.UNSUPPORTED, "media3 error 3002");
        assertEquals(Collections.singletonList(FailureCause.UNSUPPORTED), card);
        assertEquals("no screen is asked for the words", 1, screensAsked);
        assertFalse(presenter.showing());

        thread.pass(600);
        assertFalse("the screen on its way has nothing to show",
                presenter.attach(new NotingScreen()));
    }

    @Test public void theNextVideoTakesTheCardAwayAtOnce() {
        NotingPlayer first = play("http://192.0.2.1/gone.mp4");
        NotingScreen screen = screenUp();
        first.reports.onError(FailureCause.NOT_FOUND, "media3 error 2004");
        thread.pass(1_000);

        NotingPlayer second = play("http://192.0.2.1/clip.mp4");
        assertEquals(Arrays.asList(FailureCause.NOT_FOUND, "over"), card);
        assertEquals("the next video has a screen of its own", 2, screensAsked);
        NotingScreen next = screenUp();
        assertEquals(Collections.singletonList("video"), screen.shown);
        assertEquals(Collections.singletonList("video"), next.shown);
        second.reports.onLoaded(45_000, 1280, 720);
        assertTrue(second.running);
        thread.pass(60_000);
        assertFalse(next.ended);
        assertTrue(second.running);
    }

    /** One video after another that fails: each has its card, the first taken away. A photo
     * takes it away too ({@link PhotoScreenTest}). */
    @Test public void aSecondFailureIsSaidOnItsOwnCard() {
        NotingPlayer first = play("http://192.0.2.1/gone.mp4");
        screenUp();
        first.reports.onError(FailureCause.NOT_FOUND, "media3 error 2004");
        NotingPlayer second = play("http://192.0.2.1/locked/sample.m3u8");
        second.reports.onError(FailureCause.PROTECTED, "media3 error 3004");
        assertEquals(Arrays.asList(FailureCause.NOT_FOUND, "over", FailureCause.PROTECTED),
                card);
    }

    /**
     * A stop its sender asked for as the video failed: the sender wants the screen back,
     * and has it. (The receiver core passes no stop on for a video it knows is over.)
     */
    @Test public void aStopThatWasOnItsWayTakesTheCardAway() {
        NotingPlayer player = play("http://192.0.2.1/gone.mp4");
        screenUp();
        player.reports.onError(FailureCause.NOT_FOUND, "media3 error 2004");
        presenter.onStop();
        thread.pass(0);
        assertEquals(Arrays.asList(FailureCause.NOT_FOUND, "over"), card);
        assertFalse(presenter.showing());
    }

    /** A card that is not said is not taken away: the host hears only of its own. */
    @Test public void nothingIsTakenAwayWhenNothingWasSaid() {
        NotingPlayer player = play("http://192.0.2.1/clip.mp4");
        screenUp();
        player.reports.onLoaded(45_000, 1280, 720);
        play("http://192.0.2.1/next.mp4");
        presenter.onStop();
        thread.pass(0);
        assertEquals(Collections.emptyList(), card);
    }

    /**
     * A session that only plays sound asks once, a second after its sound opened,
     * whether the screen is taken, and goes without a screen of its own for as long as
     * it lasts when it is. A video that failed holds it no longer: music that begins under
     * its card has its own screen.
     */
    @Test public void aVideoThatFailedKeepsTheScreenFromNoMusic() {
        assertFalse(presenter.holdsScreen());
        NotingPlayer player = play("http://192.0.2.1/gone.mp4");
        screenUp();
        assertTrue("a video holds the screen from its first moment", presenter.holdsScreen());
        player.reports.onError(FailureCause.NOT_FOUND, "media3 error 2004");
        assertFalse("its card does not", presenter.holdsScreen());

        play("http://192.0.2.1/clip.mp4");
        assertTrue("the video that follows does again", presenter.holdsScreen());
    }

    /**
     * The music asks what shows the videos itself: the service that makes the two only
     * hands one to the other, and has no answer of its own to give in between. Music
     * that begins under a video leaves it the screen; music that begins under the card of
     * a video that failed opens its own.
     */
    @Test public void musicAsksWhatShowsTheVideosWhetherTheScreenIsHeld() {
        List<Runnable> later = new ArrayList<>();
        int[] opened = {0};
        NowPlaying<String> music = new NowPlaying<>(new MusicHost() {
            @Override public void openMusicScreen() { opened[0]++; }

            @Override public void later(Runnable task, long delayMs) { later.add(task); }

            @Override public void onViewerSilenced(boolean silenced) {}
        }, presenter);
        NotingPlayer player = play("http://192.0.2.1/gone.mp4");
        screenUp();
        music.onSessionOpened("Phone");
        music.onSoundOpened();
        later.remove(0).run();
        assertEquals("the video keeps the screen", 0, opened[0]);

        player.reports.onError(FailureCause.NOT_FOUND, "media3 error 2004");
        music.onSessionOpened("Phone");
        music.onSoundOpened();
        later.remove(0).run();
        assertEquals("its card does not", 1, opened[0]);
    }

    /**
     * A video that ends, and one its sender stops, close their screen without a word: the one
     * that ended once its screen was kept for what its sender hands over next (KeptScreen).
     */
    @Test public void aVideoThatEndsOrIsStoppedSaysNothing() {
        NotingPlayer player = play("http://192.0.2.1/clip.mp4");
        NotingScreen screen = screenUp();
        player.reports.onLoaded(45_000, 1280, 720);
        player.reports.onEnd();
        assertEquals(Collections.singletonList("video"), screen.shown);
        assertFalse("kept for what follows", screen.ended);
        thread.pass(KeptScreen.KEPT_MS);
        assertTrue(screen.ended);

        play("http://192.0.2.1/clip.mp4");
        NotingScreen second = screenUp();
        presenter.onStop();
        thread.pass(0);
        assertTrue(second.ended);
        assertEquals(Collections.emptyList(), card);
    }

    @Test public void aVideoThatNeverLoadsIsSaidUnreachable() {
        play("http://192.0.2.1:9/silent.mp4");
        NotingScreen screen = screenUp();
        thread.pass(30_000);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.FAILED), told);
        assertEquals(Collections.singletonList(FailureCause.UNREACHABLE), card);
        assertTrue(screen.ended);
    }

    /** Pictures or a sound that no decoder takes: the format is what this device lacks. */
    @Test public void aVideoGivenUpForATrackNoDecoderTakesIsSaidUnsupported() {
        NotingPlayer player = play("http://192.0.2.1/ac3.mp4");
        screenUp();
        player.reports.onLoaded(45_000, 1280, 720);
        player.reports.onNews(PlayerNews.NO_SOUND, "media3 plays none of its sound, audio/ac3");
        assertEquals(Collections.singletonList(FailureCause.UNSUPPORTED), card);
    }
}
