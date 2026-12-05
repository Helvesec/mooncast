package tv.mooncast.receiver.media;

/**
 * Which screen shows the video or the photo a sender handed over. A screen is asked for when
 * there is something to show and none is up; it is told and let go at once when there is
 * nothing left, although it takes the system a while to take it down. What comes next then
 * gets a screen of its own instead of being left with one that is closing.
 *
 * <p>A video that replaces a video, or a photo a photo, keeps the screen that is up.
 *
 * <p>A sound without pictures shown in its card, over the other apps, needs no screen
 * ({@link Content#SOUND}): the screen it had is let go, and one that was on its way is sent
 * away when it attaches. It is still something played for whoever watches. So is a video
 * heard alone after its viewer went elsewhere: a clip over a music session uses that
 * session's card, and a recognized direct music clip uses the address-sound card. The
 * recognized music clients keep their card and presence briefly between successive clips.
 *
 * <p>Whoever watches is told when there starts being something to show and when nothing is
 * left, once each: what replaces what is shown is not a new start.
 *
 * <p>The device may take a screen from under what it shows, to sleep or to show its
 * screen saver, and give it back when it is awake again ({@link #takenByDevice}). What
 * was shown is then without a screen for a while, and that screen is still its own.
 *
 * <p>Used from the main thread only.
 *
 * @param <S> the screen of the host
 */
public final class MediaScreens<S extends MediaScreens.Screen> {
    /** What is to be seen. */
    public enum Content {
        NONE, VIDEO, PHOTO,
        /** Played without a screen: a sound in its card, or a video heard alone. */
        SOUND;

        /** What a player plays: a video, or a sound in its card. */
        public boolean played() { return this == VIDEO || this == SOUND; }
    }

    /** A screen, as far as its coming and going is concerned. */
    public interface Screen {
        /**
         * What this screen showed is over. The screen is already let go and must give its
         * surface back before it returns.
         */
        void onMediaEnded();
    }

    /** Told when there starts being something to show, and when nothing is left. */
    public interface Watcher {
        void onShowing(boolean showing);
    }

    private final Watcher watcher;
    private S attached;
    /** The screen the device took from under what is shown, until it is back or let go. */
    private S taken;
    private Content content = Content.NONE;
    /** A screen was asked for and has not attached yet; it is asked for once. */
    private boolean screenAsked;

    public MediaScreens() {
        this(showing -> { });
    }

    public MediaScreens(Watcher watcher) {
        this.watcher = watcher;
    }

    public Content content() { return content; }

    /** The screen that is up, or null. */
    public S attached() { return attached; }

    /** True while the device has the screen of what is shown. */
    public boolean taken() { return taken != null; }

    /**
     * There is something to show, or what is shown wants the screen the device took.
     *
     * @return true when a screen must be opened for it: none is up, and none is on its way
     */
    public boolean show(Content shown) {
        if (shown == Content.SOUND) {
            letGo(Content.SOUND);
            return false;
        }
        become(shown);
        if (shown == Content.NONE || attached != null || screenAsked) return false;
        screenAsked = true;
        return true;
    }

    /**
     * There is something to show while a visible scene keeps its screen. What plays may
     * turn out to be a sound shown in its card, which needs none. Whoever watches is told
     * all the same; {@link #show} asks for the screen once it is known to be wanted.
     */
    public void expect(Content shown) {
        become(shown);
    }

    /** Nothing is left to show: the screen closes and is no longer the screen of anything. */
    public void clear() {
        letGo(Content.NONE);
    }

    /** Lets the screen go, which closes, and has {@code left} played from now on. */
    private void letGo(Content left) {
        become(left);
        screenAsked = false;
        S ending = attached != null ? attached : taken;
        attached = null;
        taken = null;
        if (ending != null) ending.onMediaEnded();
    }

    /**
     * What a sender handed over to be shown cannot be: a photo this device does not read.
     * Its sender believes it on screen, so what it was to replace goes: a photo left up
     * would pass for the one the sender shows now. Something of another kind is not what
     * it was to replace, and stays.
     *
     * @return true when something was taken off the screen for it
     */
    public boolean cannotShow(Content failed) {
        if (failed == Content.NONE || content != failed) return false;
        clear();
        return true;
    }

    /**
     * A screen is up and asks what to show.
     *
     * @return false when there is nothing, in which case it has no reason to stay
     */
    public boolean attach(S shown) {
        if (content == Content.NONE || content == Content.SOUND) return false;
        S replaced = attached != null ? attached : taken;
        attached = shown;
        taken = null;
        screenAsked = false;
        if (replaced != null && replaced != shown) replaced.onMediaEnded();
        return true;
    }

    /**
     * The device took a screen from under what it showed, and what it showed stays: the
     * device sleeps, or shows its screen saver, and gives the screen back when it is
     * awake again. The screen is no longer up, and it is not let go either: it attaches
     * again when it is back, it is told when what it showed is over meanwhile, and what
     * is shown may ask for a screen before the device gives this one back
     * ({@link #show}).
     *
     * @return false for a screen that was let go already, or that showed nothing
     */
    public boolean takenByDevice(S gone) {
        if (attached != gone || content == Content.NONE) return false;
        attached = null;
        taken = gone;
        return true;
    }

    /**
     * A screen is gone.
     *
     * @param viewerLeft the viewer left it, as opposed to the screen closing by itself
     * @return true when what it showed must stop: nobody looks at it any more. Never for a
     *         screen that was already let go.
     */
    public boolean detach(S gone, boolean viewerLeft) {
        if (attached != gone) return false;
        attached = null;
        return viewerLeft && content != Content.NONE;
    }

    private void become(Content now) {
        boolean was = content != Content.NONE;
        content = now;
        boolean is = now != Content.NONE;
        if (was != is) watcher.onShowing(is);
    }
}
