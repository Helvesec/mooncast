package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.media.Overlay.Hud;

/**
 * What the screen of a video is told to lay over it, from what its sender asks and its
 * player reports: the code of the app, run on a thread the test drives, with a player
 * that notes its orders. When each thing shows is tested with its rules
 * ({@link OverlayRulesTest}); here a word that no longer reaches the screen fails.
 */
public class ScreenOverlayTest {
    private final HandRunThread thread = new HandRunThread();
    private final List<NotingPlayer> players = new ArrayList<>();
    private final List<PlaybackStatus> told = new ArrayList<>();
    private final MediaPresenter presenter = new MediaPresenter(thread, reports -> {
        NotingPlayer made = new NotingPlayer(reports);
        players.add(made);
        return made;
    }, new MediaPresenter.Host() {
        @Override public void openMediaScreen() {}

        @Override public void onViewerLeft() {}
    }, ReceiverLog.NONE, 1920, 1080);
    private final SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
            SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
            (proxy, method, arguments) -> null);

    /** How long a video is first held on "loading" has its own tests: none is held here. */
    @Before public void holdNoVideo() {
        presenter.trial().holdStarts(0);
    }

    private static final class NotingScreen implements MediaPresenter.Screen {
        /** What the screen was last told is laid over the video; null before any word. */
        Overlay overlay;
        /** How many times it was told. */
        int words;
        boolean ended;

        @Override public void onVideo() { overlay = null; }

        @Override public void onVideoSize(int width, int height) {}

        @Override public void onSoundOnly(boolean sound) {}

        @Override public void onOverlay(Overlay shown) {
            overlay = shown;
            words++;
        }

        @Override public void onPhoto(Bitmap photo) {}

        @Override public void onMediaEnded() { ended = true; }
    }

    private NotingPlayer play(String location, double rate) {
        return play(location, rate, Collections.emptyMap());
    }

    private NotingPlayer play(String location, double rate, Map<String, Object> said) {
        presenter.onPlay(new PlaybackRequest(location, 0, 0, rate, said), told::add);
        thread.pass(0);
        return players.get(players.size() - 1);
    }

    private NotingScreen screenUp() {
        NotingScreen screen = new NotingScreen();
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        return screen;
    }

    @Test public void speedIsReachableInBothChoiceArrangements() {
        NotingPlayer player = play("http://192.0.2.1/clip.mp4", 0);
        NotingScreen screen = screenUp();
        player.reports.onLoaded(45_000, 1280, 720);
        player.reports.onNews(PlayerNews.FIRST_PICTURE, "first picture");
        presenter.onViewer(ViewerCommand.SHOW_HUD);
        assertEquals(Hud.FULL, screen.overlay.hud);
        for (boolean onRow : new boolean[] {true, false}) {
            HudFocus focus = new HudFocus();
            focus.seen(screen.overlay);
            focus.choicesOnRow(onRow);
            focus.key(KeyEvent.KEYCODE_DPAD_DOWN);
            int next = onRow ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_DOWN;
            for (int i = 0; i < 3; i++) focus.key(next);
            assertEquals(HudFocus.Control.SPEED, focus.focused());
        }
    }

    @Test public void liveDisplacesTheSpeedFocusAndKeepsTheOtherChoices() {
        NotingPlayer video = play("http://192.0.2.1/clip.mp4", 0);
        NotingScreen screen = screenUp();
        video.reports.onLoaded(45_000, 1280, 720);
        video.reports.onNews(PlayerNews.FIRST_PICTURE, "first picture");
        presenter.onViewer(ViewerCommand.SHOW_HUD);
        HudFocus focus = new HudFocus();
        focus.seen(screen.overlay);
        int down = KeyEvent.KEYCODE_DPAD_DOWN;
        for (int i = 0; i < 4; i++) focus.key(down);
        assertEquals(HudFocus.Control.SPEED, focus.focused());

        NotingPlayer live = play("http://192.0.2.1/live.m3u8", 0);
        live.reports.onLoaded(-1, 1280, 720);
        live.reports.onNews(PlayerNews.FIRST_PICTURE, "first picture");
        presenter.onViewer(ViewerCommand.SHOW_HUD);
        assertEquals(Hud.FULL, screen.overlay.hud);
        focus.seen(screen.overlay);
        assertEquals(HudFocus.Control.SUBTITLES, focus.focused());
        focus.key(down);
        assertEquals(HudFocus.Control.SUBTITLES, focus.focused());
    }

    @Test public void theScreenShowsTheWaitAtOnceUntilTheFirstPictureArrives() {
        NotingPlayer player = play("http://192.0.2.1/clip.mp4", 1);
        NotingScreen screen = screenUp();
        assertTrue(screen.overlay.waiting);
        thread.pass(250);
        assertTrue(screen.overlay.waiting);
        thread.pass(250);
        assertTrue(screen.overlay.waiting);
        thread.pass(4_000);
        assertTrue(screen.overlay.waiting);

        // Preparation starts playback, but only the first displayed picture removes
        // the wait; its report is enough, without another look at the player.
        player.reports.onLoaded(45_000, 1280, 720);
        assertTrue(player.running);
        assertTrue(screen.overlay.waiting);
        player.reports.onNews(PlayerNews.FIRST_PICTURE, "first picture");
        assertFalse(screen.overlay.waiting);
        assertEquals(Hud.MINIMAL, screen.overlay.hud);
        thread.pass(OverlayRules.MINIMAL_MS);
        assertEquals(Hud.HIDDEN, screen.overlay.hud);
    }

    @Test public void aVideoThatLoadsQuicklyStillWaitsForItsFirstPicture() {
        NotingPlayer player = play("http://192.0.2.1/clip.mp4", 1);
        NotingScreen screen = screenUp();
        thread.pass(300);
        player.reports.onLoaded(45_000, 1280, 720);
        thread.pass(10_000);
        assertTrue(screen.overlay.waiting);
        assertEquals(Hud.HIDDEN, screen.overlay.hud);
        player.reports.onNews(PlayerNews.FIRST_PICTURE, "first picture");
        assertFalse(screen.overlay.waiting);
        assertFalse(screen.overlay.hud != Hud.HIDDEN);
        assertFalse(screen.overlay.paused);
    }

    /** A screen takes its time to open: the video has loaded since it was asked for. */
    @Test public void theWaitIsCountedFromTheRequestAndNotFromTheScreen() {
        play("http://192.0.2.1/clip.mp4", 1);
        thread.pass(700);
        NotingScreen screen = screenUp();
        assertTrue(screen.overlay.waiting);
    }

    @Test public void aVideoThatRunsOutOfDataSaysSoAfterHalfASecondAndNoLongerOnceItHasSome() {
        NotingPlayer player = play("http://192.0.2.1/clip.mp4", 1);
        NotingScreen screen = screenUp();
        player.reports.onLoaded(45_000, 1280, 720);
        player.reports.onNews(PlayerNews.FIRST_PICTURE, "first picture");
        thread.pass(5_000);
        player.reports.onNews(PlayerNews.STALLED, "media3 buffers");
        assertFalse(screen.overlay.waiting);
        thread.pass(500);
        assertTrue(screen.overlay.waiting);
        player.reports.onNews(PlayerNews.RESUMED, "media3 has data again");
        assertFalse(screen.overlay.waiting);
    }

    /** A screen is told of a change: a video that plays on is no news to it. */
    @Test public void aVideoThatPlaysTellsItsScreenNothingMore() {
        NotingPlayer player = play("http://192.0.2.1/clip.mp4", 1);
        NotingScreen screen = screenUp();
        player.reports.onLoaded(45_000, 1280, 720);
        player.reports.onNews(PlayerNews.FIRST_PICTURE, "first picture");
        thread.pass(250);
        int words = screen.words;
        thread.pass(900);
        assertEquals(words, screen.words);
    }

    /** A new request on the same screen shows its own wait immediately. */
    @Test public void theNextVideoStartsWithItsWaitOnTheSameScreen() {
        play("http://192.0.2.1/slow.mp4", 1);
        NotingScreen screen = screenUp();
        thread.pass(2_000);
        assertTrue(screen.overlay.waiting);
        play("http://192.0.2.1/clip.mp4", 1);
        assertTrue(screen.overlay.waiting);
        thread.pass(499);
        assertTrue(screen.overlay.waiting);
        thread.pass(1);
        assertTrue(screen.overlay.waiting);
    }

    /** A video that plays: loaded, on screen, some way in, past the HUD of its start. */
    private NotingPlayer playing(NotingScreen[] screen, long positionMs) {
        NotingPlayer player = play("http://192.0.2.1/clip.mp4", 1);
        screen[0] = screenUp();
        player.reports.onLoaded(45_000, 1280, 720);
        player.reports.onNews(PlayerNews.FIRST_PICTURE, "first picture");
        player.positionMs = positionMs;
        thread.pass(OverlayRules.MINIMAL_MS);
        assertFalse(screen[0].overlay.hud != Hud.HIDDEN);
        return player;
    }

    @Test public void theViewerPausesAndTheFullHudSaysWhereTheVideoIsUntilItGoesOn() {
        NotingScreen[] up = new NotingScreen[1];
        NotingPlayer player = playing(up, 7_300);
        NotingScreen screen = up[0];

        presenter.onViewer(ViewerCommand.PLAY_PAUSE);
        assertFalse(player.running);
        assertEquals(Hud.FULL, screen.overlay.hud);
        assertTrue(screen.overlay.paused);
        assertEquals("00:07", screen.overlay.played);
        assertEquals("00:45", screen.overlay.length);
        thread.pass(60_000);
        assertTrue("a pause has no end of its own", screen.overlay.hud != Hud.HIDDEN);

        presenter.onViewer(ViewerCommand.PLAY_PAUSE);
        assertTrue(player.running);
        assertEquals(Hud.FULL, screen.overlay.hud);
        assertFalse(screen.overlay.paused);
        thread.pass(OverlayRules.FULL_LINGERS_MS - 250);
        assertEquals(Hud.FULL, screen.overlay.hud);
        thread.pass(250);
        assertEquals(Hud.HIDDEN, screen.overlay.hud);
    }

    /**
     * Pause and going on, from the sender: the same full HUD as from the remote, once the
     * pause lasted half a second. An iPhone pauses the video of X 8 to 20 ms before it takes
     * it back, and the full HUD rose for nothing each time (trial of 20 November 2026).
     */
    @Test public void aPauseAskedByTheSenderShowsTheSameHud() {
        NotingScreen[] up = new NotingScreen[1];
        playing(up, 12_000);
        presenter.onRate(0);
        thread.pass(0);
        assertEquals(Hud.HIDDEN, up[0].overlay.hud);
        assertTrue(up[0].overlay.paused);
        thread.pass(750);
        assertEquals(Hud.FULL, up[0].overlay.hud);
        assertTrue(up[0].overlay.paused);
        assertEquals("00:12", up[0].overlay.played);
        thread.pass(60_000);
        assertEquals(Hud.FULL, up[0].overlay.hud);
        presenter.onRate(1);
        thread.pass(0);
        assertFalse(up[0].overlay.paused);
        assertEquals(Hud.FULL, up[0].overlay.hud);
        thread.pass(OverlayRules.FULL_LINGERS_MS - 250);
        assertEquals(Hud.FULL, up[0].overlay.hud);
        thread.pass(250);
        assertEquals(Hud.HIDDEN, up[0].overlay.hud);
    }

    /**
     * The minimal HUD is up with the place moved to at once, not at the next look at the
     * player, for a move of the sender as for a jump of the remote.
     */
    @Test public void aMoveAskedByTheSenderShowsTheMinimalHudWithThePlaceMovedTo() {
        NotingScreen[] up = new NotingScreen[1];
        NotingPlayer player = playing(up, 5_000);
        presenter.onSeek(30);
        thread.pass(0);
        assertEquals(30_000, player.positionMs);
        assertEquals(Hud.MINIMAL, up[0].overlay.hud);
        assertFalse(up[0].overlay.paused);
        assertEquals("00:30", up[0].overlay.played);
        assertEquals(666, up[0].overlay.thousandths);
        thread.pass(OverlayRules.MINIMAL_MS - 250);
        assertEquals(Hud.MINIMAL, up[0].overlay.hud);
        thread.pass(250);
        assertEquals(Hud.HIDDEN, up[0].overlay.hud);
    }

    /**
     * A move to what is not loaded. The player says that the video waits half a second
     * after the move, never at once: the bar must not go while the video waits, though
     * its time ran out meanwhile. Once the video plays again it has what it had left when
     * the wait was said: its 2 s less that half second.
     */
    @Test public void aMoveThatWaitsForDataKeepsItsBarUntilTheVideoPlaysAgain() {
        NotingScreen[] up = new NotingScreen[1];
        NotingPlayer player = playing(up, 5_000);
        presenter.onSeek(30);
        thread.pass(PlayerCourse.MOVE_IN_SILENCE_MS);
        player.reports.onNews(PlayerNews.STALLED, "media3 buffers");
        thread.pass(6_000);
        assertTrue(up[0].overlay.waiting);
        assertEquals("the HUD is still up while the video waits",
                Hud.MINIMAL, up[0].overlay.hud);
        player.reports.onNews(PlayerNews.RESUMED, "media3 has data again");
        assertFalse(up[0].overlay.waiting);
        assertEquals("and when it plays again", Hud.MINIMAL, up[0].overlay.hud);
        thread.pass(OverlayRules.MINIMAL_MS - PlayerCourse.MOVE_IN_SILENCE_MS - 250);
        assertEquals(Hud.MINIMAL, up[0].overlay.hud);
        thread.pass(250);
        assertEquals(Hud.HIDDEN, up[0].overlay.hud);
    }

    /**
     * Where a video starts is no move: it has shown nothing yet to move from. It shows
     * the HUD of a start once it plays there, and only then.
     */
    @Test public void aPlaceAskedForWhileTheVideoLoadsShowsNoHudUntilTheVideoStarts() {
        NotingPlayer player = play("http://192.0.2.1/clip.mp4", 1);
        NotingScreen screen = screenUp();
        presenter.onSeek(20);
        thread.pass(0);
        assertFalse(screen.overlay.hud != Hud.HIDDEN);
        player.reports.onLoaded(45_000, 1280, 720);
        assertFalse("on its way to where it starts", screen.overlay.hud != Hud.HIDDEN);
        thread.pass(250);
        player.reports.onMoved();
        assertTrue(player.running);
        assertEquals(Hud.HIDDEN, screen.overlay.hud);
        player.reports.onNews(PlayerNews.FIRST_PICTURE, "first picture");
        assertEquals(Hud.MINIMAL, screen.overlay.hud);
        thread.pass(OverlayRules.MINIMAL_MS);
        assertEquals(Hud.HIDDEN, screen.overlay.hud);
    }

    @Test public void aVideoAskedForPausedShowsItsBarOnceItsFirstPictureArrives() {
        NotingPlayer player = play("http://192.0.2.1/clip.mp4", 0);
        NotingScreen screen = screenUp();
        assertFalse(screen.overlay.hud != Hud.HIDDEN);
        player.reports.onLoaded(45_000, 1280, 720);
        player.reports.onNews(PlayerNews.FIRST_PICTURE, "first picture");
        assertFalse(player.running);
        thread.pass(750);
        assertEquals(Hud.FULL, screen.overlay.hud);
        assertTrue(screen.overlay.paused);
        assertEquals("00:00", screen.overlay.played);
    }

    @Test public void aStreamWithoutEndIsShownAsOne() {
        NotingPlayer player = play("http://192.0.2.1/live/now.m3u8", 1);
        NotingScreen screen = screenUp();
        player.reports.onLoaded(0, 1280, 720);
        player.reports.onNews(PlayerNews.FIRST_PICTURE, "first picture");
        player.positionMs = 125_000;
        presenter.onViewer(ViewerCommand.PLAY_PAUSE);
        assertTrue(screen.overlay.hud != Hud.HIDDEN);
        assertTrue(screen.overlay.live());
        assertEquals("02:05", screen.overlay.played);
    }

    /** A screen that opens on a video already paused is told so as it comes up. */
    @Test public void aScreenThatOpensOnAPausedVideoShowsItsBarAtOnce() {
        NotingScreen[] up = new NotingScreen[1];
        playing(up, 7_000);
        presenter.onViewer(ViewerCommand.PLAY_PAUSE);
        presenter.detach(up[0], false);
        NotingScreen second = screenUp();
        assertTrue(second.overlay.hud != Hud.HIDDEN);
        assertTrue(second.overlay.paused);
    }

    /** The bar reads the title the media carries, once its player has read it. */
    @Test public void theBarReadsTheTitleTheMediaCarries() {
        NotingScreen[] up = new NotingScreen[1];
        NotingPlayer player = playing(up, 7_000);
        presenter.onViewer(ViewerCommand.PLAY_PAUSE);
        assertEquals(null, up[0].overlay.title);
        player.reports.onTitle("Big Buck Bunny");
        assertEquals("Big Buck Bunny", up[0].overlay.title);
        // The next video has its own, or none: never the one before.
        NotingPlayer next = play("http://192.0.2.1/other.mp4?token=s3cr3t", 0);
        next.reports.onLoaded(45_000, 1280, 720);
        next.reports.onNews(PlayerNews.FIRST_PICTURE, "first picture");
        // Asked for paused: its full HUD once the pause lasted half a second.
        thread.pass(750);
        assertTrue(up[0].overlay.hud != Hud.HIDDEN);
        assertEquals(null, up[0].overlay.title);
    }

    /**
     * The HUD says the tracks the player tells it plays, once it told them; the next video
     * says its own, or nothing: never those of the one before.
     */
    @Test public void theHudReadsTheTracksThePlayerSaysItPlays() {
        NotingScreen[] up = new NotingScreen[1];
        NotingPlayer player = playing(up, 7_000);
        presenter.onViewer(ViewerCommand.PLAY_PAUSE);
        assertEquals(HudTracks.UNKNOWN, up[0].overlay.tracks);
        HudTracks played = HudTracks.UNKNOWN.withSound(new SoundTrack("fr", "Français", true))
                .withoutCaptions();
        player.reports.onTracks(played);
        assertEquals(played, up[0].overlay.tracks);
        NotingPlayer next = play("http://192.0.2.1/other.mp4?token=s3cr3t", 0);
        next.reports.onLoaded(45_000, 1280, 720);
        next.reports.onNews(PlayerNews.FIRST_PICTURE, "first picture");
        assertEquals(HudTracks.UNKNOWN, up[0].overlay.tracks);
    }

    /**
     * A sound handed over by its address, as an iPhone hands over the sound of a page:
     * its screen said "Playing audio" and nothing of what, nor of how far.
     */
    @Test public void aSoundSaysItsTitleAndHowFarItIsForAsLongAsItPlays() {
        NotingPlayer player = play("http://192.0.2.1/song.mp3", 1);
        NotingScreen screen = screenUp();
        assertFalse("nobody knows yet that it is a sound", screen.overlay.sound);
        player.reports.onLoaded(200_000, 0, 0);
        player.reports.onTitle("Sinnerman");
        assertTrue(screen.overlay.sound);
        assertEquals(Hud.FULL, screen.overlay.hud);
        assertEquals("Sinnerman", screen.overlay.title);
        assertEquals("0:00", screen.overlay.played);
        assertEquals("3:20", screen.overlay.length);

        player.positionMs = 90_000;
        thread.pass(250);
        assertEquals("1:30", screen.overlay.played);
        assertEquals(450, screen.overlay.thousandths);
        thread.pass(60_000);
        assertTrue("no picture is hidden: the bar stays", screen.overlay.hud != Hud.HIDDEN);

        presenter.onViewer(ViewerCommand.PLAY_PAUSE);
        assertTrue(screen.overlay.paused);
        assertTrue(screen.overlay.sound);
    }

    /**
     * A video left paused: after five minutes its screen is told to let the device
     * sleep, and to keep it awake again the moment the video goes on. The video stays
     * as it is all that time, paused for its sender.
     */
    @Test public void aVideoLeftPausedLetsTheDeviceSleepAndKeepsItAwakeAgainWhenItGoesOn() {
        NotingPlayer player = play("http://192.0.2.1/clip.mp4", 1);
        NotingScreen screen = screenUp();
        player.reports.onLoaded(45_000, 1280, 720);
        player.reports.onNews(PlayerNews.FIRST_PICTURE, "first picture");
        thread.pass(60 * 60_000);
        assertTrue("an hour of a video that plays", screen.overlay.awake);

        presenter.onRate(0);
        thread.pass(0);
        assertTrue(screen.overlay.awake);
        thread.pass(Wakefulness.PAUSED_MS - 250);
        assertTrue(screen.overlay.awake);
        thread.pass(250);
        assertFalse(screen.overlay.awake);
        thread.pass(3 * 60 * 60_000);
        assertFalse(screen.overlay.awake);
        assertFalse(player.released);
        assertFalse(screen.ended);
        assertTrue(presenter.showing());
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.PLAYING,
                PlaybackStatus.PAUSED), told);

        presenter.onRate(1);
        thread.pass(0);
        assertTrue(player.running);
        assertTrue(screen.overlay.awake);
    }

    /** The key of the remote pauses as the sender does: the same five minutes. */
    @Test public void aPauseOfTheViewerLetsTheDeviceSleepTheSameWayAndATrialMayShortenIt() {
        presenter.trial().awakeWhilePaused(20_000);
        NotingPlayer player = play("http://192.0.2.1/clip.mp4", 1);
        NotingScreen screen = screenUp();
        player.reports.onLoaded(45_000, 1280, 720);
        player.reports.onNews(PlayerNews.FIRST_PICTURE, "first picture");
        thread.pass(5_000);
        presenter.onViewer(ViewerCommand.PLAY_PAUSE);
        thread.pass(19_750);
        assertTrue(screen.overlay.awake);
        thread.pass(250);
        assertFalse(screen.overlay.awake);
        presenter.onViewer(ViewerCommand.PLAY_PAUSE);
        assertTrue(screen.overlay.awake);
    }

    /** A video kept through a loss of its network: its screen says what it waits for. */
    @Test public void theScreenSaysThatAVideoWaitsForItsNetworkUntilItGoesOnOrFails() {
        NotingPlayer player = play("http://192.0.2.1/clip.mp4", 1);
        NotingScreen screen = screenUp();
        player.reports.onLoaded(45_000, 1280, 720);
        player.reports.onNews(PlayerNews.FIRST_PICTURE, "first picture");
        thread.pass(12_000);
        assertFalse(screen.overlay.network);

        player.reports.onError(FailureCause.UNREACHABLE, "media3 error 2001");
        assertTrue("said the moment the player gave up", screen.overlay.network);
        thread.pass(500);
        assertTrue(screen.overlay.waiting);
        assertTrue(screen.overlay.network);
        thread.pass(20_000);
        assertTrue(screen.overlay.network);

        player.reports.onNews(PlayerNews.RESUMED, "media3 has data again");
        assertFalse(screen.overlay.network);
        assertFalse(screen.overlay.waiting);
        assertFalse(screen.overlay.hud != Hud.HIDDEN);

        // A failure that is not waited out says nothing of a network.
        player.reports.onNews(PlayerNews.STALLED, "media3 buffers");
        thread.pass(500);
        assertTrue(screen.overlay.waiting);
        assertFalse(screen.overlay.network);
    }

    /**
     * A sound a web page hands over is held on "loading" like its videos: its screen says
     * nothing of a sound yet.
     */
    @Test public void aSoundThatIsStillHeldIsNotSaidToPlay() {
        presenter.trial().holdStarts(StartHold.BY_RULE);
        NotingPlayer player = play("http://192.0.2.1/song.mp3", 1,
                Map.of("clientBundleID", "com.apple.WebKit.GPU"));
        NotingScreen screen = screenUp();
        player.reports.onLoaded(200_000, 0, 0);
        assertFalse(screen.overlay.sound);
        assertFalse(screen.overlay.hud != Hud.HIDDEN);
        thread.pass(StartHold.RULE_MS);
        assertTrue(player.running);
        assertTrue(screen.overlay.sound);
        assertTrue(screen.overlay.hud != Hud.HIDDEN);
    }
}
