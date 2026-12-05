package tv.mooncast.receiver;

/**
 * Whether the card of the home screen is shown, hidden under a screen of a session, or
 * going: one card on screen at a time (see {@link HomeCard#covered}). The home screen tells
 * it what comes and goes, and does what each {@link Step} says (MainActivity).
 *
 * <p>Used from the main thread only.
 */
final class HomeCover {
    /** What the home screen does with its card. */
    enum Step {
        /** Nothing changes on screen. */
        NOTHING,
        /** The card comes in. */
        SHOW,
        /** The card fades away, the screen staying open under the screen of a session. */
        HIDE,
        /** The card starts fading away and the screen closes. */
        CLOSE
    }

    /** What the card lies on: the scene until the screen has said otherwise. */
    private CardGround ground = CardGround.SCENE;
    /** A card was drawn: there is something to bring back. */
    private boolean drawn;
    /** A screen of a session is in front of the card, which waits under it. */
    private boolean hidden;
    /** The card is going: Back or "Fermer" was pressed, or a session closed it. */
    private boolean leaving;
    /** The screen stopped since the service last answered it: see {@link #heard}. */
    private boolean waitsForService;

    /** The card now lies on {@code ground}. */
    void lay(CardGround ground) {
        this.ground = ground;
    }

    /**
     * The card says something new ({@code anew}: the first card, or another message) or
     * says the same thing otherwise: a new card comes in, unless it waits hidden.
     */
    Step drawn(boolean anew) {
        drawn = true;
        return anew && !hidden && !leaving ? Step.SHOW : Step.NOTHING;
    }

    /**
     * A screen of a session is in front of the card: it came in front, or it was there as
     * the home screen was built. The card closes or hides as {@link HomeCard#covered} says,
     * once.
     */
    Step sessionInFront() {
        if (leaving || hidden) return Step.NOTHING;
        if (HomeCard.covered(ground) == HomeCard.Covered.HIDE) {
            hidden = true;
            return Step.HIDE;
        }
        leaving = true;
        return Step.CLOSE;
    }

    /**
     * The home screen is in front again: a card that waited hidden comes back, unless a
     * screen of a session still is in front of it ({@code sessionInFront}). Android takes a
     * screen it builds again through being in front even when it lies under another one.
     * A screen that stopped meanwhile waits for the service first ({@link #heard}).
     */
    Step homeInFront(boolean sessionInFront) {
        if (!hidden || sessionInFront || waitsForService) return Step.NOTHING;
        hidden = false;
        return drawn ? Step.SHOW : Step.NOTHING;
    }

    /**
     * The screen of the music comes in front of the home screen, opened while the music
     * plays: the card hides or closes before it was drawn, as under any screen of a session.
     * It closed on the scene as well, and MoonCast was no longer open there (merge of the
     * cards, C4, 18 November 2026).
     */
    Step musicInFront() {
        return sessionInFront();
    }

    /** The screen stopped, and lets the service go until it is in front again. */
    void stopped() {
        waitsForService = true;
    }

    /**
     * The service answered the screen: a card that waited hidden comes back now, unless the
     * service brings the screen of the music in front ({@code musicComes}, see
     * {@link #musicInFront}) or a screen of a session is still in front. Brought back as the
     * screen came in front, before the service said that the screen of the music comes
     * instead, it showed a moment and hid again.
     */
    Step heard(boolean musicComes, boolean sessionInFront) {
        waitsForService = false;
        return musicComes ? Step.NOTHING : homeInFront(sessionInFront);
    }

    /**
     * Whether the home screen, answered by the service, ends the words of a failure: it is
     * in front, no screen of the app over it ({@code sessionInFront} false), and lay over the
     * card of the failure, its title read through it. A home
     * screen Android starts under the card of a failure, as that card comes over a video
     * whose screen stopped the home screen, leaves it its eight seconds.
     */
    boolean endsAFailure(boolean sessionInFront) {
        return !sessionInFront && !leaving;
    }

    /** Back or "Fermer": whether the card is to leave now, which it does once. */
    boolean leave() {
        if (leaving) return false;
        leaving = true;
        return true;
    }

    /** The card is going, and says nothing more. */
    boolean leaving() {
        return leaving;
    }
}
