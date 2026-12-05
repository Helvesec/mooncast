package tv.mooncast.receiver.media;

/**
 * What the viewer tells a video played from its address to do, on the receiver itself:
 * with a key of its remote ({@link ViewerKeys}), or through the media session of the
 * device, which is how an assistant and a remote that is not the screen's speak to it.
 * Whichever way an order comes it is carried out the same way. Two of them are not for
 * the video but for the HUD laid over it ({@link #hud}).
 */
public enum ViewerCommand {
    /** Pause a video that moves, go on with one that is paused: one key for both. */
    PLAY_PAUSE,
    /** Go on; nothing for a video that moves already. */
    PLAY,
    /** Pause; nothing for a video that is paused already. */
    PAUSE,
    /** End the video, as leaving its screen does. */
    STOP,
    /** Jump back: see {@link Jumps}. */
    BACK,
    /** Jump on. */
    FORWARD,
    /**
     * Raise the full HUD, or keep it up for a while more: see {@link OverlayRules}. The
     * video is not told anything, nor its sender.
     */
    SHOW_HUD,
    /** Hide the HUD, even over a pause; the video is not told anything either. */
    HIDE_HUD;

    /** True for the two orders that a key held down gives again and again. */
    public boolean jumps() { return this == BACK || this == FORWARD; }

    /** True for the two orders that are the HUD's and not the video's. */
    public boolean hud() { return this == SHOW_HUD || this == HIDE_HUD; }
}
