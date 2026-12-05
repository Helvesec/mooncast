package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.media.HudFocus.Control;
import tv.mooncast.receiver.media.Overlay.Hud;

/**
 * Which control of the HUD of a video has the focus, and what each key of the focus does
 * with it: the table of {@link HudFocus}, one line of it per test, as focus moves among the
 * arrow, the round button and the bar.
 */
public class HudFocusTest {
    private static final int UP = KeyEvent.KEYCODE_DPAD_UP;
    private static final int DOWN = KeyEvent.KEYCODE_DPAD_DOWN;
    private static final int LEFT = KeyEvent.KEYCODE_DPAD_LEFT;
    private static final int RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT;
    private static final int OK = KeyEvent.KEYCODE_DPAD_CENTER;
    private static final int ENTER = KeyEvent.KEYCODE_ENTER;

    /** What is laid over a film with this much of its HUD up, or over a sound. */
    private static Overlay over(Hud hud, boolean sound) {
        OverlayRules rules = new OverlayRules();
        // A video that starts shows the minimal HUD for 2 s.
        rules.at(0, PlaybackStatus.PLAYING, 0, 60_000, null, sound);
        long now = hud == Hud.MINIMAL ? 1_000 : 5_000;
        if (hud == Hud.FULL) rules.raised(now);
        Overlay shown = rules.at(now, PlaybackStatus.PLAYING, 0, 60_000, null, sound);
        assertEquals(sound ? Hud.FULL : hud, shown.hud);
        return shown;
    }

    private static Overlay over(Hud hud) {
        return over(hud, false);
    }

    /** A focus on {@code control}, the full HUD up. */
    private static HudFocus on(Control control) {
        HudFocus focus = new HudFocus();
        focus.seen(over(Hud.FULL));
        if (control == Control.HIDE) focus.key(UP);
        if (control == Control.BAR) focus.key(RIGHT);
        assertEquals(control, focus.focused());
        return focus;
    }

    /** The key gives no order and leaves the focus where it was, or takes it to {@code to}. */
    private static void moves(Control from, int key, Control to) {
        HudFocus focus = on(from);
        assertNull(focus.key(key));
        assertEquals(to, focus.focused());
    }

    @Test public void theButtonHasTheFocusWhenTheHudRises() {
        HudFocus focus = new HudFocus();
        assertNull("no HUD, no focus", focus.focused());
        focus.seen(over(Hud.HIDDEN));
        assertNull(focus.focused());
        focus.seen(over(Hud.FULL));
        assertEquals(Control.PLAY, focus.focused());
        assertTrue(focus.held());
    }

    /** The minimal HUD of the reference layout has its button focused as well. */
    @Test public void theButtonHasTheFocusOfTheMinimalHud() {
        HudFocus focus = new HudFocus();
        focus.seen(over(Hud.MINIMAL));
        assertEquals(Control.PLAY, focus.focused());
    }

    /** The focus stays where the viewer took it while the HUD stays up, and not further. */
    @Test public void theFocusStaysWhileTheHudIsUpAndGoesBackToTheButtonWhenItRisesAgain() {
        HudFocus focus = on(Control.BAR);
        focus.seen(over(Hud.FULL));
        assertEquals(Control.BAR, focus.focused());
        focus.seen(over(Hud.HIDDEN));
        assertNull(focus.focused());
        assertFalse(focus.held());
        focus.seen(over(Hud.FULL));
        assertEquals(Control.PLAY, focus.focused());
    }

    /** Raised from its minimal look, by up or down, the full HUD gives the button the focus. */
    @Test public void theFullHudRaisedOverTheMinimalOneGivesTheButtonTheFocus() {
        HudFocus focus = on(Control.HIDE);
        focus.seen(over(Hud.MINIMAL));
        focus.seen(over(Hud.FULL));
        assertEquals(Control.PLAY, focus.focused());
    }

    /** What the screen showed is gone: the next HUD, full or not, rises with a new focus. */
    @Test public void aClearedScreenForgetsTheFocus() {
        HudFocus focus = on(Control.BAR);
        focus.cleared();
        assertNull(focus.focused());
        focus.seen(over(Hud.FULL));
        assertEquals(Control.PLAY, focus.focused());
    }

    @Test public void tableOkOnTheButtonPausesOrGoesOn() {
        assertEquals(ViewerCommand.PLAY_PAUSE, on(Control.PLAY).key(OK));
        assertEquals(ViewerCommand.PLAY_PAUSE, on(Control.PLAY).key(ENTER));
    }

    @Test public void tableRightOnTheButtonGoesToTheBar() {
        moves(Control.PLAY, RIGHT, Control.BAR);
    }

    @Test public void tableUpOnTheButtonGoesToTheArrow() {
        moves(Control.PLAY, UP, Control.HIDE);
    }

    /** Down goes to the buttons of the sound and the captions in the reference layout: none takes it here. */
    @Test public void tableLeftAndDownOnTheButtonGoNowhere() {
        moves(Control.PLAY, LEFT, Control.PLAY);
        moves(Control.PLAY, DOWN, Control.QUALITY);
    }

    /** The bar takes left and right for itself. */
    @Test public void tableLeftAndRightOnTheBarJumpTenSeconds() {
        HudFocus focus = on(Control.BAR);
        assertEquals(ViewerCommand.BACK, focus.key(LEFT));
        assertEquals(ViewerCommand.FORWARD, focus.key(RIGHT));
        assertEquals(Control.BAR, focus.focused());
    }

    /** Its click does nothing (the reference layout, an empty one). */
    @Test public void tableOkOnTheBarDoesNothing() {
        moves(Control.BAR, OK, Control.BAR);
        moves(Control.BAR, ENTER, Control.BAR);
    }

    @Test public void tableUpOnTheBarGoesToTheArrow() {
        moves(Control.BAR, UP, Control.HIDE);
    }

    @Test public void tableDownOnTheBarGoesNowhere() {
        moves(Control.BAR, DOWN, Control.QUALITY);
    }

    /** The arrow hides the HUD, even over a pause (the reference layout, hideHud). */
    @Test public void tableOkOnTheArrowHidesTheHud() {
        assertEquals(ViewerCommand.HIDE_HUD, on(Control.HIDE).key(OK));
        assertEquals(ViewerCommand.HIDE_HUD, on(Control.HIDE).key(ENTER));
    }

    @Test public void tableDownFromTheArrowGoesToTheButton() {
        moves(Control.HIDE, DOWN, Control.PLAY);
    }

    /** Right goes to Information in the reference layout, which is not here; nothing is above or left. */
    @Test public void tableUpLeftAndRightOnTheArrowGoNowhere() {
        moves(Control.HIDE, UP, Control.HIDE);
        moves(Control.HIDE, LEFT, Control.HIDE);
        moves(Control.HIDE, RIGHT, Control.HIDE);
    }

    /** A sound keeps its card, which has no control: nothing has the focus over it. */
    @Test public void theBarOfASoundHoldsNoFocus() {
        HudFocus focus = new HudFocus();
        focus.seen(over(Hud.FULL, true));
        assertNull(focus.focused());
        assertFalse(focus.held());
    }
    @Test public void choiceNavigationChangesWithTheMeasuredOrientation() {
        HudFocus focus = on(Control.PLAY);
        focus.choicesOnRow(true);
        focus.key(DOWN);
        assertEquals(Control.QUALITY, focus.focused());
        focus.key(RIGHT);
        assertEquals(Control.AUDIO, focus.focused());
        focus.key(RIGHT);
        assertEquals(Control.SUBTITLES, focus.focused());
        focus.key(UP);
        assertEquals(Control.PLAY, focus.focused());
        focus.key(DOWN);
        focus.choicesOnRow(false);
        focus.key(DOWN);
        assertEquals(Control.AUDIO, focus.focused());
        focus.key(RIGHT);
        assertEquals(Control.AUDIO, focus.focused());
        focus.key(UP);
        assertEquals(Control.QUALITY, focus.focused());
    }

}
