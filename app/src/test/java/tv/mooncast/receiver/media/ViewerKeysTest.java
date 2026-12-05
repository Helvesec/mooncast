package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import java.util.Arrays;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.media.Overlay.Hud;
import tv.mooncast.receiver.media.ViewerKeys.Role;

/**
 * Which order each key of the remote gives a video, how often when it is held, and the
 * table of the reference layout: for each key and each state of the HUD, whether the key gives an
 * order, raises the HUD or is the focus's. One line of the table per test.
 */
public class ViewerKeysTest {
    /** The three states, the minimal HUD a hidden one as far as the keys go. */
    private static void row(int keyCode, Role hidden, Role minimal, Role full) {
        assertEquals("HUD hidden", hidden, ViewerKeys.role(keyCode, Hud.HIDDEN));
        assertEquals("minimal HUD", minimal, ViewerKeys.role(keyCode, Hud.MINIMAL));
        assertEquals("full HUD", full, ViewerKeys.role(keyCode, Hud.FULL));
    }

    @Test public void tableOkAndEnterPauseOrGoOnWithTheHudHiddenAndAreTheFocusesWithItUp() {
        for (int key : new int[] {KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER}) {
            row(key, Role.ORDER, Role.ORDER, Role.FOCUS);
            assertEquals(ViewerCommand.PLAY_PAUSE, ViewerKeys.given(key, Hud.HIDDEN));
            assertEquals(ViewerCommand.PLAY_PAUSE, ViewerKeys.given(key, Hud.MINIMAL));
        }
    }

    @Test public void tableLeftAndRightJumpTenSecondsWithTheHudHiddenAndAreTheFocusesWithItUp() {
        row(KeyEvent.KEYCODE_DPAD_LEFT, Role.ORDER, Role.ORDER, Role.FOCUS);
        row(KeyEvent.KEYCODE_DPAD_RIGHT, Role.ORDER, Role.ORDER, Role.FOCUS);
        assertEquals(ViewerCommand.BACK, ViewerKeys.given(KeyEvent.KEYCODE_DPAD_LEFT, Hud.HIDDEN));
        assertEquals(ViewerCommand.FORWARD,
                ViewerKeys.given(KeyEvent.KEYCODE_DPAD_RIGHT, Hud.MINIMAL));
        assertEquals(10_000, Jumps.STEP_MS);
    }

    @Test public void tableUpAndDownRaiseTheHudWhenItIsHiddenAndAreTheFocusesWithItUp() {
        for (int key : new int[] {KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN}) {
            row(key, Role.RAISE, Role.RAISE, Role.FOCUS);
            assertEquals(ViewerCommand.SHOW_HUD, ViewerKeys.given(key, Hud.HIDDEN));
            assertEquals(ViewerCommand.SHOW_HUD, ViewerKeys.given(key, Hud.MINIMAL));
        }
    }

    @Test public void tableThePlayAndPauseKeysPauseAndGoOnWhateverTheHud() {
        row(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, Role.ORDER, Role.ORDER, Role.ORDER);
        row(KeyEvent.KEYCODE_MEDIA_PLAY, Role.ORDER, Role.ORDER, Role.ORDER);
        row(KeyEvent.KEYCODE_MEDIA_PAUSE, Role.ORDER, Role.ORDER, Role.ORDER);
        assertEquals(ViewerCommand.PLAY_PAUSE,
                ViewerKeys.given(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, Hud.FULL));
        assertEquals(ViewerCommand.PLAY, ViewerKeys.given(KeyEvent.KEYCODE_MEDIA_PLAY, Hud.FULL));
        assertEquals(ViewerCommand.PAUSE,
                ViewerKeys.given(KeyEvent.KEYCODE_MEDIA_PAUSE, Hud.HIDDEN));
    }

    @Test public void tableTheKeysThatWindJumpWhateverTheHud() {
        for (int key : new int[] {KeyEvent.KEYCODE_MEDIA_REWIND,
                KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD}) {
            row(key, Role.ORDER, Role.ORDER, Role.ORDER);
            assertEquals(ViewerCommand.BACK, ViewerKeys.given(key, Hud.FULL));
        }
        for (int key : new int[] {KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD}) {
            row(key, Role.ORDER, Role.ORDER, Role.ORDER);
            assertEquals(ViewerCommand.FORWARD, ViewerKeys.given(key, Hud.FULL));
        }
    }

    /** The receiver keeps its stop key, which the reference layout has not. */
    @Test public void tableTheStopKeyEndsTheVideoWhateverTheHud() {
        row(KeyEvent.KEYCODE_MEDIA_STOP, Role.ORDER, Role.ORDER, Role.ORDER);
        assertEquals(ViewerCommand.STOP, ViewerKeys.given(KeyEvent.KEYCODE_MEDIA_STOP, Hud.FULL));
    }

    /** Back leaves the video, back to the mirror or the music under it, HUD up or not. */
    @Test public void tableBackLeavesTheVideoWhateverTheHud() {
        row(KeyEvent.KEYCODE_BACK, Role.SYSTEM, Role.SYSTEM, Role.SYSTEM);
        assertNull(ViewerKeys.given(KeyEvent.KEYCODE_BACK, Hud.HIDDEN));
        assertNull(ViewerKeys.given(KeyEvent.KEYCODE_BACK, Hud.FULL));
    }

    @Test public void tableTheOtherKeysAreLeftToTheSystemWhateverTheHud() {
        for (int key : new int[] {KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_VOLUME_UP,
                KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_MEDIA_NEXT,
                KeyEvent.KEYCODE_MEDIA_PREVIOUS}) {
            row(key, Role.SYSTEM, Role.SYSTEM, Role.SYSTEM);
            assertNull(ViewerKeys.given(key, Hud.HIDDEN));
            assertNull(ViewerKeys.given(key, Hud.FULL));
        }
    }

    /** Each key pressed with the full HUD up keeps it 6.5 s more: all but Back, which leaves. */
    @Test public void everyKeyButBackKeepsTheFullHudUp() {
        for (int key : new int[] {KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_VOLUME_UP}) {
            assertTrue(ViewerKeys.keepsUp(key, Hud.FULL));
            assertFalse("only a full HUD is kept up", ViewerKeys.keepsUp(key, Hud.MINIMAL));
            assertFalse(ViewerKeys.keepsUp(key, Hud.HIDDEN));
        }
        assertFalse(ViewerKeys.keepsUp(KeyEvent.KEYCODE_BACK, Hud.FULL));
    }

    /**
     * What the screen carries out for a key: with the full HUD up, keep it up first, then
     * the order of the key; a key that is the system's goes on to the system.
     */
    @Test public void aKeyPressedWithTheFullHudUpKeepsItUpThenGivesItsOrder() {
        ViewerKeys keys = new ViewerKeys();
        ViewerKeys.Pressed pause = keys.pressed(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, Hud.FULL,
                focus(Hud.FULL), 0, 1_000);
        assertEquals(Arrays.asList(ViewerCommand.SHOW_HUD, ViewerCommand.PLAY_PAUSE),
                pause.orders);
        assertFalse(pause.system);
        ViewerKeys.Pressed down = keys.pressed(KeyEvent.KEYCODE_DPAD_DOWN, Hud.FULL,
                focus(Hud.FULL), 0, 2_000);
        assertEquals(Arrays.asList(ViewerCommand.SHOW_HUD), down.orders);
        assertFalse("the focus's, though it moves it nowhere", down.system);
        ViewerKeys.Pressed volume = keys.pressed(KeyEvent.KEYCODE_VOLUME_UP, Hud.FULL,
                focus(Hud.FULL), 0, 3_000);
        assertEquals(Arrays.asList(ViewerCommand.SHOW_HUD), volume.orders);
        assertTrue(volume.system);
        ViewerKeys.Pressed back = keys.pressed(KeyEvent.KEYCODE_BACK, Hud.FULL,
                focus(Hud.FULL), 0, 4_000);
        assertTrue(back.orders.isEmpty());
        assertTrue(back.system);
    }

    @Test public void aKeyPressedWithTheHudHiddenGivesItsOrderAlone() {
        ViewerKeys keys = new ViewerKeys();
        for (Hud hud : new Hud[] {Hud.HIDDEN, Hud.MINIMAL}) {
            ViewerKeys.Pressed up = keys.pressed(KeyEvent.KEYCODE_DPAD_UP, hud, focus(hud), 0,
                    1_000);
            assertEquals(Arrays.asList(ViewerCommand.SHOW_HUD), up.orders);
            assertFalse(up.system);
            ViewerKeys.Pressed ok = keys.pressed(KeyEvent.KEYCODE_DPAD_CENTER, hud, focus(hud),
                    0, 2_000);
            assertEquals(Arrays.asList(ViewerCommand.PLAY_PAUSE), ok.orders);
            assertFalse(ok.system);
            ViewerKeys.Pressed back = keys.pressed(KeyEvent.KEYCODE_BACK, hud, focus(hud), 0,
                    3_000);
            assertTrue(back.orders.isEmpty());
            assertTrue(back.system);
        }
    }

    /** A key held down keeps the full HUD up at each repeat, and jumps at its own pace. */
    @Test public void aJumpKeyHeldWithTheFullHudUpKeepsItUpAtEachRepeat() {
        ViewerKeys keys = new ViewerKeys();
        HudFocus focus = focus(Hud.FULL);
        assertEquals(Arrays.asList(ViewerCommand.SHOW_HUD, ViewerCommand.FORWARD),
                keys.pressed(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, Hud.FULL, focus, 0,
                        10_000).orders);
        ViewerKeys.Pressed soon = keys.pressed(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, Hud.FULL,
                focus, 1, 10_050);
        assertEquals(Arrays.asList(ViewerCommand.SHOW_HUD), soon.orders);
        assertFalse("a key the screen takes, though it gives nothing this time", soon.system);
        assertEquals(Arrays.asList(ViewerCommand.SHOW_HUD, ViewerCommand.FORWARD),
                keys.pressed(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, Hud.FULL, focus, 5,
                        10_250).orders);
    }

    /**
     * The full HUD of a sound, its bar, has no control to take the focus: a key of the focus
     * does there what it does with the HUD hidden. Up and down are left to the system.
     */
    @Test public void withoutAControlAKeyOfTheFocusDoesWhatItDoesWithTheHudHidden() {
        assertEquals(ViewerCommand.PLAY_PAUSE,
                ViewerKeys.given(KeyEvent.KEYCODE_DPAD_CENTER, Hud.FULL));
        assertEquals(ViewerCommand.PLAY_PAUSE, ViewerKeys.given(KeyEvent.KEYCODE_ENTER, Hud.FULL));
        assertEquals(ViewerCommand.BACK, ViewerKeys.given(KeyEvent.KEYCODE_DPAD_LEFT, Hud.FULL));
        assertEquals(ViewerCommand.FORWARD,
                ViewerKeys.given(KeyEvent.KEYCODE_DPAD_RIGHT, Hud.FULL));
        assertNull(ViewerKeys.given(KeyEvent.KEYCODE_DPAD_UP, Hud.FULL));
        assertNull(ViewerKeys.given(KeyEvent.KEYCODE_DPAD_DOWN, Hud.FULL));
    }

    /** The order a key gives the video when it gives one, which the media session uses too. */
    @Test public void theOrderOfEachKeyOfTheVideo() {
        assertEquals(ViewerCommand.BACK, ViewerKeys.of(KeyEvent.KEYCODE_DPAD_LEFT));
        assertEquals(ViewerCommand.FORWARD, ViewerKeys.of(KeyEvent.KEYCODE_DPAD_RIGHT));
        assertEquals(ViewerCommand.PLAY_PAUSE, ViewerKeys.of(KeyEvent.KEYCODE_DPAD_CENTER));
        assertEquals(ViewerCommand.PLAY, ViewerKeys.of(KeyEvent.KEYCODE_MEDIA_PLAY));
        assertEquals(ViewerCommand.PAUSE, ViewerKeys.of(KeyEvent.KEYCODE_MEDIA_PAUSE));
        assertEquals(ViewerCommand.STOP, ViewerKeys.of(KeyEvent.KEYCODE_MEDIA_STOP));
        assertNull(ViewerKeys.of(KeyEvent.KEYCODE_DPAD_UP));
        assertNull(ViewerKeys.of(KeyEvent.KEYCODE_BACK));
    }

    /** The orders of the HUD are the viewer's, not the video's: no key holds them down. */
    @Test public void theOrdersOfTheHudAreNoOrdersToTheVideo() {
        assertTrue(ViewerCommand.SHOW_HUD.hud());
        assertTrue(ViewerCommand.HIDE_HUD.hud());
        assertFalse(ViewerCommand.SHOW_HUD.jumps());
        for (ViewerCommand order : new ViewerCommand[] {ViewerCommand.PLAY_PAUSE,
                ViewerCommand.PLAY, ViewerCommand.PAUSE, ViewerCommand.STOP,
                ViewerCommand.BACK, ViewerCommand.FORWARD}) {
            assertFalse(order.hud());
        }
        ViewerKeys keys = new ViewerKeys();
        assertTrue(keys.due(ViewerCommand.SHOW_HUD, 0, 1_000));
        assertFalse(keys.due(ViewerCommand.SHOW_HUD, 3, 1_200));
    }

    @Test public void aPauseKeyHeldDownPausesOnce() {
        ViewerKeys keys = new ViewerKeys();
        assertTrue(keys.due(ViewerCommand.PLAY_PAUSE, 0, 1_000));
        assertFalse(keys.due(ViewerCommand.PLAY_PAUSE, 1, 1_400));
        assertFalse(keys.due(ViewerCommand.PLAY_PAUSE, 30, 2_850));
        assertFalse(keys.due(ViewerCommand.STOP, 1, 3_000));
        assertFalse(keys.due(ViewerCommand.PAUSE, 2, 3_000));
        assertTrue(keys.due(ViewerCommand.PLAY, 0, 3_000));
    }

    /** As Android repeats a key: after 400 ms, then every 50 ms. */
    @Test public void aJumpKeyHeldDownJumpsFiveTimesASecond() {
        ViewerKeys keys = new ViewerKeys();
        int jumps = 0;
        if (keys.due(ViewerCommand.FORWARD, 0, 10_000)) jumps++;
        assertEquals(1, jumps);
        int repeats = 0;
        for (long at = 10_400; at < 12_400; at += 50) {
            if (keys.due(ViewerCommand.FORWARD, ++repeats, at)) jumps++;
        }
        // The press, and ten in the two seconds of repeats.
        assertEquals(11, jumps);
    }

    /** Pressed again and again, faster than a held key jumps: each press counts. */
    @Test public void everyPressJumpsHoweverCloseToTheOneBefore() {
        ViewerKeys keys = new ViewerKeys();
        assertTrue(keys.due(ViewerCommand.BACK, 0, 5_000));
        assertTrue(keys.due(ViewerCommand.BACK, 0, 5_060));
        assertTrue(keys.due(ViewerCommand.FORWARD, 0, 5_090));
        // And the first repeat of a key comes when Android says, not later for the pace.
        assertFalse(keys.due(ViewerCommand.FORWARD, 1, 5_100));
        assertTrue(keys.due(ViewerCommand.FORWARD, 2, 5_290));
    }

    /** A focus that saw a film with this much of its HUD up, or a sound. */
    private static HudFocus focus(Hud hud, boolean sound) {
        OverlayRules rules = new OverlayRules();
        rules.at(0, PlaybackStatus.PLAYING, 0, 60_000, null, sound);
        long now = hud == Hud.MINIMAL ? 1_000 : 5_000;
        if (hud == Hud.FULL) rules.raised(now);
        HudFocus focus = new HudFocus();
        focus.seen(rules.at(now, PlaybackStatus.PLAYING, 0, 60_000, null, sound));
        return focus;
    }

    private static HudFocus focus(Hud hud) {
        return focus(hud, false);
    }

    /**
     * The full HUD of a video up, a key of the focus is the control's that has it: the
     * button pauses, right takes the focus to the bar, where left and right jump. The
     * screen takes each one, even one that gives no order.
     */
    @Test public void aKeyOfTheFocusIsTheControlsThatHasIt() {
        ViewerKeys keys = new ViewerKeys();
        HudFocus focus = focus(Hud.FULL);
        ViewerKeys.Pressed ok = keys.pressed(KeyEvent.KEYCODE_DPAD_CENTER, Hud.FULL, focus, 0,
                1_000);
        assertEquals(Arrays.asList(ViewerCommand.SHOW_HUD, ViewerCommand.PLAY_PAUSE), ok.orders);
        assertFalse(ok.system);
        ViewerKeys.Pressed right = keys.pressed(KeyEvent.KEYCODE_DPAD_RIGHT, Hud.FULL, focus, 0,
                2_000);
        assertEquals("the focus moves: no jump", Arrays.asList(ViewerCommand.SHOW_HUD),
                right.orders);
        assertFalse(right.system);
        assertEquals(HudFocus.Control.BAR, focus.focused());
        assertEquals(Arrays.asList(ViewerCommand.SHOW_HUD, ViewerCommand.FORWARD),
                keys.pressed(KeyEvent.KEYCODE_DPAD_RIGHT, Hud.FULL, focus, 0, 3_000).orders);
        assertEquals(Arrays.asList(ViewerCommand.SHOW_HUD, ViewerCommand.BACK),
                keys.pressed(KeyEvent.KEYCODE_DPAD_LEFT, Hud.FULL, focus, 0, 4_000).orders);
        ViewerKeys.Pressed okOnTheBar = keys.pressed(KeyEvent.KEYCODE_DPAD_CENTER, Hud.FULL,
                focus, 0, 5_000);
        assertEquals(Arrays.asList(ViewerCommand.SHOW_HUD), okOnTheBar.orders);
        assertFalse(okOnTheBar.system);
        keys.pressed(KeyEvent.KEYCODE_DPAD_UP, Hud.FULL, focus, 0, 6_000);
        assertEquals(Arrays.asList(ViewerCommand.SHOW_HUD, ViewerCommand.HIDE_HUD),
                keys.pressed(KeyEvent.KEYCODE_DPAD_CENTER, Hud.FULL, focus, 0, 7_000).orders);
    }

    /** Held on the bar, left and right jump at the pace of a held key, as with the HUD hidden. */
    @Test public void aJumpKeyHeldOnTheBarJumpsAtItsOwnPace() {
        ViewerKeys keys = new ViewerKeys();
        HudFocus focus = focus(Hud.FULL);
        keys.pressed(KeyEvent.KEYCODE_DPAD_RIGHT, Hud.FULL, focus, 0, 1_000);
        assertEquals(Arrays.asList(ViewerCommand.SHOW_HUD, ViewerCommand.BACK),
                keys.pressed(KeyEvent.KEYCODE_DPAD_LEFT, Hud.FULL, focus, 0, 2_000).orders);
        assertEquals(Arrays.asList(ViewerCommand.SHOW_HUD),
                keys.pressed(KeyEvent.KEYCODE_DPAD_LEFT, Hud.FULL, focus, 1, 2_050).orders);
        assertEquals(Arrays.asList(ViewerCommand.SHOW_HUD, ViewerCommand.BACK),
                keys.pressed(KeyEvent.KEYCODE_DPAD_LEFT, Hud.FULL, focus, 5, 2_250).orders);
    }

    /** The minimal HUD counts as a hidden one: its focus on the button changes no key. */
    @Test public void theFocusOfTheMinimalHudChangesNoKey() {
        ViewerKeys keys = new ViewerKeys();
        HudFocus focus = focus(Hud.MINIMAL);
        assertEquals(HudFocus.Control.PLAY, focus.focused());
        assertEquals(Arrays.asList(ViewerCommand.FORWARD),
                keys.pressed(KeyEvent.KEYCODE_DPAD_RIGHT, Hud.MINIMAL, focus, 0, 1_000).orders);
        assertEquals(HudFocus.Control.PLAY, focus.focused());
    }

    /** Over a sound, whose bar has no control, the keys of the focus do as with the HUD hidden. */
    @Test public void overASoundAKeyOfTheFocusGivesTheOrderItGivesWithTheHudHidden() {
        ViewerKeys keys = new ViewerKeys();
        HudFocus focus = focus(Hud.FULL, true);
        assertEquals(Arrays.asList(ViewerCommand.SHOW_HUD, ViewerCommand.FORWARD),
                keys.pressed(KeyEvent.KEYCODE_DPAD_RIGHT, Hud.FULL, focus, 0, 1_000).orders);
        assertEquals(Arrays.asList(ViewerCommand.SHOW_HUD, ViewerCommand.PLAY_PAUSE),
                keys.pressed(KeyEvent.KEYCODE_DPAD_CENTER, Hud.FULL, focus, 0, 2_000).orders);
        ViewerKeys.Pressed up = keys.pressed(KeyEvent.KEYCODE_DPAD_UP, Hud.FULL, focus, 0, 3_000);
        assertEquals(Arrays.asList(ViewerCommand.SHOW_HUD), up.orders);
        assertTrue("left to the system, as before", up.system);
    }
}
