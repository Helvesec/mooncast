package tv.mooncast.receiver.playback;

/**
 * Where the pictures of a session are drawn: on the screen its host put up, or, while a video
 * or a photo of its own sender covers the session, on a surface nobody looks at.
 *
 * <p>A covered session goes on sending its pictures, and they are still decoded: a sender
 * sends a key frame when its stream starts and hardly ever again (one in the 1149 pictures
 * of a session of 21 s, measured with an iPhone), so that a decoder which had left pictures
 * out would have nothing it could show when the screen comes back. They are decoded to a
 * surface of their own, since the screen of the session goes away under what covers it, and
 * let go as soon as they are decoded: none waits for its deadline, so the sender is not
 * slowed down and nothing piles up.
 *
 * <p>When the screen is the session's again its mirror screen takes a moment to come back
 * in front. The decoder stays where it is meanwhile, and moves to that screen when it is
 * up; a screen that is not back within the limit never will be, and the session is given up
 * as one whose first screen never opened.
 *
 * <p>Guarded by the lock of the renderer that owns it.
 *
 * @param <S> the surface of the platform
 */
final class PictureScreen<S> {
    /** The surface pictures are decoded to when nobody is shown them. */
    interface Parking<S> {
        /** Made when first asked for, and the same until {@link #release}. */
        S surface();

        void release();
    }

    /** What the next picture of the session does. */
    enum Step {
        /** It goes to the decoder, to be shown or not: see {@link #shows}. */
        DECODE,
        /** The first screen of the session is not up yet: the picture waits for it. */
        WAIT,
        /** The screen that was lent did not come back in time. */
        GIVE_UP
    }

    private final Parking<S> parking;
    private final long returnLimitNs;
    private S screen;
    private boolean lent;
    /** When the screen was last given back to the session. */
    private long returnedNs;
    /** No picture was shown yet since the screen was given back. */
    private boolean firstToShow;

    PictureScreen(Parking<S> parking, long returnLimitNs) {
        this.parking = parking;
        this.returnLimitNs = returnLimitNs;
    }

    /** The screen of the session is ready to be drawn on. */
    void up(S ready) { screen = ready; }

    /** A screen went away. */
    void gone(S lost) {
        if (screen == lost) screen = null;
    }

    /**
     * The session is covered by what its own sender shows, or has the screen back.
     *
     * @return false when that was known already
     */
    boolean lend(boolean covered, long nowNs) {
        if (lent == covered) return false;
        lent = covered;
        if (!covered) returnedNs = nowNs;
        firstToShow = !covered;
        return true;
    }

    boolean lent() { return lent; }

    /**
     * A session opens or ended: its screen is closing and is not the screen of the next,
     * which is covered by nothing. The decoder must have been released before.
     */
    void sessionChanged() {
        screen = null;
        lent = false;
        firstToShow = false;
        parking.release();
    }

    /**
     * What the next picture does. {@code decoding} says that a decoder is at work: without
     * a screen, it is one that decoded under a cover and waits for the screen to be back.
     */
    Step next(boolean decoding, long nowNs) {
        if (lent || screen != null) return Step.DECODE;
        if (!decoding) return Step.WAIT;
        return nowNs - returnedNs > returnLimitNs ? Step.GIVE_UP : Step.DECODE;
    }

    /** The surface a decoder draws on now: the screen when its pictures are shown. */
    S target() {
        return lent || screen == null ? parking.surface() : screen;
    }

    /**
     * A picture is shown at {@code nowNs}. Returns how long after the screen was given back
     * to the session, for the first picture shown since; -1 for every other picture.
     */
    long shownSinceReturn(long nowNs) {
        if (!firstToShow) return -1;
        firstToShow = false;
        return nowNs - returnedNs;
    }

    /** Whether the pictures of a decoder that draws on {@code target} are shown to anybody. */
    boolean shows(S target) {
        return !lent && screen != null && target == screen;
    }
}
