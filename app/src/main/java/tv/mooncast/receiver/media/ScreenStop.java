package tv.mooncast.receiver.media;

/**
 * Why the screen of a video or a photo is seen no longer, from what Android says of a
 * screen it stops. It decides what becomes of what the screen showed
 * ({@link MediaPresenter#detach}, {@link MediaPresenter#onScreenTaken}). Back is not among
 * it: pressed, it ends what plays and its session ({@link MediaPresenter#onLeftWithBack}).
 *
 * <p>Android stops a screen without saying why, and says two things apart from that:
 * that the screen is closing, which a screen that closes itself does;
 * and, before it stops it, that its viewer chose to go elsewhere, which Home does and
 * a screen opened without NO_USER_ACTION. Internal MoonCast screens suppress that hint.
 * A screen stopped with neither word was left by nobody:
 * the device went to sleep under it, or put its screen saver over it, and gives it
 * back as it was when it is awake again.
 */
public enum ScreenStop {
    /** What it showed is over, and it closes for that. */
    MEDIA_OVER,
    /** Its viewer left it, with Home or for another screen, or it closed under its viewer. */
    VIEWER_LEFT,
    /** The device took it, to sleep or to show its screen saver. */
    DEVICE_TOOK_IT;

    /**
     * @param mediaOver the screen was told that what it showed is over
     * @param closing Android says that the screen is closing
     * @param viewerLeaving Android said, since the screen was last in front, that its
     *        viewer chose to leave it
     */
    public static ScreenStop of(boolean mediaOver, boolean closing, boolean viewerLeaving) {
        if (mediaOver) return MEDIA_OVER;
        return closing || viewerLeaving ? VIEWER_LEFT : DEVICE_TOOK_IT;
    }

    /**
     * How the screen went, for the journal: "The media screen was " and these words. One
     * line said the same for each, which do not end the same session under the video
     * (18 November 2026).
     *
     * @param closing Android says that the screen is closing
     */
    public String said(boolean closing) {
        switch (this) {
            case VIEWER_LEFT:
                return closing ? "closed" : "left with Home, or for another screen";
            case DEVICE_TOOK_IT: return "taken by the device";
            default: return "closed, what it showed being over";
        }
    }

    /**
     * Whether the session that a video or a photo of its own sender covers is left along
     * with the screen: nobody looks at either. The viewer went elsewhere than back to the
     * session, with Home or for another screen; or the device took the screen from what
     * does not stay for its return. A screen that closes returns to the session, and so does
     * the end of what was shown; a paused video the device took the screen of has the
     * session wait under it as before. Music under the clip of its track may stay all the same,
     * the clip playing on for its sound ({@link MediaPresenter#onScreenStopped}).
     *
     * @param closing Android says that the screen is closing
     * @param staysWhenTaken what the screen showed stays when the device takes the screen
     *        ({@link MediaPresenter#staysWhenTaken})
     */
    public boolean leavesTheSessionUnder(boolean closing, boolean staysWhenTaken) {
        switch (this) {
            case VIEWER_LEFT: return !closing;
            case DEVICE_TOOK_IT: return !staysWhenTaken;
            default: return false;
        }
    }

    /**
     * Whether the music screen that waits under the screen of a video or a photo may be left
     * along with it: the viewer went elsewhere, with Home or for a screen opened over it.
     * Internal music returns use NO_USER_ACTION and do not supply a departure hint.
     * Music also ignores an older window's stop after its screen has returned in front
     * ({@link tv.mooncast.receiver.music.NowPlaying#onViewerWentElsewhere}). A screen that
     * closes returns to it, and so does the end of what was shown; a device that took the
     * screen to sleep only hides it, and it is there again when the device is awake.
     *
     * @param closing Android says that the screen is closing
     */
    public boolean leavesTheMusicUnder(boolean closing) {
        return this == VIEWER_LEFT && !closing;
    }

    /**
     * True for a screen Android starts without anybody seeing it. A screen that is
     * asked for while the device sleeps is started, and stopped again within the same
     * half second, the device still asleep. Seen on the bench: a paused video told to
     * go on while the device had its screen asked for it, played for 0.3 s on a dark
     * television and was ended as one that plays when the device takes its screen. The
     * screen the device took is up again when the device is awake, not before. The
     * screen asks Android to wake the device for it, and is then started seen; this
     * holds for a device that stays asleep all the same.
     *
     * @param takenByDevice the device took this screen from under a video that stays
     * @param deviceAwake Android says that the device is awake, as it also is under
     *        its screen saver, which starts no screen beneath itself
     */
    public static boolean startedUnseen(boolean takenByDevice, boolean deviceAwake) {
        return takenByDevice && !deviceAwake;
    }
}
