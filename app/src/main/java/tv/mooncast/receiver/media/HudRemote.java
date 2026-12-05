package tv.mooncast.receiver.media;

import tv.mooncast.receiver.media.Overlay.Hud;

/**
 * The remote over the screen of a video, as that screen serves it: the keys of
 * {@link ViewerKeys} and the focus of {@link HudFocus} together, told of each video the
 * screen is to show and of each overlay it draws. A key pressed gives the orders to carry
 * out, and the control that then has the focus is the one the screen draws it on. The
 * screen is wiring only: what it does is tested here without Android. Not thread-safe:
 * the keys and the overlays of a screen come on its one thread.
 *
 * <p>A key acts on the HUD the screen draws, the one it was last told of: the rules of the
 * overlay count its time to the millisecond, the screen is told of its end at the next
 * reading of the player, up to a quarter of a second later. A key pressed meanwhile, the
 * full HUD and its focus still drawn, is one of the focus, and keeps that HUD up anew.
 */
public final class HudRemote {
    private final ViewerKeys keys = new ViewerKeys();
    private final HudFocus focus = new HudFocus();
    /** How much of the HUD the screen draws now. */
    private Hud drawn = Hud.HIDDEN;

    /** A video is to be shown: nothing is laid over it yet, and its HUD rises anew. */
    public void video() {
        drawn = Hud.HIDDEN;
        focus.cleared();
    }

    /** The screen draws {@code shown} over the video now. */
    public void seen(Overlay shown) {
        drawn = shown.hud;
        focus.seen(shown);
    }

    /** The measured orientation of the choices, before routing a key. */
    public void choicesOnRow(boolean onRow) { focus.choicesOnRow(onRow); }

    /**
     * A key that went down, or that repeats because it is held, over the HUD the screen
     * draws: see {@link ViewerKeys#pressed}.
     */
    public ViewerKeys.Pressed pressed(int keyCode, int repeats, long atMs) {
        return keys.pressed(keyCode, drawn, focus, repeats, atMs);
    }

    /**
     * A touch of the screen that reached {@code touched} of the HUD it draws: see
     * {@link HudTouch#tapped}.
     */
    public HudTouch.Touched touched(HudTouch.Target touched) {
        return HudTouch.tapped(drawn, focus.held(), touched);
    }

    /**
     * Back, by the interaction rule on 20 November 2026: a HUD of a video drawn, full or
     * minimal, Back hides it and does nothing else, the video going on; with none, Back
     * leaves the screen, and this answers null. Over a sound, whose card has no control, and
     * over the black of a screen kept between two videos, nothing is held: Back leaves.
     */
    public ViewerCommand back() {
        return focus.held() ? ViewerCommand.HIDE_HUD : null;
    }

    /** How much of the HUD the screen draws now, for the journal. */
    public Hud drawn() { return drawn; }

    /** The control the screen draws the focus on, or null for none. */
    public HudFocus.Control focused() {
        return focus.focused();
    }
}
