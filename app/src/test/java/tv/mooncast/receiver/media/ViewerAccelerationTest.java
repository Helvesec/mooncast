package tv.mooncast.receiver.media;

import static org.junit.Assert.*;
import android.graphics.Bitmap;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.ReceiverLog;

/** The real HUD key router and local player, including the duration and boundary guards. */
public final class ViewerAccelerationTest {
    @Test public void exactHudHoldsOnShortAndLongVideosPlayingAndPaused() throws Exception {
        long[] lengths = {240_000, 4_560_000};
        long[] durations = {1_000, 2_000, 3_000, 5_000};
        long[][] pausedTargets = {{110_000, 210_000, 239_000, 239_000},
                {110_000, 210_000, 360_000, 960_000}};
        for (int length = 0; length < lengths.length; length++) {
            for (boolean paused : new boolean[] {false, true}) {
                for (int hold = 0; hold < durations.length; hold++) {
                    Rig rig = new Rig(lengths[length], paused);
                    rig.key(0, 0);
                    int repeats = 0;
                    for (long at = 394; at <= durations[hold]; at += 50)
                        rig.key(at, ++repeats);
                    rig.to(durations[hold]);
                    long expected = Math.min(lengths[length] - 1_000,
                            pausedTargets[length][hold] + (paused ? 0 : durations[hold]));
                    assertEquals(length + "/" + paused + "/" + durations[hold],
                            expected, rig.player.positionMs);
                    assertEquals(!paused, rig.player.running);
                }
            }
        }
    }

    @Test public void mediaSessionOrdersRetainTheSameHeldDuration() throws Exception {
        Rig rig = new Rig(4_560_000, false);
        try {
            rig.presenter.getClass().getMethod("onSessionOrder", ViewerCommand.class,
                    boolean.class, long.class).invoke(rig.presenter, ViewerCommand.FORWARD,
                            true, 3_000L);
        } catch (NoSuchMethodException previousProduct) {
            rig.presenter.onSessionOrder(ViewerCommand.FORWARD, true);
        }
        assertEquals(120_000, rig.player.positionMs);
        assertTrue(rig.player.running);
    }

    @Test public void heldDurationComesFromTheFirstEventAndFreshPressResetsIt() throws Exception {
        ViewerKeys keys = new ViewerKeys();
        HudFocus focus = new HudFocus();
        assertEquals(0, held(keys.pressed(KeyEvent.KEYCODE_DPAD_RIGHT, Overlay.Hud.HIDDEN,
                focus, 0, 2_000)));
        assertEquals(994, held(keys.pressed(KeyEvent.KEYCODE_DPAD_RIGHT, Overlay.Hud.HIDDEN,
                focus, 13, 2_994)));
        assertEquals(1_194, held(keys.pressed(KeyEvent.KEYCODE_DPAD_RIGHT, Overlay.Hud.HIDDEN,
                focus, 17, 3_194)));
        assertEquals(0, held(keys.pressed(KeyEvent.KEYCODE_DPAD_RIGHT, Overlay.Hud.HIDDEN,
                focus, 0, 3_200)));
    }

    @Test public void anOrphanRepeatAndAnEarlierEventCannotInventHoldTime() throws Exception {
        ViewerKeys keys = new ViewerKeys();
        HudFocus focus = new HudFocus();
        assertEquals(0, held(keys.pressed(KeyEvent.KEYCODE_DPAD_RIGHT, Overlay.Hud.HIDDEN,
                focus, 1, 5_000)));
        assertEquals(0, held(keys.pressed(KeyEvent.KEYCODE_DPAD_RIGHT, Overlay.Hud.HIDDEN,
                focus, 2, 4_000)));
    }

    @Test public void aHoldThatFirstSelectsTheHudBarStillStartsOnThatFirstDown() throws Exception {
        ViewerKeys keys = new ViewerKeys();
        OverlayRules rules = new OverlayRules();
        rules.raised(0);
        HudFocus focus = new HudFocus();
        focus.seen(rules.at(0, tv.mooncast.receiver.airplay.PlaybackStatus.PLAYING,
                60_000, 240_000, null, false));
        ViewerKeys.Pressed first = keys.pressed(KeyEvent.KEYCODE_DPAD_RIGHT,
                Overlay.Hud.FULL, focus, 0, 2_000);
        assertFalse(first.orders.contains(ViewerCommand.FORWARD));
        ViewerKeys.Pressed repeat = keys.pressed(KeyEvent.KEYCODE_DPAD_RIGHT,
                Overlay.Hud.FULL, focus, 1, 3_194);
        assertTrue(repeat.orders.contains(ViewerCommand.FORWARD));
        assertEquals(1_194, held(repeat));
    }

    @Test public void exactStepBoundariesAndTheMinimumAndDurationCap() throws Exception {
        long[] held = {0, 999, 1_000, 1_999, 2_000, 2_999, 3_000, 5_000};
        long[] longSteps = {10_000, 10_000, 20_000, 20_000, 30_000, 30_000, 60_000, 60_000};
        long[] shortSteps = {10_000, 10_000, 20_000, 20_000, 24_000, 24_000, 24_000, 24_000};
        for (int i = 0; i < held.length; i++) {
            assertEquals(longSteps[i], step(held[i], 4_560_000));
            assertEquals(shortSteps[i], step(held[i], 240_000));
            assertEquals(10_000, step(held[i], 60_000));
            assertEquals(10_000, step(held[i], -1));
        }
    }

    // The fallbacks let the same regression source execute against the previous product.
    private static long held(ViewerKeys.Pressed pressed) throws Exception {
        try { return pressed.getClass().getField("heldMs").getLong(pressed); }
        catch (NoSuchFieldException previousProduct) { return 0; }
    }

    private static long step(long held, long duration) throws Exception {
        try {
            return (Long) Class.forName("tv.mooncast.receiver.media.SeekRhythm")
                    .getMethod("stepMs", long.class, long.class).invoke(null, held, duration);
        } catch (ClassNotFoundException previousProduct) { return Jumps.STEP_MS; }
    }

    private static void give(MediaPresenter presenter, ViewerCommand order, long held)
            throws Exception {
        try {
            presenter.getClass().getMethod("onViewer", ViewerCommand.class, long.class)
                    .invoke(presenter, order, held);
        } catch (NoSuchMethodException previousProduct) { presenter.onViewer(order); }
    }

    private static final class Rig implements MediaPresenter.Screen {
        final HandRunThread thread = new HandRunThread();
        final HudRemote remote = new HudRemote();
        final List<NotingPlayer> players = new ArrayList<>();
        final MediaPresenter presenter = new MediaPresenter(thread, reports -> {
            NotingPlayer player = new NotingPlayer(reports);
            players.add(player);
            return player;
        }, new MediaPresenter.Host() {
            @Override public void openMediaScreen() { }
            @Override public void onViewerLeft() { }
        }, ReceiverLog.NONE, 1920, 1080);
        final NotingPlayer player;
        final long duration;
        final boolean paused;
        long now;

        Rig(long duration, boolean paused) {
            this.duration = duration;
            this.paused = paused;
            presenter.trial().holdStarts(0);
            presenter.onPlay(new PlaybackRequest("http://example.invalid/clip", 0, 0, 1,
                    Map.of()), status -> { });
            thread.pass(0);
            player = players.get(0);
            assertTrue(presenter.attach(this));
            SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
                    SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
                    (proxy, method, args) -> null);
            presenter.setDisplay(surface);
            player.latestMs = duration;
            player.reports.onLoaded(duration, 1280, 720);
            player.reports.onNews(PlayerNews.FIRST_PICTURE, "first picture");
            player.positionMs = 60_000;
            if (paused) presenter.onViewer(ViewerCommand.PAUSE);
            presenter.onViewer(ViewerCommand.SHOW_HUD);
            remote.pressed(KeyEvent.KEYCODE_DPAD_RIGHT, 0, -1); // Select the visible bar.
            assertEquals(HudFocus.Control.BAR, remote.focused());
        }

        void to(long at) {
            if (!paused) player.positionMs = Math.min(duration - 1_000,
                    player.positionMs + at - now);
            thread.pass(at - now);
            now = at;
        }

        void key(long at, int repeats) throws Exception {
            to(at);
            ViewerKeys.Pressed pressed = remote.pressed(KeyEvent.KEYCODE_DPAD_RIGHT, repeats, at);
            for (ViewerCommand order : pressed.orders) give(presenter, order, held(pressed));
        }

        @Override public void onVideo() { remote.video(); }
        @Override public void onVideoSize(int width, int height) { }
        @Override public void onSoundOnly(boolean sound) { }
        @Override public void onOverlay(Overlay shown) { remote.seen(shown); }
        @Override public void onPhoto(Bitmap photo) { }
        @Override public void onMediaEnded() { }
    }
}
