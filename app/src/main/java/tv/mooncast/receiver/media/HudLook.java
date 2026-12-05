package tv.mooncast.receiver.media;

import tv.mooncast.receiver.media.Overlay.Hud;

/**
 * What the HUD of a video shows at one moment, which its screen applies whole and decides
 * nothing: the controls of the full HUD, the button and the line of the minimal one, the
 * veil both lay, and which of them shows the focus. Immutable.
 *
 * <ul>
 * <li>The full HUD has its veil and its controls, the minimal one its button and its line
 * over the same veil; one at a time, and none over a sound, which
 * keeps its card ({@link Overlay#videoHudState}).</li>
 * <li>The focus shows on the control of the full HUD that has it; the minimal HUD has its
 * button alone, which shows it when the button has it. With no
 * HUD up, nothing shows it.</li>
 * <li>Once cleared, nothing shows until an overlay says otherwise.</li>
 * </ul>
 */
public final class HudLook {
    /** Nothing: the picture alone, as before the first overlay and after a clear. */
    public static final HudLook NONE = new HudLook(Hud.HIDDEN, null);

    private final Hud hud;
    private final HudFocus.Control focused;

    private HudLook(Hud hud, HudFocus.Control focused) {
        this.hud = hud;
        this.focused = focused;
    }

    /** The same look over a video now overlaid with {@code shown}. */
    public HudLook shown(Overlay shown) {
        return new HudLook(shown.videoHudState(), focused);
    }

    /** The same look with the focus on {@code control}, or on none for null. */
    public HudLook focused(HudFocus.Control control) {
        return new HudLook(hud, control);
    }

    /** The full HUD is up: its veil, its title, its controls. */
    public boolean full() { return hud == Hud.FULL; }

    /** The minimal HUD is up: its button and its line, over the veil. */
    public boolean minimal() { return hud == Hud.MINIMAL; }

    /** The control of the full HUD that shows the focus, or null. */
    public HudFocus.Control fullFocus() { return full() ? focused : null; }

    /** The button of the minimal HUD shows the focus. */
    public boolean minimalFocused() { return minimal() && focused == HudFocus.Control.PLAY; }

    @Override public String toString() {
        return hud + (focused == null ? "" : ", the focus on " + focused);
    }
}
