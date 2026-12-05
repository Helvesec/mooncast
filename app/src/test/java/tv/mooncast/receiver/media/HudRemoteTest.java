package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import android.view.KeyEvent;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.media.HudFocus.Control;
import tv.mooncast.receiver.media.Overlay.Hud;

/**
 * The remote as the screen of a video serves it: told of each video and of each overlay
 * it draws, it gives the orders of a key and the control the focus is drawn on. The keys
 * through the presenter to the player are {@link ViewerRemoteTest}, which serves it the same.
 */
public class HudRemoteTest {
    private final HudRemote remote = new HudRemote();

    /** What is laid over a film with this much of its HUD up, paused or not. */
    private static Overlay over(Hud hud, boolean paused) {
        OverlayRules rules = new OverlayRules();
        rules.at(0, PlaybackStatus.PLAYING, 0, 60_000, null, false);
        if (hud == Hud.FULL) rules.raised(5_000);
        Overlay shown = rules.at(hud == Hud.MINIMAL ? 1_000 : 5_000,
                paused ? PlaybackStatus.PAUSED : PlaybackStatus.PLAYING, 0, 60_000, null,
                false);
        assertEquals(hud, shown.hud);
        return shown;
    }

    private ViewerKeys.Pressed press(int keyCode) {
        return remote.pressed(keyCode, 0, 0);
    }

    /**
     * With a HUD drawn, full or minimal, paused
     * or not, Back hides it and nothing else; none drawn, Back leaves the screen. Over a
     * sound, whose card is always "full", over the ring of a video that loads, and over the
     * black of the screen kept between two videos, nothing is held, and Back leaves.
     */
    @Test public void backHidesTheHudDrawnAndLeavesWithNone() {
        assertNull("nothing drawn yet", remote.back());
        remote.seen(over(Hud.MINIMAL, false));
        assertEquals(ViewerCommand.HIDE_HUD, remote.back());
        assertEquals(Hud.MINIMAL, remote.drawn());
        remote.seen(over(Hud.FULL, false));
        assertEquals(ViewerCommand.HIDE_HUD, remote.back());
        remote.seen(over(Hud.FULL, true));
        assertEquals(ViewerCommand.HIDE_HUD, remote.back());
        remote.seen(over(Hud.HIDDEN, false));
        assertNull("the HUD hidden, Back leaves", remote.back());

        remote.seen(new OverlayRules().at(0, PlaybackStatus.PLAYING, 0, 200_000, "Sinnerman",
                true));
        assertNull("a sound has no HUD to hide", remote.back());
        remote.seen(over(Hud.FULL, false));
        remote.video();
        assertNull("a video to show anew", remote.back());
        OverlayRules loading = new OverlayRules();
        loading.at(0, PlaybackStatus.LOADING, 0, 0, null, false);
        remote.seen(loading.at(800, PlaybackStatus.LOADING, 0, 0, null, false));
        assertNull("the ring alone", remote.back());
        remote.seen(Overlay.keptDark());
        assertNull(remote.back());
        remote.seen(Overlay.keptWaiting());
        assertNull(remote.back());
    }

    /** Back keeps nothing up: the HUD it hides is hidden, and the next Back leaves. */
    @Test public void theSecondBackLeaves() {
        OverlayRules rules = new OverlayRules();
        rules.at(0, PlaybackStatus.PLAYING, 0, 60_000, null, false);
        rules.raised(5_000);
        remote.seen(rules.at(5_000, PlaybackStatus.PLAYING, 0, 60_000, null, false));
        ViewerCommand first = remote.back();
        assertEquals(ViewerCommand.HIDE_HUD, first);
        rules.asked(first, 5_100);
        remote.seen(rules.at(5_100, PlaybackStatus.PLAYING, 100, 60_000, null, false));
        assertNull(remote.back());
        assertFalse("Back keeps no HUD up", ViewerKeys.keepsUp(KeyEvent.KEYCODE_BACK, Hud.FULL));
    }

    /** The full HUD drawn, the focus is on its button and OK there pauses, the HUD kept up. */
    @Test public void okOnTheButtonOfTheHudDrawnKeepsItUpAndPauses() {
        remote.seen(over(Hud.FULL, false));
        assertEquals(Control.PLAY, remote.focused());
        ViewerKeys.Pressed pressed = press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(Arrays.asList(ViewerCommand.SHOW_HUD, ViewerCommand.PLAY_PAUSE),
                pressed.orders);
        assertFalse(pressed.system);
        assertEquals(Control.PLAY, remote.focused());
    }

    /** The keys of the focus move it in the HUD drawn, and it stays where they took it. */
    @Test public void theFocusStaysWhereTheKeysTookItWhileTheHudIsDrawn() {
        remote.seen(over(Hud.FULL, false));
        assertEquals(Collections.singletonList(ViewerCommand.SHOW_HUD),
                press(KeyEvent.KEYCODE_DPAD_RIGHT).orders);
        assertEquals(Control.BAR, remote.focused());
        remote.seen(over(Hud.FULL, false));
        assertEquals(Control.BAR, remote.focused());
        remote.seen(over(Hud.HIDDEN, false));
        assertNull("no HUD, no focus", remote.focused());
    }

    /**
     * A key acts on the HUD the screen draws: the full HUD drawn, OK is the focus's; nothing
     * drawn, over a video that starts or once the screen was told the HUD went, it pauses.
     */
    @Test public void aKeyActsOnTheHudTheScreenDraws() {
        assertEquals(Collections.singletonList(ViewerCommand.PLAY_PAUSE),
                press(KeyEvent.KEYCODE_DPAD_CENTER).orders);
        remote.seen(over(Hud.FULL, false));
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertEquals("OK on the bar does nothing but keep the HUD up",
                Collections.singletonList(ViewerCommand.SHOW_HUD),
                press(KeyEvent.KEYCODE_DPAD_CENTER).orders);
        remote.seen(over(Hud.HIDDEN, false));
        assertEquals(Collections.singletonList(ViewerCommand.PLAY_PAUSE),
                press(KeyEvent.KEYCODE_DPAD_CENTER).orders);
        remote.seen(over(Hud.FULL, false));
        remote.video();
        assertEquals("the next video has nothing drawn over it yet",
                Collections.singletonList(ViewerCommand.FORWARD),
                press(KeyEvent.KEYCODE_DPAD_RIGHT).orders);
    }

    /**
     * A video that follows another, whose sender hands it over paused, has its full HUD at
     * once: that HUD rises anew, on its button, not where the focus was over the last one.
     */
    @Test public void theHudOfTheNextVideoRisesOnItsButton() {
        remote.seen(over(Hud.FULL, true));
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertEquals(Control.BAR, remote.focused());
        remote.video();
        assertNull("nothing is laid over the next video yet", remote.focused());
        remote.seen(over(Hud.FULL, true));
        assertEquals(Control.PLAY, remote.focused());
    }

    /**
     * A sound keeps its card, the full HUD of a sound, which has no control: a touch of
     * where the button or the bar of a video would be gives it no order and moves nothing.
     */
    @Test public void aTouchOfTheBarOfASoundWorksNothing() {
        OverlayRules rules = new OverlayRules();
        rules.at(0, PlaybackStatus.PLAYING, 0, 60_000, null, true);
        rules.raised(5_000);
        Overlay sound = rules.at(5_000, PlaybackStatus.PLAYING, 0, 60_000, null, true);
        assertEquals(Hud.FULL, sound.hud);
        remote.seen(sound);
        for (HudTouch.Target touched : HudTouch.Target.values()) {
            HudTouch.Touched done = remote.touched(touched);
            assertEquals(Collections.singletonList(ViewerCommand.SHOW_HUD), done.orders);
            assertFalse(done.moves);
        }
    }

    /**
     * A touch acts on the HUD the screen draws, as a key does: the full HUD drawn, its
     * button pauses; drawn no more, the same touch raises it.
     */
    @Test public void aTouchActsOnTheHudTheScreenDraws() {
        remote.seen(over(Hud.FULL, false));
        assertEquals(Arrays.asList(ViewerCommand.SHOW_HUD, ViewerCommand.PLAY_PAUSE),
                remote.touched(HudTouch.Target.PLAY).orders);
        remote.seen(over(Hud.HIDDEN, false));
        assertEquals(Collections.singletonList(ViewerCommand.SHOW_HUD),
                remote.touched(HudTouch.Target.PLAY).orders);
        remote.seen(over(Hud.FULL, false));
        remote.video();
        assertEquals("the next video has nothing drawn over it yet",
                Collections.singletonList(ViewerCommand.SHOW_HUD),
                remote.touched(HudTouch.Target.HIDE).orders);
    }
}
