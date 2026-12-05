package tv.mooncast.receiver;

/**
 * Which mirror screen shows the session in progress. A session gets a screen when it has
 * pictures to show, not before: a session that only carries sound, a Mac that plays its music
 * here, is heard from the service and leaves on screen whatever was there.
 *
 * <p>A screen belongs to one session: when the session ends the screen is told and let go at
 * once, although it takes the system a while to take it down. A session that opens in the
 * meantime then gets a screen of its own instead of being left with one that is closing.
 *
 * <p>While a video or a photo of its own sender covers the session ({@link ScreenLoan}), the
 * screen of the session waits under the media screen instead of closing, and no screen is
 * opened for the session: it would come in front of what covers it. When the screen is the
 * session's again, the one that waited comes back in front, or one is opened.
 *
 * <p>Used from the main thread only.
 */
final class SessionScreen {
    private ReceiverService.Screen attached;
    private boolean inSession;
    /** A screen was asked for in this session; it is asked for once. */
    private boolean screenAsked;
    private int pictureWidth;
    private int pictureHeight;
    /** The screen of the session is lent to what its own sender shows over it. */
    private boolean lent;
    /** The attached screen is no longer visible: it waits under what covers the session. */
    private boolean under;

    /** A session opened, or took over from another one; it has shown no picture yet. */
    void onSessionOpened() {
        inSession = true;
        lent = false;
        under = false;
        screenAsked = false;
        pictureWidth = 0;
        pictureHeight = 0;
    }

    /** The session ended: its screen closes and is no longer the screen of anything. */
    void onSessionClosed() {
        inSession = false;
        lent = false;
        under = false;
        ReceiverService.Screen ending = attached;
        attached = null;
        if (ending != null) ending.onSessionEnded();
    }

    /**
     * A screen is up and asks for the session.
     *
     * @return false when no session is in progress, in which case it has no reason to stay
     */
    boolean attach(ReceiverService.Screen shown) {
        if (!inSession) return false;
        attached = shown;
        under = false;
        if (pictureWidth > 0) shown.onPictureSize(pictureWidth, pictureHeight);
        return true;
    }

    /**
     * A screen is gone.
     *
     * @param userLeft the user left it, as opposed to the screen closing by itself
     * @return true when the session must end: a sender must not keep streaming to a screen
     *         nobody looks at. Never for a screen that was already let go.
     */
    boolean detach(ReceiverService.Screen gone, boolean userLeft) {
        if (attached != gone) return false;
        attached = null;
        under = false;
        return userLeft && inSession;
    }

    /** What covers the session takes its screen. */
    void onLent() {
        lent = true;
    }

    /**
     * {@code stopped} is no longer visible.
     *
     * @return true when it stays up all the same: its session is covered, and it waits
     *         under the screen of what covers it
     */
    boolean staysUnder(ReceiverService.Screen stopped) {
        if (!lent || attached != stopped) return false;
        under = true;
        return true;
    }

    /** {@code shown} is visible again. */
    void onVisible(ReceiverService.Screen shown) {
        if (attached == shown) under = false;
    }

    /**
     * The screen is the session's again.
     *
     * @return true when the mirror screen must be asked for: the one that waited is not
     *         back in front, or none is up and the session has pictures to show
     */
    boolean onReturned() {
        lent = false;
        if (!inSession || pictureWidth <= 0) return false;
        if (attached != null) return under;
        screenAsked = true;
        return true;
    }

    /** True when the session in progress showed pictures: it is mirrored. */
    boolean hasPictures() {
        return inSession && pictureWidth > 0;
    }

    /**
     * The session has pictures to show, of this size: for the screen attached now or later.
     *
     * @return true when a screen must be opened for them: none is attached, and none was
     *         asked for yet in this session
     */
    boolean onPictureSize(int width, int height) {
        pictureWidth = width;
        pictureHeight = height;
        if (attached != null) {
            attached.onPictureSize(width, height);
            return false;
        }
        // Not over what covers the session: it is asked for when the screen is given back.
        if (!inSession || screenAsked || lent) return false;
        screenAsked = true;
        return true;
    }
}
