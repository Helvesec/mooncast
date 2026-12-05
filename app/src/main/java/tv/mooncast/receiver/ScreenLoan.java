package tv.mooncast.receiver;

import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * What becomes of the screen and the sound of a session while a video or a photo of its own
 * sender covers it. An iPhone that mirrors its screen hands over the video its page plays:
 * the session stays open under the video, and has the screen back when the video is over.
 *
 * <p>The pictures of the session stop being shown when the receiver core says the session is
 * covered, and are shown again when two things are true: the core said that what covered it
 * is over, and the media screen has closed. The sound of the session is silenced while a
 * video covers it, and heard again as soon as that video is over; a photo leaves it alone.
 *
 * <p>A session that only plays sound, a phone that plays its music here, is covered the same
 * way when its sender goes from the cover of its track to the video of it: its music screen
 * waits under the media screen, opens over nothing while the screen is lent, and comes back
 * in front when the screen is given back. A video that failed closes its screen at once:
 * what comes back then comes under the card that says why ({@link FailureBoard#under}).
 *
 * <p>The viewer who leaves the media screen for somewhere else, with Home, or because the
 * device goes to sleep, leaves the session under it as well: nobody looks at either. Not
 * so the viewer who goes elsewhere, with Home or for another screen, from the video of the
 * sender of a session that only plays sound: a music app that went from the cover of its
 * track to its clip. That clip is music: the session stays under it, and the clip plays on
 * for its sound, under the card of the music ({@link #onViewerWentElsewhere}). The device
 * that goes to sleep under that clip ends it, and the session under it
 * as well ({@link #onClipEndedAsleep}): nobody hears either. A
 * paused video stays when the device takes its screen, and the session waits under it
 * ({@link tv.mooncast.receiver.media.ScreenStop#leavesTheSessionUnder}) for the device to give
 * the screen back. When what covered the session is over before that, the session ends
 * as it would have when the device took the screen: its mirror screen brought in front
 * would wake a device that sleeps, or end its screen saver, for a sender that started
 * nothing. A session that only plays sound ends the same way, by the same choice, although
 * it needs no screen to go on, but its sender may stop playback when that session ends,
 * as it does when the device takes over the screen during a video.
 *
 * <p>Used from the main thread only.
 */
final class ScreenLoan {
    /** The session, as far as lending its screen is concerned. */
    interface Host {
        /** The pictures of the session are decoded and shown to nobody, or shown again. */
        void hidePictures(boolean hidden);

        /** The sound of the session is not heard, or heard again. */
        void silenceSound(boolean silenced);

        /** Brings the mirror screen in front, or opens one. */
        void openMirrorScreen();

        /**
         * The music screen of a session that shows no picture waits under what covers it,
         * and opens over nothing until it is given back ({@link #returnMusicScreen}).
         */
        void lendMusicScreen();

        /**
         * Brings the music screen of a session that shows no picture in front, or opens
         * it, if that session still wants one.
         */
        void returnMusicScreen();

        /** Ends the session that was under what its viewer left. */
        void endCoveredSession();

        /**
         * True when the receiver core began to end the session: the main thread hears of
         * that end after what the core said before it.
         */
        boolean sessionOver();
    }

    private final Host host;
    /** Which mirror screen shows the session: it waits under what covers the session. */
    private final SessionScreen screens;
    private final ReceiverLog log;
    /** The receiver core holds the session for covered. */
    private boolean covered;
    /** The number of the last cover the core told: the end of an earlier one is stale. */
    private long cover;
    private boolean withSound;
    /** The media screen has something to show. */
    private boolean mediaShowing;
    /** The pictures of the session are shown to nobody: its screen is lent. */
    private boolean lent;
    private boolean silenced;
    /** The device took the media screen over the session, from a video that stays. */
    private boolean takenByDevice;

    ScreenLoan(Host host, SessionScreen screens, ReceiverLog log) {
        this.host = host;
        this.screens = screens;
        this.log = log;
    }

    /**
     * The receiver core covers the session, or says again by what it is covered;
     * {@code number} numbers the cover.
     */
    void onCovered(boolean sound, long number) {
        covered = true;
        cover = number;
        withSound = sound;
        settle();
    }

    /**
     * The receiver core says that the cover {@code number} is over. A video played again,
     * or the next one, may have covered the session anew before the end of the previous
     * reached here: that end gives nothing back.
     */
    void onUncovered(long number) {
        if (!covered || number != cover) return;
        covered = false;
        settle();
    }

    /** The media screen starts having something to show, or has nothing left. */
    void onMediaShowing(boolean showing) {
        mediaShowing = showing;
        settle();
    }

    /**
     * A session opened or closed: nothing covers it. The screen is not given back to a
     * session that is over; a video that covered it plays on.
     */
    void onSessionChanged() {
        covered = false;
        if (lent) host.hidePictures(false);
        if (silenced) host.silenceSound(false);
        lent = false;
        silenced = false;
    }

    /**
     * The viewer left the media screen for somewhere else than the session under it, or the
     * device took the screen from what does not stay. What the core says later of what
     * covered the session finds nothing lent, and brings no screen back in front of where
     * the viewer went.
     *
     * <p>The video of the sender of a session that only plays sound, which still covers it,
     * is the clip of its track: the viewer who went elsewhere from it leaves the session
     * as it is, lent and covered, and the clip plays on for its sound. When it is over the
     * music screen is asked for, which the music, left by its viewer, turns into its card
     * ({@link tv.mooncast.receiver.music.NowPlaying#onScreenReturned}). The device that
     * took the screen of a clip that plays still ends the session, by the choice of 17
     * November written above.
     *
     * @param byViewer the viewer went elsewhere, with Home or for another screen, as opposed
     *        to the device that took the screen
     * @return true when the session stays, and the video over it is to play on for its music
     */
    boolean onViewerWentElsewhere(boolean byViewer) {
        if (!lent) return false;
        if (byViewer && coveredByTheClipOfItsMusic()) {
            log.info("The media screen over the session was left: the session stays, its"
                    + " music goes on under its card");
            return true;
        }
        log.info("The media screen over the session was left: the session ends as well");
        onSessionChanged();
        host.endCoveredSession();
        return false;
    }

    /**
     * The clip over the music, heard alone since its viewer went elsewhere, ended as the
     * device goes to sleep. A playing clip reports its stop; between tracks, closing the
     * sender's session tells it that the receiver has left. The session under the clip ends
     * as when the device takes its screen, and what the core says
     * later of the clip finds nothing lent and wakes nothing. Ending the session releases
     * its locks and prevents the next track from being sent to the sleeping receiver.
     */
    void onClipEndedAsleep() {
        if (!lent) return;
        log.info("The clip heard alone ended as the device goes to sleep: the session under it"
                + " ends as well, and nothing wakes the device");
        onSessionChanged();
        host.endCoveredSession();
    }

    /**
     * The device took the media screen from what covers the session, which stays, to sleep
     * or to show its screen saver; or gave the screen back.
     */
    void onMediaScreenTaken(boolean taken) {
        takenByDevice = taken && lent;
    }

    /** True while the screen of the session is lent to what covers it. */
    boolean lent() { return lent; }

    /**
     * Whether what covers the session is the video of its own sender over a session that
     * only plays sound, the clip of its track: a question, with no effect. Home on that clip
     * leaves it playing ({@link #onViewerWentElsewhere}).
     */
    boolean coveredByTheClipOfItsMusic() {
        return lent && covered && withSound && !screens.hasPictures();
    }

    private void settle() {
        boolean silent = covered && withSound;
        if (silent != silenced) {
            silenced = silent;
            host.silenceSound(silent);
        }
        // Lent from the moment the core covers the session; kept so, once the core gave
        // the screen back, for as long as the media screen still shows something.
        boolean lend = covered || (lent && mediaShowing);
        if (lend == lent) return;
        if (!lend && takenByDevice) {
            log.info("What covered the session is over while the device has the media screen:"
                    + " the session ends as well, and nothing wakes the device");
            onSessionChanged();
            host.endCoveredSession();
            return;
        }
        // What covers the session from now on has the screen asked for it.
        takenByDevice = false;
        lent = lend;
        log.info(lend ? "The session is under what its own sender shows: its pictures are"
                + " decoded and not shown" : "The screen is the session's again");
        if (lend) screens.onLent();
        host.hidePictures(lend);
        if (lend) {
            if (!screens.hasPictures()) host.lendMusicScreen();
            return;
        }
        // A sender that ends its session as what covered it ends, its event channel closed
        // and its session torn down within a few milliseconds, is heard of here after the
        // main thread has taken that video down. A screen asked for then would be closed by
        // the end of the session before it came, and taken for one the system did not open.
        if (host.sessionOver()) {
            log.info("The session is over: none of its screens is brought back in front");
            return;
        }
        // The one that waited under comes back in front, or one is opened: the mirror
        // screen of a session that shows pictures, the music screen of one that does not.
        if (screens.onReturned()) {
            host.openMirrorScreen();
        } else if (!screens.hasPictures()) {
            host.returnMusicScreen();
        }
    }
}
