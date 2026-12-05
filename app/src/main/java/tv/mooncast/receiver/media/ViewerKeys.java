package tv.mooncast.receiver.media;

import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import tv.mooncast.receiver.media.Overlay.Hud;

/**
 * The keys of the remote while a video played from its address is on the screen: what
 * each one does, by how much of the HUD is up, which order it gives, and how often a key
 * held down gives it again. The table is the reference layout's ({@code PlayerSession.onKeyDown}),
 * the stop key and Back of the receiver kept; the minimal HUD counts as a hidden one.
 * A fresh jump moves ten seconds; a held key accelerates with {@link SeekRhythm}.
 *
 * <table>
 * <tr><th>Key</th><th>HUD hidden or minimal</th><th>Full HUD</th></tr>
 * <tr><td>Centre of the pad, Enter</td><td>pause or go on</td><td>the focus's</td></tr>
 * <tr><td>Left, right</td><td>jump 10 s back, on</td><td>the focus's</td></tr>
 * <tr><td>Up, down</td><td>raise the full HUD</td><td>the focus's</td></tr>
 * <tr><td>Play/pause, play, pause</td><td>pause, go on</td><td>the same</td></tr>
 * <tr><td>Rewind, fast forward, skips</td><td>jump 10 s back, on</td><td>the same</td></tr>
 * <tr><td>Stop</td><td>end the video</td><td>the same</td></tr>
 * <tr><td>Back, the volume, any other</td><td>the system's</td><td>the same</td></tr>
 * </table>
 *
 * <p>Back given to the system, the screen hides the HUD that is up with it, minimal or full,
 * and leaves only with none ({@link HudRemote#back}).
 *
 * <p>The focus is on the round button when the HUD rises; where the keys of the focus
 * take it, and what they do there, is the table of {@link HudFocus}.
 *
 * <p>Every key but Back pressed while the full HUD is up keeps it up
 * {@link OverlayRules#FULL_LINGERS_MS} more ({@link #keepsUp}). A remote with one key to
 * play and one to pause has each do its own thing only: its pause key held or pressed
 * twice never starts the video again.
 *
 * <p>A key held down repeats some twenty times a second on Android. A jump at each
 * would cross an hour in eighteen seconds, with no time to see where one is, and ask the
 * player for twenty moves a second. A held key jumps every {@link #HELD_JUMP_EVERY_MS}:
 * its step grows with the held duration. The other orders are given once,
 * however long their key is held. Not thread-safe: the keys of one screen come on one
 * thread.
 */
public final class ViewerKeys {
    /** How long a key held down leaves between two jumps. */
    public static final long HELD_JUMP_EVERY_MS = 200;

    /** What a key does over the video. */
    public enum Role {
        /** It gives the video the order {@link #of} says. */
        ORDER,
        /** It raises the full HUD. */
        RAISE,
        /** It moves the focus among what the HUD has, or works what has the focus. */
        FOCUS,
        /** It is not the video's: Back leaves it, the volume keys are the device's. */
        SYSTEM
    }

    /** When the last jump was given; none yet when {@link #jumped} is false. */
    private long lastJumpAtMs;
    private boolean jumped;
    private final SeekRhythm rhythm = new SeekRhythm();

    /** What a key does with this much of the HUD up: the table above. */
    public static Role role(int keyCode, Hud hud) {
        boolean up = hud == Hud.FULL;
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return up ? Role.FOCUS : Role.RAISE;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                return up ? Role.FOCUS : Role.ORDER;
            default:
                return of(keyCode) != null ? Role.ORDER : Role.SYSTEM;
        }
    }

    /**
     * What the screen carries out for a key with this much of the HUD up and no control of
     * it on the screen: the order the key gives, {@link ViewerCommand#SHOW_HUD} for one
     * that raises the HUD, or null for a key it leaves to the system. The full HUD of a
     * sound, its bar, has no control: a key of the focus gives there the order it gives
     * with the HUD hidden; up and down are left to the system. Over a video the control
     * with the focus says what a key of the focus does ({@link HudFocus}).
     */
    public static ViewerCommand given(int keyCode, Hud hud) {
        switch (role(keyCode, hud)) {
            case ORDER:
            case FOCUS:
                return of(keyCode);
            case RAISE:
                return ViewerCommand.SHOW_HUD;
            default:
                return null;
        }
    }

    /**
     * What the screen does with a key that went down, or that repeats because it is held,
     * with this much of the HUD up: the full HUD kept up ({@link #keepsUp}), then the
     * order the key gives when it is {@link #due}. A key of the focus is the control's that
     * has it ({@link HudFocus#key}), which moves the focus or gives its order; the screen
     * takes it even when it does neither. Without a control on the screen it gives the
     * order of {@link #given}.
     *
     * @param focus where the focus is among the controls of the HUD on the screen
     * @param repeats as for {@link #due}
     * @param atMs as for {@link #due}
     */
    public Pressed pressed(int keyCode, Hud hud, HudFocus focus, int repeats, long atMs) {
        List<ViewerCommand> orders = new ArrayList<>(2);
        ViewerCommand physical = of(keyCode);
        if (physical != null && physical.jumps()) rhythm.press(repeats, atMs);
        if (keepsUp(keyCode, hud)) orders.add(ViewerCommand.SHOW_HUD);
        boolean focused = role(keyCode, hud) == Role.FOCUS && focus.held();
        ViewerCommand order = focused ? focus.key(keyCode) : given(keyCode, hud);
        if (order != null && due(order, repeats, atMs)) orders.add(order);
        return new Pressed(orders, order == null && !focused, heldMs());
    }

    /** What the screen does with one key: see {@link #pressed}. */
    public static final class Pressed {
        /** The orders to carry out, in turn: none, one or two. */
        public final List<ViewerCommand> orders;
        /** The key is the system's once they are carried out: Back, the volume. */
        public final boolean system;
        /** Duration of the current hold on the event clock; zero for a fresh press. */
        public final long heldMs;

        Pressed(List<ViewerCommand> orders, boolean system, long heldMs) {
            this.orders = Collections.unmodifiableList(orders);
            this.system = system;
            this.heldMs = heldMs;
        }
    }

    public long heldMs() { return rhythm.heldMs(); }

    /** Whether a key keeps the full HUD up for its time anew: any key but Back, which leaves. */
    public static boolean keepsUp(int keyCode, Hud hud) {
        return hud == Hud.FULL && keyCode != KeyEvent.KEYCODE_BACK;
    }

    /**
     * The order a key gives the video when it gives one, or null for a key that gives
     * none: the media session of the device reads the keys of other remotes so.
     */
    public static ViewerCommand of(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
            case KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD:
                return ViewerCommand.BACK;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
            case KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD:
                return ViewerCommand.FORWARD;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                return ViewerCommand.PLAY_PAUSE;
            case KeyEvent.KEYCODE_MEDIA_PLAY:
                return ViewerCommand.PLAY;
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
                return ViewerCommand.PAUSE;
            case KeyEvent.KEYCODE_MEDIA_STOP:
                return ViewerCommand.STOP;
            default:
                return null;
        }
    }

    /**
     * Whether an order is to be carried out for a key that went down, or that repeats
     * because it is held.
     *
     * @param repeats how many times the key has repeated since it went down; 0 when it
     *        just did
     * @param atMs the time of the key, on any clock that does not go back
     */
    public boolean due(ViewerCommand order, int repeats, long atMs) {
        if (!order.jumps()) return repeats == 0;
        rhythm.press(repeats, atMs);
        if (repeats > 0 && jumped && atMs - lastJumpAtMs < HELD_JUMP_EVERY_MS) return false;
        jumped = true;
        lastJumpAtMs = atMs;
        return true;
    }
}
