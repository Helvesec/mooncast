package tv.mooncast.receiver.music;

/**
 * Whether the viewer of a screen went elsewhere, from what the system tells that screen.
 *
 * <p>The system tells a screen when its viewer brings something else to the front, as
 * Home does, and not what came. What came may take the place of the screen, which is then
 * hidden: its viewer left it. It may also only cover it, as the settings panel of a
 * television does, and go again: the screen is in front again without having been hidden,
 * and its viewer is before it. What the system said counts until then and no longer.
 * Kept beyond, it made a television that went to sleep later on close a screen nobody had
 * left.
 */
public final class ViewerElsewhere {
    private boolean told;

    /** The system says the viewer brings something else to the front. */
    public void onLeaveHint() {
        told = true;
    }

    /** The screen is before its viewer: shown again, or in front again of what covered it. */
    public void onBeforeViewer() {
        told = false;
    }

    /** Asked when the screen is hidden: true when its viewer went elsewhere. */
    public boolean wentElsewhere() {
        return told;
    }
}
