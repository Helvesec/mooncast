package tv.mooncast.receiver;

/**
 * The pairing code to show, and the screen that shows it. A sender that asks for a code
 * gets it on screen for as long as its pairing is in progress and no longer: the screen is
 * opened when a code comes, shows whichever code is current, and is told to close the
 * moment there is none. A code is good only while it is on screen: when the viewer leaves
 * the screen, the receiver is told that the code was sent away, and withdraws it.
 *
 * <p>A screen asked for is asked for once while it is on its way. The system may drop it
 * without a word, while another app is in front and MoonCast may not display over it: the
 * code that comes next asks for a screen again ({@link #onMissed}). It did not, for as long
 * as the code before was good, which each new code makes two minutes longer: the viewer who
 * opened MoonCast, or gave the permission, and asked for the code again as told, saw
 * nothing.
 *
 * <p>Used from the main thread only.
 */
final class PairingCodeBoard implements ScreenWatch.Missed {
    /** The screen of the code, while it is shown. */
    interface Screen {
        void onCode(String code);

        /** There is no code any more. The screen is already let go and has to close. */
        void onCodeGone();
    }

    /** Told when the viewer sends a code away, with that code. */
    interface Dismissal {
        void onDismissed(String code);
    }

    /** Covers other cards from a screen request until its window has fully left. */
    interface Showing {
        void onShowsCode(boolean shows);
    }

    /** Only a fully opaque scene can suspend the music drawing underneath it. */
    interface Under { void onCodeCover(boolean opaque); }

    private Under under;
    private boolean opaque;
    private final Dismissal dismissal;
    private final Showing showing;
    private String code;
    private Screen attached;
    /** The card still covers the music until its last visible frame. */
    private Screen departing;
    private boolean told;
    /**
     * A screen was asked for and has not come yet, nor been missed; it is asked for once
     * while it is on its way.
     */
    private boolean screenAsked;

    PairingCodeBoard(Dismissal dismissal, Showing showing) {
        this.dismissal = dismissal;
        this.showing = showing;
    }

    void watchCover(Under screen) {
        under = screen;
        if (code != null) screen.onCodeCover(opaque);
    }

    void unwatchCover(Under screen) { if (under == screen) under = null; }

    void cover(Screen screen, boolean opaque) {
        if (attached != screen) return;
        cover(opaque);
    }

    private void cover(boolean opaque) {
        if (this.opaque == opaque) return;
        this.opaque = opaque;
        if (under != null) under.onCodeCover(opaque);
    }

    /**
     * A code is to be shown, in place of the one shown if any.
     *
     * @return true when a screen has to be opened for it: none is up, and none is on its way
     */
    boolean show(String shown) {
        boolean showed = code != null;
        code = shown;
        if (!showed) {
            // A code can replace a failure that covered the music already.
            if (under != null) under.onCodeCover(false);
            tell(true);
        }
        if (attached != null) {
            attached.onCode(shown);
            return false;
        }
        if (screenAsked) return false;
        screenAsked = true;
        tell(true);
        return true;
    }

    /**
     * {@code screen} did not come: when it is the screen of the code, the next code asks for
     * it again. The code shown stays good, and shows on a screen that comes late after all.
     */
    @Override public void onMissed(Class<?> screen) {
        if (screen != PairingCodeActivity.class) return;
        screenAsked = false;
        if (attached == null && departing == null) tell(false);
    }

    /** True while a code is good: from the moment it is shown until it served or left. */
    boolean showsCode() {
        return code != null;
    }

    /** The code is of no use any more: nothing stays on screen. */
    void hide() {
        code = null;
        screenAsked = false;
        Screen closing = attached;
        cover(false);
        attached = null;
        if (closing != null) {
            departing = closing;
            closing.onCodeGone();
        } else if (departing == null) tell(false);
    }

    /**
     * A screen is up and asks for the code.
     *
     * @return false when there is no code to show, in which case it has no reason to stay
     */
    boolean attach(Screen shown) {
        if (code == null) return false;
        attached = shown;
        if (departing == shown) departing = null;
        screenAsked = false;
        tell(true);
        shown.onCode(code);
        return true;
    }

    /**
     * The screen that showed the code is gone while the code was still good: the viewer
     * left it, or something else took its place. The code is not shown again, and is sent
     * away, so that what is no longer on screen pairs nobody.
     */
    void detach(Screen gone) {
        if (departing == gone) {
            departing = null;
            if (attached == null && !screenAsked) tell(false);
        }
        if (attached != gone) return;
        cover(false);
        attached = null;
        String left = code;
        code = null;
        screenAsked = false;
        if (left == null) return;
        dismissal.onDismissed(left);
        tell(departing != null);
    }

    private void tell(boolean shows) {
        if (told == shows) return;
        told = shows;
        showing.onShowsCode(shows);
    }
}
