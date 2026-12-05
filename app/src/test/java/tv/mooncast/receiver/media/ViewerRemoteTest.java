package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.view.KeyEvent;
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
import tv.mooncast.receiver.media.Overlay.Hud;

/**
 * What the remote of the receiver does to a video played from its address: the code of
 * the app from the order of a key to the player, to the HUD on the screen and to what
 * the sender is told and reads, run on a thread the test drives with a player that notes
 * its orders. Which key gives which order is {@link ViewerKeysTest}; where a jump goes
 * at each edge is {@link JumpsTest}; when the HUD shows is {@link OverlayRulesTest}.
 */
public class ViewerRemoteTest {
    private final HandRunThread thread = new HandRunThread();
    private final List<NotingPlayer> players = new ArrayList<>();
    private final List<PlaybackStatus> told = new ArrayList<>();
    private int viewerLeft;
    private final MediaPresenter presenter = new MediaPresenter(thread, reports -> {
        NotingPlayer made = new NotingPlayer(reports);
        players.add(made);
        return made;
    }, new MediaPresenter.Host() {
        @Override public void openMediaScreen() {}

        @Override public void onViewerLeft() { viewerLeft++; }
    }, ReceiverLog.NONE, 1920, 1080);
    private final SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
            SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
            (proxy, method, arguments) -> null);
    private final NotingScreen screen = new NotingScreen();

    /** How long a video is first held on "loading" has its own tests: none is held here. */
    @Before public void holdNoVideo() {
        presenter.trial().holdStarts(0);
    }

    /** The keys and the focus of the HUD, as the screen of the video serves them. */
    private final HudRemote remote = new HudRemote();

    private final class NotingScreen implements MediaPresenter.Screen {
        Overlay overlay;
        boolean ended;

        @Override public void onVideo() {
            overlay = null;
            remote.video();
        }

        @Override public void onVideoSize(int width, int height) {}

        @Override public void onSoundOnly(boolean sound) {}

        @Override public void onOverlay(Overlay shown) {
            overlay = shown;
            remote.seen(shown);
        }

        @Override public void onPhoto(Bitmap photo) {}

        @Override public void onMediaEnded() { ended = true; }
    }

    /**
     * A video of {@code lengthMs} that plays on its screen, {@code atMs} in, past the
     * minimal HUD it starts with.
     */
    private NotingPlayer playing(String location, long lengthMs, long atMs) {
        presenter.onPlay(new PlaybackRequest(location, 0, 0, 1, Collections.emptyMap()),
                told::add);
        thread.pass(0);
        NotingPlayer player = players.get(players.size() - 1);
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        player.latestMs = lengthMs;
        player.reports.onLoaded(lengthMs, 1280, 720);
        player.reports.onNews(PlayerNews.FIRST_PICTURE, "first picture");
        player.positionMs = atMs;
        thread.pass(250);
        assertEquals(Hud.MINIMAL, screen.overlay.hud);
        thread.pass(OverlayRules.MINIMAL_MS);
        assertEquals(Hud.HIDDEN, screen.overlay.hud);
        assertFalse(screen.overlay.hud != Hud.HIDDEN);
        told.clear();
        return player;
    }

    private NotingPlayer film(long atMs) {
        return playing("http://192.0.2.1/film.mp4", 5_400_000, atMs);
    }

    @Test public void rightJumpsTenSecondsOnAndTheMinimalHudSaysWhereTo() {
        NotingPlayer player = film(65_000);
        presenter.onViewer(ViewerCommand.FORWARD);
        assertEquals(Arrays.asList(75_000L), player.moves);
        assertTrue(player.running);
        assertEquals(Hud.MINIMAL, screen.overlay.hud);
        assertFalse(screen.overlay.paused);
        assertEquals("01:15", screen.overlay.played);
        // A jump is no change of what the video does: its sender is told nothing, and
        // reads the place jumped to at its next reading, without waiting for the player.
        assertTrue(told.isEmpty());
        assertEquals(75.0, presenter.playbackState().positionSeconds, 0);
        assertEquals(1.0, presenter.playbackState().rate, 0);

        thread.pass(OverlayRules.MINIMAL_MS - 250);
        assertEquals(Hud.MINIMAL, screen.overlay.hud);
        thread.pass(250);
        assertEquals(Hud.HIDDEN, screen.overlay.hud);
    }

    @Test public void leftJumpsTenSecondsBackAndStopsAtTheBeginning() {
        NotingPlayer player = film(24_000);
        presenter.onViewer(ViewerCommand.BACK);
        assertEquals("00:14", screen.overlay.played);
        presenter.onViewer(ViewerCommand.BACK);
        presenter.onViewer(ViewerCommand.BACK);
        assertEquals(Arrays.asList(14_000L, 4_000L, 0L), player.moves);
        assertEquals("00:00", screen.overlay.played);
        assertEquals(0.0, presenter.playbackState().positionSeconds, 0);
        // At the beginning there is nowhere to go: the player is not told to move again.
        presenter.onViewer(ViewerCommand.BACK);
        assertEquals(3, player.moves.size());
    }

    /** Held down, a key gives the order again and again: each jump starts from the last. */
    @Test public void jumpsAddUpWhileTheKeyIsHeld() {
        NotingPlayer player = film(600_000);
        for (int held = 0; held < 6; held++) presenter.onViewer(ViewerCommand.FORWARD);
        assertEquals(660_000, player.positionMs);
        assertEquals("11:00", screen.overlay.played);
        assertEquals(660.0, presenter.playbackState().positionSeconds, 0);
    }

    @Test public void aJumpOnNeverEndsTheVideo() {
        NotingPlayer player = film(5_400_000 - 25_000);
        for (int held = 0; held < 5; held++) presenter.onViewer(ViewerCommand.FORWARD);
        assertEquals(Arrays.asList(5_385_000L, 5_395_000L, 5_399_000L), player.moves);
        assertFalse(player.released);
        assertFalse(screen.ended);
        assertEquals("1:29:59", screen.overlay.played);
    }

    /** The viewer who pressed sees where the video stands, even with nowhere to go. */
    @Test public void aJumpThatGoesNowhereStillShowsTheBar() {
        NotingPlayer player = film(0);
        presenter.onViewer(ViewerCommand.BACK);
        assertTrue(player.moves.isEmpty());
        assertEquals(Hud.MINIMAL, screen.overlay.hud);
        assertEquals("00:00", screen.overlay.played);
        thread.pass(OverlayRules.MINIMAL_MS);
        assertFalse(screen.overlay.hud != Hud.HIDDEN);
    }

    @Test public void aPausedVideoJumpsAndStaysPaused() {
        NotingPlayer player = film(65_000);
        presenter.onViewer(ViewerCommand.PLAY_PAUSE);
        assertFalse(player.running);
        presenter.onViewer(ViewerCommand.BACK);
        assertFalse(player.running);
        assertTrue(screen.overlay.paused);
        assertEquals("00:55", screen.overlay.played);
        assertEquals(Arrays.asList(PlaybackStatus.PAUSED), told);
        PlaybackState read = presenter.playbackState();
        assertEquals(55.0, read.positionSeconds, 0);
        assertEquals(0.0, read.rate, 0);
    }

    /**
     * A stream that is still being made: it has no length, its player says what it
     * keeps and where it is played live. Here it keeps from 600 s to 660 s, played at
     * 648 s.
     */
    private NotingPlayer stream(long atMs) {
        NotingPlayer player = playing("http://192.0.2.1/live/now.m3u8", 0, atMs);
        player.earliestMs = 600_000;
        player.latestMs = 648_000;
        return player;
    }

    @Test public void inAStreamAJumpBackStaysWithinWhatTheStreamKeeps() {
        NotingPlayer player = stream(647_000);
        presenter.onViewer(ViewerCommand.BACK);
        assertEquals(Arrays.asList(637_000L), player.moves);
        assertTrue(screen.overlay.live());
        assertEquals("10:37", screen.overlay.played);
        for (int held = 0; held < 6; held++) presenter.onViewer(ViewerCommand.BACK);
        assertEquals(600_000, player.positionMs);
        assertEquals(5, player.moves.size());
        assertEquals(600.0, presenter.playbackState().positionSeconds, 0);
    }

    @Test public void inAStreamAJumpOnStopsWhereTheStreamIsPlayedLive() {
        NotingPlayer player = stream(620_000);
        for (int held = 0; held < 5; held++) presenter.onViewer(ViewerCommand.FORWARD);
        assertEquals(Arrays.asList(630_000L, 640_000L, 648_000L), player.moves);
        assertEquals("10:48", screen.overlay.played);
    }

    /** A player that plays what the stream has let go of has nothing earlier to see. */
    @Test public void aJumpBackNeverMovesAStreamOn() {
        NotingPlayer player = stream(599_500);
        presenter.onViewer(ViewerCommand.BACK);
        assertTrue(player.moves.isEmpty());
        assertTrue(screen.overlay.hud != Hud.HIDDEN);
        assertEquals("09:59", screen.overlay.played);
    }

    @Test public void aStreamPlayedLiveHasNowhereToJumpOnTo() {
        NotingPlayer player = stream(647_600);
        presenter.onViewer(ViewerCommand.FORWARD);
        assertTrue(player.moves.isEmpty());
        assertTrue(screen.overlay.hud != Hud.HIDDEN);
    }

    /**
     * A file without an index of the pictures a move may land on: its player says that
     * a move may go nowhere, and a move asked of it all the same would start the video
     * again from its beginning. It plays on, and the bar says where it stands.
     */
    @Test public void aVideoItsPlayerDoesNotMoveInTakesNoJumpAndPlaysOn() {
        NotingPlayer player = playing("http://192.0.2.1/clip.flv", 45_000, 14_900);
        player.latestMs = -1;
        presenter.onViewer(ViewerCommand.FORWARD);
        presenter.onViewer(ViewerCommand.BACK);
        assertTrue(player.moves.isEmpty());
        assertTrue(player.running);
        assertTrue(screen.overlay.hud != Hud.HIDDEN);
        assertEquals("00:14", screen.overlay.played);
        assertEquals(14.9, presenter.playbackState().positionSeconds, 0);
    }

    /**
     * The same video told to move to a place, by the media session of the device or by
     * its sender, which ask the same way: it is not started again from its beginning
     * for it, and its sender reads on where it is. Its beginning is the one place its
     * player goes to, and it is given when it is what is asked for.
     */
    @Test public void aVideoItsPlayerDoesNotMoveInIsMovedToItsBeginningOnly() {
        NotingPlayer player = playing("http://192.0.2.1/clip.flv", 45_000, 14_900);
        player.latestMs = -1;
        presenter.onSeek(24.9);
        thread.pass(0);
        assertTrue(player.moves.isEmpty());
        assertTrue(player.running);
        assertFalse(screen.overlay.hud != Hud.HIDDEN);
        assertEquals(14.9, presenter.playbackState().positionSeconds, 0);

        presenter.onSeek(0);
        thread.pass(0);
        assertEquals(Arrays.asList(0L), player.moves);
        assertTrue(screen.overlay.hud != Hud.HIDDEN);
        assertEquals(0.0, presenter.playbackState().positionSeconds, 0);
    }

    /** Before the video is loaded there is nothing to jump in, and no bar to show. */
    @Test public void aVideoThatStillLoadsTakesNoJump() {
        presenter.onPlay(new PlaybackRequest("http://192.0.2.1/film.mp4", 0, 0, 1,
                Collections.emptyMap()), told::add);
        thread.pass(0);
        NotingPlayer player = players.get(0);
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        presenter.onViewer(ViewerCommand.FORWARD);
        assertTrue(player.moves.isEmpty());
        assertFalse(screen.overlay.hud != Hud.HIDDEN);
        assertEquals(0.0, presenter.playbackState().positionSeconds, 0);
    }

    /**
     * While the video first loads its screen keeps the sign that it loads, as the reference layout
     * shows no band while it loads: a key to play or to raise the HUD shows nothing over
     * it, not the full HUD at the start of what reads as a stream without end. The video
     * that then plays starts with the minimal HUD, as any other.
     */
    @Test public void aVideoThatStillLoadsRaisesNoHud() {
        presenter.onPlay(new PlaybackRequest("http://192.0.2.1/film.mp4", 0, 0, 1,
                Collections.emptyMap()), told::add);
        thread.pass(0);
        NotingPlayer player = players.get(0);
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        presenter.onViewer(ViewerCommand.PLAY);
        assertEquals(Hud.HIDDEN, screen.overlay.hud);
        presenter.onViewer(ViewerCommand.SHOW_HUD);
        assertEquals(Hud.HIDDEN, screen.overlay.hud);
        thread.pass(3_000);
        assertEquals(Hud.HIDDEN, screen.overlay.hud);

        player.latestMs = 45_000;
        player.reports.onLoaded(45_000, 1280, 720);
        assertEquals(Hud.HIDDEN, screen.overlay.hud);
        player.reports.onNews(PlayerNews.FIRST_PICTURE, "first picture");
        thread.pass(250);
        assertEquals(Hud.MINIMAL, screen.overlay.hud);
        presenter.onViewer(ViewerCommand.SHOW_HUD);
        assertEquals("once it plays, the key raises it", Hud.FULL, screen.overlay.hud);
    }

    /**
     * Loaded at once, and kept on "loading" for its first moment ({@link StartHold}):
     * its sender reads a video that still loads, at a place that must not change under
     * it, and the player stands still. The same key jumps once the video plays.
     */
    @Test public void aVideoHeldOnLoadingTakesNoJump() {
        presenter.trial().holdStarts(1_500);
        presenter.onPlay(new PlaybackRequest("http://192.0.2.1/film.mp4", 0, 0, 1,
                Collections.emptyMap()), told::add);
        thread.pass(0);
        NotingPlayer player = players.get(0);
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        player.latestMs = 5_400_000;
        player.reports.onLoaded(5_400_000, 1280, 720);
        thread.pass(400);
        presenter.onViewer(ViewerCommand.FORWARD);
        presenter.onViewer(ViewerCommand.BACK);
        assertTrue(player.moves.isEmpty());
        assertFalse(screen.overlay.hud != Hud.HIDDEN);
        assertFalse(presenter.playbackState().readyToPlay);
        assertEquals(0.0, presenter.playbackState().positionSeconds, 0);

        thread.pass(1_100);
        assertTrue(player.running);
        player.reports.onNews(PlayerNews.FIRST_PICTURE, "first picture");
        presenter.onViewer(ViewerCommand.FORWARD);
        assertEquals(Arrays.asList(10_000L), player.moves);
        assertTrue(screen.overlay.hud != Hud.HIDDEN);
    }

    /**
     * Until its player says that it stands where the video starts, the video is one that
     * still loads as well: a jump then would be counted from a place it has not reached.
     */
    @Test public void aVideoOnItsWayToWhereItStartsTakesNoJump() {
        presenter.onPlay(new PlaybackRequest("http://192.0.2.1/film.mp4", 0, 60, 1,
                Collections.emptyMap()), told::add);
        thread.pass(0);
        NotingPlayer player = players.get(0);
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        player.latestMs = 5_400_000;
        player.reports.onLoaded(5_400_000, 1280, 720);
        presenter.onViewer(ViewerCommand.FORWARD);
        assertEquals(Arrays.asList(60_000L), player.moves);
        assertFalse(screen.overlay.hud != Hud.HIDDEN);
        assertFalse(presenter.playbackState().readyToPlay);

        player.reports.onMoved();
        assertTrue(player.running);
        player.reports.onNews(PlayerNews.FIRST_PICTURE, "first picture");
        presenter.onViewer(ViewerCommand.FORWARD);
        assertEquals(Arrays.asList(60_000L, 70_000L), player.moves);
    }

    /**
     * Up with the HUD hidden: the full HUD, which the video and its sender hear nothing
     * of, and which goes 6.5 s after the last key. A key pressed meanwhile keeps it up.
     */
    @Test public void aKeyRaisesTheFullHudWhichGoesSixAndAHalfSecondsAfterTheLastKey() {
        NotingPlayer player = film(65_000);
        assertEquals(Hud.HIDDEN, screen.overlay.hud);
        presenter.onViewer(ViewerCommand.SHOW_HUD);
        assertEquals(Hud.FULL, screen.overlay.hud);
        assertTrue(player.running);
        assertTrue(player.moves.isEmpty());
        assertTrue(told.isEmpty());

        thread.pass(3_000);
        presenter.onViewer(ViewerCommand.SHOW_HUD);
        thread.pass(OverlayRules.FULL_LINGERS_MS - 250);
        assertEquals(Hud.FULL, screen.overlay.hud);
        thread.pass(250);
        assertEquals(Hud.HIDDEN, screen.overlay.hud);
    }

    /** A key that goes down, carried out as the screen of the video does it. */
    private boolean press(int keyCode, long atMs) {
        ViewerKeys.Pressed pressed = remote.pressed(keyCode, 0, atMs);
        for (ViewerCommand order : pressed.orders) presenter.onViewer(order);
        return !pressed.system;
    }

    /** By the keys: up raises the full HUD, down 3 s later keeps it 6.5 s from down. */
    @Test public void eachKeyPressedWithTheFullHudUpKeepsItUpSixAndAHalfSecondsMore() {
        NotingPlayer player = film(65_000);
        assertTrue(press(KeyEvent.KEYCODE_DPAD_UP, 1_000));
        assertEquals(Hud.FULL, screen.overlay.hud);
        thread.pass(3_000);
        press(KeyEvent.KEYCODE_DPAD_DOWN, 4_000);
        thread.pass(OverlayRules.FULL_LINGERS_MS - 250);
        assertEquals(Hud.FULL, screen.overlay.hud);
        thread.pass(250);
        assertEquals(Hud.HIDDEN, screen.overlay.hud);
        assertTrue(player.running);
        assertTrue(player.moves.isEmpty());
        assertTrue(told.isEmpty());
    }

    /** By the keys: the full HUD up, the volume keeps it up and goes on to the device. */
    @Test public void aKeyOfTheSystemKeepsTheFullHudUpAndGoesOnToTheSystem() {
        film(65_000);
        press(KeyEvent.KEYCODE_DPAD_UP, 1_000);
        thread.pass(5_000);
        assertFalse(press(KeyEvent.KEYCODE_VOLUME_UP, 6_000));
        thread.pass(OverlayRules.FULL_LINGERS_MS - 250);
        assertEquals(Hud.FULL, screen.overlay.hud);
        assertFalse("Back leaves, and keeps nothing up", press(KeyEvent.KEYCODE_BACK, 12_250));
        thread.pass(250);
        assertEquals(Hud.HIDDEN, screen.overlay.hud);
    }

    /**
     * The scenario of the bench, on a film that plays: up raises the full HUD with the focus
     * on the round button; right takes it to the bar, OK there does nothing, left jumps
     * 10 s back and keeps the HUD up 6.5 s from it; back leaves the video to the system.
     */
    @Test public void upRightOkLeftBack() {
        NotingPlayer player = film(65_000);
        assertTrue(press(KeyEvent.KEYCODE_DPAD_UP, 1_000));
        assertEquals(Hud.FULL, screen.overlay.hud);
        assertEquals(HudFocus.Control.PLAY, remote.focused());

        thread.pass(1_000);
        assertTrue(press(KeyEvent.KEYCODE_DPAD_RIGHT, 2_000));
        assertEquals(HudFocus.Control.BAR, remote.focused());
        assertTrue("the focus moved: no jump", player.moves.isEmpty());

        thread.pass(1_000);
        assertTrue(press(KeyEvent.KEYCODE_DPAD_CENTER, 3_000));
        assertTrue("OK on the bar pauses nothing", player.running);
        assertEquals(HudFocus.Control.BAR, remote.focused());

        thread.pass(1_000);
        assertTrue(press(KeyEvent.KEYCODE_DPAD_LEFT, 4_000));
        assertEquals(Arrays.asList(55_000L), player.moves);
        assertEquals("00:55", screen.overlay.played);
        assertEquals(Hud.FULL, screen.overlay.hud);
        assertEquals("the jump keeps the focus on the bar", HudFocus.Control.BAR,
                remote.focused());
        assertTrue(told.isEmpty());

        thread.pass(OverlayRules.FULL_LINGERS_MS - 250);
        assertEquals(Hud.FULL, screen.overlay.hud);
        assertFalse("back is the system's: it leaves the video",
                press(KeyEvent.KEYCODE_BACK, 10_250));
        assertTrue(player.running);
    }

    /** OK with the focus on the button pauses, and again goes on; the HUD stays up meanwhile. */
    @Test public void okOnTheButtonPausesAndGoesOn() {
        NotingPlayer player = film(65_000);
        press(KeyEvent.KEYCODE_DPAD_DOWN, 1_000);
        assertEquals(HudFocus.Control.PLAY, remote.focused());
        assertTrue(press(KeyEvent.KEYCODE_DPAD_CENTER, 2_000));
        assertFalse(player.running);
        assertTrue(screen.overlay.paused);
        assertEquals(Arrays.asList(PlaybackStatus.PAUSED), told);
        assertEquals(HudFocus.Control.PLAY, remote.focused());
        thread.pass(60_000);
        assertEquals(Hud.FULL, screen.overlay.hud);
        assertTrue(press(KeyEvent.KEYCODE_ENTER, 62_000));
        assertTrue(player.running);
        assertEquals(Arrays.asList(PlaybackStatus.PAUSED, PlaybackStatus.PLAYING), told);
        thread.pass(OverlayRules.FULL_LINGERS_MS);
        assertEquals(Hud.HIDDEN, screen.overlay.hud);
    }

    /**
     * The arrow hides the HUD, over a pause too, and the video is told nothing; the HUD
     * raised again has the focus on its button.
     */
    @Test public void theArrowHidesTheHudAndTheHudRaisedAgainHasTheFocusOnItsButton() {
        NotingPlayer player = film(65_000);
        presenter.onViewer(ViewerCommand.PAUSE);
        told.clear();
        assertEquals(HudFocus.Control.PLAY, remote.focused());
        assertTrue(press(KeyEvent.KEYCODE_DPAD_UP, 1_000));
        assertEquals(HudFocus.Control.HIDE, remote.focused());
        assertTrue(press(KeyEvent.KEYCODE_DPAD_CENTER, 2_000));
        assertEquals(Hud.HIDDEN, screen.overlay.hud);
        assertNull(remote.focused());
        assertTrue(screen.overlay.paused);
        assertFalse(player.running);
        assertTrue(told.isEmpty());

        assertTrue(press(KeyEvent.KEYCODE_DPAD_DOWN, 3_000));
        assertEquals(Hud.FULL, screen.overlay.hud);
        assertEquals(HudFocus.Control.PLAY, remote.focused());
        assertFalse("raising the HUD gives no order to the video", player.running);
    }

    /** Down from the arrow goes back to the button; right from the button goes to the bar. */
    @Test public void theFocusGoesRoundTheThreeControls() {
        film(65_000);
        press(KeyEvent.KEYCODE_DPAD_UP, 1_000);
        press(KeyEvent.KEYCODE_DPAD_RIGHT, 1_100);
        press(KeyEvent.KEYCODE_DPAD_UP, 1_200);
        assertEquals(HudFocus.Control.HIDE, remote.focused());
        press(KeyEvent.KEYCODE_DPAD_DOWN, 1_300);
        assertEquals(HudFocus.Control.PLAY, remote.focused());
    }

    /** The HUD that goes by itself, 6.5 s after the last key, rises again on its button. */
    @Test public void theHudThatWentRisesAgainOnItsButton() {
        film(65_000);
        press(KeyEvent.KEYCODE_DPAD_UP, 1_000);
        press(KeyEvent.KEYCODE_DPAD_RIGHT, 1_100);
        thread.pass(OverlayRules.FULL_LINGERS_MS);
        assertEquals(Hud.HIDDEN, screen.overlay.hud);
        assertNull(remote.focused());
        press(KeyEvent.KEYCODE_DPAD_UP, 9_000);
        assertEquals(HudFocus.Control.PLAY, remote.focused());
    }

    /**
     * The full HUD up with the focus on its bar, its 6.5 s over, and the screen not told yet:
     * it is told at the next reading of the player, up to a quarter of a second later. A key
     * acts on what the screen shows: OK on the bar pauses nothing and keeps the HUD up.
     */
    @Test public void okOnTheBarAsTheHudRunsOutActsOnTheHudTheScreenShows() {
        NotingPlayer player = film(65_000);
        thread.pass(10);
        press(KeyEvent.KEYCODE_DPAD_UP, 1_000);
        press(KeyEvent.KEYCODE_DPAD_RIGHT, 1_100);
        thread.pass(OverlayRules.FULL_LINGERS_MS + 100);
        assertEquals("the screen still shows the HUD", Hud.FULL, screen.overlay.hud);
        assertEquals(HudFocus.Control.BAR, remote.focused());
        assertTrue(press(KeyEvent.KEYCODE_DPAD_CENTER, 7_700));
        assertTrue("OK on the bar pauses nothing", player.running);
        assertEquals(Hud.FULL, screen.overlay.hud);
        assertEquals(HudFocus.Control.BAR, remote.focused());
        thread.pass(OverlayRules.FULL_LINGERS_MS - 250);
        assertEquals("the key kept it up its 6.5 s", Hud.FULL, screen.overlay.hud);
    }

    /** As the HUD runs out, up from the bar goes to the arrow of the HUD the screen shows. */
    @Test public void upFromTheBarAsTheHudRunsOutGoesToTheArrow() {
        film(65_000);
        thread.pass(10);
        press(KeyEvent.KEYCODE_DPAD_UP, 1_000);
        press(KeyEvent.KEYCODE_DPAD_RIGHT, 1_100);
        thread.pass(OverlayRules.FULL_LINGERS_MS + 100);
        assertEquals(Hud.FULL, screen.overlay.hud);
        assertTrue(press(KeyEvent.KEYCODE_DPAD_UP, 7_700));
        assertEquals(HudFocus.Control.HIDE, remote.focused());
        assertEquals(Hud.FULL, screen.overlay.hud);
    }

    /** A jump with the full HUD up keeps the full HUD, for 6.5 s from the jump. */
    @Test public void aJumpWithTheFullHudUpKeepsItFull() {
        NotingPlayer player = film(65_000);
        presenter.onViewer(ViewerCommand.SHOW_HUD);
        thread.pass(5_000);
        presenter.onViewer(ViewerCommand.FORWARD);
        assertEquals(Arrays.asList(75_000L), player.moves);
        assertEquals(Hud.FULL, screen.overlay.hud);
        thread.pass(OverlayRules.FULL_LINGERS_MS - 250);
        assertEquals(Hud.FULL, screen.overlay.hud);
        thread.pass(250);
        assertEquals(Hud.HIDDEN, screen.overlay.hud);
    }

    /** A pause keeps the full HUD up; the arrow of the HUD hides it all the same. */
    @Test public void aPauseKeepsTheFullHudUpUntilTheViewerHidesIt() {
        NotingPlayer player = film(65_000);
        presenter.onViewer(ViewerCommand.PLAY_PAUSE);
        assertFalse(player.running);
        assertEquals(Hud.FULL, screen.overlay.hud);
        thread.pass(10 * 60_000);
        assertEquals(Hud.FULL, screen.overlay.hud);
        presenter.onViewer(ViewerCommand.HIDE_HUD);
        assertEquals(Hud.HIDDEN, screen.overlay.hud);
        assertTrue(screen.overlay.paused);
        assertFalse(player.running);
        assertEquals(Arrays.asList(PlaybackStatus.PAUSED), told);
        thread.pass(60_000);
        assertEquals(Hud.HIDDEN, screen.overlay.hud);
        presenter.onViewer(ViewerCommand.PLAY_PAUSE);
        assertEquals("going on shows it again", Hud.FULL, screen.overlay.hud);
    }

    /** Without a video there is no HUD, and an order of the HUD reaches nothing. */
    @Test public void withoutAVideoThereIsNoHud() {
        assertFalse("no screen stays without a video", presenter.attach(screen));
        presenter.onViewer(ViewerCommand.SHOW_HUD);
        assertNull(screen.overlay);
        assertTrue(players.isEmpty());
    }

    /** A remote with a key for each: its pause key never starts a paused video again. */
    @Test public void theKeyToPauseOnlyPausesAndTheKeyToPlayOnlyPlays() {
        NotingPlayer player = film(65_000);
        presenter.onViewer(ViewerCommand.PLAY);
        assertTrue(player.running);
        assertTrue(told.isEmpty());

        presenter.onViewer(ViewerCommand.PAUSE);
        presenter.onViewer(ViewerCommand.PAUSE);
        assertFalse(player.running);
        assertEquals(Arrays.asList(PlaybackStatus.PAUSED), told);

        presenter.onViewer(ViewerCommand.PLAY);
        presenter.onViewer(ViewerCommand.PLAY);
        assertTrue(player.running);
        assertEquals(Arrays.asList(PlaybackStatus.PAUSED, PlaybackStatus.PLAYING), told);
    }

    /**
     * As in the reference layout, a key to play or to pause raises the full HUD whatever it changes:
     * play on a video that plays, pause on a pause whose HUD the viewer hid.
     */
    @Test public void theKeysToPlayAndToPauseRaiseTheFullHudEvenWhenTheyChangeNothing() {
        NotingPlayer player = film(65_000);
        presenter.onViewer(ViewerCommand.PLAY);
        assertTrue(player.running);
        assertTrue(told.isEmpty());
        assertEquals(Hud.FULL, screen.overlay.hud);
        thread.pass(OverlayRules.FULL_LINGERS_MS - 250);
        assertEquals(Hud.FULL, screen.overlay.hud);
        thread.pass(250);
        assertEquals(Hud.HIDDEN, screen.overlay.hud);

        presenter.onViewer(ViewerCommand.PAUSE);
        presenter.onViewer(ViewerCommand.HIDE_HUD);
        assertEquals(Hud.HIDDEN, screen.overlay.hud);
        presenter.onViewer(ViewerCommand.PAUSE);
        assertFalse(player.running);
        assertEquals(Hud.FULL, screen.overlay.hud);
        assertEquals(Arrays.asList(PlaybackStatus.PAUSED), told);
    }

    /**
     * On a telephone, a touch of the bar of the full HUD moves the film to that point, as a
     * jump does: its sender is told nothing and reads the place, and the HUD stays up.
     */
    @Test public void aTouchOfTheBarMovesTheFilmThereAndKeepsTheFullHudUp() {
        NotingPlayer player = film(65_000);
        presenter.onViewer(ViewerCommand.SHOW_HUD);
        thread.pass(5_000);
        HudTouch.Touched touched = remote.touched(HudTouch.Target.BAR);
        assertTrue(touched.moves);
        for (ViewerCommand order : touched.orders) presenter.onViewer(order);
        presenter.onViewerAt(500);
        assertEquals(Arrays.asList(2_700_000L), player.moves);
        assertEquals(Hud.FULL, screen.overlay.hud);
        assertEquals("45:00", screen.overlay.played);
        assertTrue(told.isEmpty());
        assertEquals(2700.0, presenter.playbackState().positionSeconds, 0);
        thread.pass(OverlayRules.FULL_LINGERS_MS - 250);
        assertEquals(Hud.FULL, screen.overlay.hud);
        thread.pass(250);
        assertEquals(Hud.HIDDEN, screen.overlay.hud);
    }

    /**
     * On a telephone, a touch of the button of the minimal HUD at the start of the film
     * pauses it as OK does there, and the pause keeps the full HUD up.
     */
    @Test public void aTouchOfTheButtonOfTheMinimalHudPausesAsOkDoes() {
        presenter.onPlay(new PlaybackRequest("http://192.0.2.1/film.mp4", 0, 0, 1,
                Collections.emptyMap()), told::add);
        thread.pass(0);
        NotingPlayer player = players.get(0);
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        player.latestMs = 5_400_000;
        player.reports.onLoaded(5_400_000, 1280, 720);
        player.positionMs = 1_000;
        player.reports.onNews(PlayerNews.FIRST_PICTURE, "first picture");
        thread.pass(250);
        assertEquals(Hud.MINIMAL, screen.overlay.hud);
        HudTouch.Touched touched = remote.touched(HudTouch.Target.PLAY);
        assertFalse(touched.moves);
        for (ViewerCommand order : touched.orders) presenter.onViewer(order);
        assertFalse(player.running);
        assertTrue(screen.overlay.paused);
        assertEquals(Hud.FULL, screen.overlay.hud);
        assertEquals(PlaybackStatus.PAUSED, told.get(told.size() - 1));
    }

    /** A video still loading is not moved by a touch of a bar it does not show yet. */
    @Test public void aVideoThatStillLoadsIsNotMovedByATouchOfTheBar() {
        presenter.onPlay(new PlaybackRequest("http://192.0.2.1/film.mp4", 0, 0, 1,
                Collections.emptyMap()), told::add);
        thread.pass(0);
        NotingPlayer player = players.get(0);
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        presenter.onViewerAt(500);
        assertTrue(player.moves.isEmpty());
        assertEquals(Hud.HIDDEN, screen.overlay.hud);
        assertEquals(0.0, presenter.playbackState().positionSeconds, 0);
    }

    /**
     * A file its player names no place to move to in is not started again from its
     * beginning by a touch of the bar either: it plays on where it is.
     */
    @Test public void aTouchOfTheBarDoesNotMoveAVideoItsPlayerDoesNotMoveIn() {
        NotingPlayer player = playing("http://192.0.2.1/clip.flv", 45_000, 14_900);
        player.latestMs = -1;
        presenter.onViewer(ViewerCommand.SHOW_HUD);
        presenter.onViewerAt(500);
        assertTrue(player.moves.isEmpty());
        assertTrue(player.running);
        assertEquals(Hud.FULL, screen.overlay.hud);
        assertEquals(14.9, presenter.playbackState().positionSeconds, 0);
    }

    /** A stream without an end has no point of its length to go to: it stays. */
    @Test public void aTouchOfTheBarOfAStreamMovesNothing() {
        NotingPlayer player = stream(620_000);
        presenter.onViewer(ViewerCommand.SHOW_HUD);
        presenter.onViewerAt(500);
        assertTrue(player.moves.isEmpty());
        assertEquals(Hud.FULL, screen.overlay.hud);
        assertEquals("10:20", screen.overlay.played);
    }

    /** As leaving the screen does: the receiver core ends the video and tells its sender. */
    @Test public void theStopKeyEndsTheVideoAndItsScreen() {
        NotingPlayer player = film(65_000);
        presenter.onViewer(ViewerCommand.STOP);
        assertTrue(player.released);
        assertTrue(screen.ended);
        assertEquals(1, viewerLeft);
        assertFalse(presenter.showing());
        assertSame(PlaybackState.NOT_READY, presenter.playbackState());
        // Nothing is left to give an order to.
        presenter.onViewer(ViewerCommand.STOP);
        presenter.onViewer(ViewerCommand.FORWARD);
        assertEquals(1, viewerLeft);
    }
}
