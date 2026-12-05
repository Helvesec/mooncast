package tv.mooncast.receiver.media;

import android.view.KeyEvent;
import tv.mooncast.receiver.media.Overlay.Hud;

/**
 * Which control of the HUD of a video has the focus, and what a key of the focus does with
 * it ({@link ViewerKeys.Role#FOCUS}): the arrow that hides the HUD, the round button and the
 * bar, and the choices below it. The
 * button has the focus each time a HUD rises,
 * and keeps it while the HUD stays up. The focus moves as the search of Compose moves it in
 * the reference layout among the playback controls; the choices follow their measured row.
 * Their list controller handles OK without issuing a playback command.
 *
 * <table>
 * <tr><th>Focus</th><th>OK, Enter</th><th>Left</th><th>Right</th><th>Up</th><th>Down</th></tr>
 * <tr><td>Arrow</td><td>hide the HUD</td><td>-</td><td>-</td><td>-</td><td>button</td></tr>
 * <tr><td>Button</td><td>pause or go on</td><td>-</td><td>bar</td><td>arrow</td><td>quality</td></tr>
 * <tr><td>Bar</td><td>-</td><td>jump 10 s back</td><td>jump 10 s on</td><td>arrow</td>
 * <td>quality</td></tr>
 * <tr><td>Choices in a row</td><td>open list</td><td>previous choice</td>
 * <td>next choice</td><td>button</td><td>-</td></tr>
 * <tr><td>Stacked choices</td><td>open list</td><td>-</td><td>-</td>
 * <td>previous control</td><td>next choice</td></tr>
 * </table>
 *
 * <p>A sound keeps its card, which has no control: nothing has the focus over it. The screen
 * draws the focus where this says. Not thread-safe: the keys and the overlays of a screen
 * come on its one thread.
 */
public final class HudFocus {
    /** A control of the HUD that takes the focus. */
    public enum Control {
        /** The arrow at the top on the left that hides the HUD. */
        HIDE,
        /** The round button that pauses and goes on. */
        PLAY,
        /** The bar of progress, which jumps. */
        BAR, QUALITY, AUDIO, SUBTITLES, SPEED
    }

    private Control focused = Control.PLAY;
    private Hud hud = Hud.HIDDEN;
    private boolean controls;
    private boolean choicesOnRow;
    private boolean speedAvailable;

    /** The orientation actually measured from the current choice labels. */
    public void choicesOnRow(boolean onRow) { choicesOnRow = onRow; }

    /**
     * What is laid over the video now: a HUD that rises, or that turns full, gives the
     * button the focus.
     */
    public void seen(Overlay shown) {
        controls = !shown.sound;
        speedAvailable = shown.speed > 0;
        if (!speedAvailable && focused == Control.SPEED) focused = Control.SUBTITLES;
        if (shown.hud != hud && shown.hud != Hud.HIDDEN) focused = Control.PLAY;
        hud = shown.hud;
    }

    /** Nothing is laid over the screen any more: the next HUD rises anew. */
    public void cleared() {
        hud = Hud.HIDDEN;
    }

    /** The control that has the focus, or null when no control of the HUD is on the screen. */
    public Control focused() {
        return held() ? focused : null;
    }

    /** A control of the HUD is on the screen and has the focus. */
    public boolean held() {
        return controls && hud != Hud.HIDDEN;
    }

    /**
     * A key of the focus, the full HUD up: the order the control with the focus gives for
     * it, or null when the key moves the focus, or does nothing, which the table says.
     */
    public ViewerCommand key(int keyCode) {
        boolean choice = focused == Control.QUALITY || focused == Control.AUDIO
                || focused == Control.SUBTITLES || focused == Control.SPEED;
        if (choicesOnRow && choice) {
            switch (keyCode) {
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    focused = previousChoice();
                    return null;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    focused = nextChoice();
                    return null;
                case KeyEvent.KEYCODE_DPAD_UP:
                    focused = Control.PLAY;
                    return null;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    return null;
                default:
                    break;
            }
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                return focused == Control.HIDE ? ViewerCommand.HIDE_HUD
                        : focused == Control.PLAY ? ViewerCommand.PLAY_PAUSE : null;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return focused == Control.BAR ? ViewerCommand.BACK : null;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (focused == Control.BAR) return ViewerCommand.FORWARD;
                if (focused == Control.PLAY) focused = Control.BAR;
                return null;
            case KeyEvent.KEYCODE_DPAD_UP:
                focused = focused == Control.QUALITY ? Control.PLAY
                        : choice ? previousChoice() : Control.HIDE;
                return null;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                focused = focused == Control.HIDE ? Control.PLAY
                        : focused == Control.PLAY || focused == Control.BAR ? Control.QUALITY
                        : nextChoice();
                return null;
            default:
                return null;
        }
    }

    private Control previousChoice() {
        return switch (focused) {
            case SPEED -> Control.SUBTITLES;
            case SUBTITLES -> Control.AUDIO;
            default -> Control.QUALITY;
        };
    }

    private Control nextChoice() {
        return switch (focused) {
            case QUALITY -> Control.AUDIO;
            case AUDIO -> Control.SUBTITLES;
            case SUBTITLES -> speedAvailable ? Control.SPEED : Control.SUBTITLES;
            default -> focused;
        };
    }
}
