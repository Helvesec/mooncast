package tv.mooncast.receiver.music;

import java.util.function.BooleanSupplier;

/**
 * What stands in front of the card of the music, without Android. The card floats over
 * every other screen in a window of its own: it is laid only while nothing here stands in
 * front of it, and comes back once all of it is gone.
 *
 * <ul>
 *   <li>The home screen of the app ({@link NowPlaying#onAppOpened}), where the music shows
 *       on its own screen. Laid over the words of the home screen, the card said nothing of
 *       the session the home screen called in progress.
 *   <li>Another card of the app, the pairing code or the words of a failure: one card on
 *       screen at a time, as the design shows (states 15, 16, 41 to 48). Laid over them,
 *       the card of the music hid the sentence of the code and the button of the failure.
 *   <li>What the player shows, a video or a photo of any sender.
 *   <li>The bubble of a sound playing from its address.
 *   <li>The video or the photo the sender of the session handed over, which has the screen
 *       of the session until it gives it back.
 * </ul>
 *
 * <p>Not so the video of the sender over its music, its clip, once the viewer went
 * elsewhere with Home or for another screen: it plays on for its sound, without a screen,
 * and its card is that of the music, which shows what the sender said of the track and
 * where the player is ({@link NowPlaying#onClipUnseen}). Pressing Home during a clip can stop
 * its music while the session ends underneath it. The same card
 * stays when the sender goes back to the cover of its track, takes its video back and opens
 * its sound again; one card from the clip to the music, which neither goes nor comes back
 * in between. The video heard alone is over once it neither shows nor covers the session,
 * whichever of the two goes first, or once it is on its screen again. Meanwhile play/pause
 * is that of the video, which pauses it for its sender: the card opens no keys of its own,
 * which took the key from the video and turned the sound of the session off instead (bench,
 * 19 November 2026).
 *
 * <p>The viewer may also hide the card ({@link NowPlaying#onViewerHidTheCard}): the music plays
 * on, and nothing is laid over the apps, not at the next track nor after another card, until
 * MoonCast is opened again ({@link #appOpened}) or something else begins
 * ({@link #somethingElseBegins}). Nothing else hides it on the viewer's behalf.
 *
 * <p>A video or a photo of the sender of the session, seen to its end, brings the app in front
 * ({@link #seenToItsEnd}): the music its viewer had left comes on its screen. A video's
 * deadline is {@link #BROUGHT_BACK_MS} after its end, including any wait on its kept screen;
 * a photo's starts when it is cleared. At expiry, music without a screen is left again,
 * as it was; at once when the device sleeps ({@link #asleep}). Brought
 * back for the rest of the session, a sound of it would open the screen of the music over
 * another app long after, and turn on a television asleep since.
 *
 * <p>Used from the main thread only.
 */
final class CardCover {
    /**
     * How long the music brought back stays on its screen for what follows: the time a song
     * of the session may take to come back after its sender's video, which a kept screen
     * waits for too.
     */
    static final long BROUGHT_BACK_MS = ScreenReturnWindow.DURATION_MS;

    private final SaidTrack.Later later;
    /** Leaves the music unless still on screen; returns whether it was left. */
    private final BooleanSupplier lapsed;
    private boolean home;
    private boolean otherCard;
    private boolean soundCard;
    private boolean media;
    private boolean lent;
    /** The video of the sender plays on for its sound, unseen, and the card stands for it. */
    private boolean unseen;
    /** What {@link #playPauseTurned} last read of {@link #unseen}. */
    private boolean unseenRead;
    /** The viewer hid the card. */
    private boolean hidden;
    /** A video or a photo of the sender of the session is seen on its screen. */
    private boolean seen;
    /** Its viewer is leaving that screen, as Android says before it stops it. */
    private boolean leaving;
    /** Counts the times the app was brought in front, so that one lapsed does nothing more. */
    private int brought;
    /** The last time it was brought in front has not lapsed. */
    private boolean bringing;
    /** The temporary screen stayed up at expiry; once gone, the music is left again. */
    private boolean leftOnceGone;
    /** Arrival tickets survive the deadline, but not a later viewer or presentation choice. */
    private Arrival pending;
    private ScreenReturnWindow returnWindow;

    static final class Arrival {
        private boolean valid = true;
        private boolean temporary = true;
    }

    CardCover(SaidTrack.Later later, BooleanSupplier lapsed) {
        this.later = later;
        this.lapsed = lapsed;
    }

    void home(boolean inFront) { home = inFront; }

    boolean home() { return home; }

    void otherCard(boolean up) { otherCard = up; }

    boolean otherCard() { return otherCard; }

    void soundCard(boolean up) { soundCard = up; }

    void media(boolean showing) {
        media = showing;
        if (showing) revokeArrival();
        if (!media && !lent) unseen = false;
        if (media) return;
        seen &= !leaving;
        leaving = false;
    }

    void lent(boolean toTheSender) {
        lent = toTheSender;
        if (toTheSender) { revokeArrival(); somethingElseBegins(); }
        if (!media && !lent) unseen = false;
    }

    void unseen(boolean heardAlone) { unseen = heardAlone; }

    boolean unseen() { return unseen; }

    void seen(boolean onItsScreen) {
        seen = onItsScreen;
        // Left, or taken: what comes next on a screen is not being left.
        if (!seen) { leaving = false; revokeArrival(); }
    }

    void leaving(boolean now) {
        leaving = now;
        if (now) revokeArrival();
    }

    /**
     * What covered the music is over. True, once, when its viewer saw it on the screen of the
     * app and did not leave it: the app is in front, as if opened ({@link #appOpened}), and the
     * music its viewer had left, if {@code left}, is brought back for a while ({@link #bring}).
     * So is music still on the screen brought back by the one before: its viewer had left
     * it too, and that temporary return does not last for the rest of the session.
     */
    boolean seenToItsEnd(boolean left) { return seenToItsEnd(left, null); }

    boolean seenToItsEnd(boolean left, ScreenReturnWindow deadline) {
        boolean toItsEnd = seen && !leaving;
        boolean temporary = left || bringing || leftOnceGone;
        seen = false;
        if (toItsEnd && temporary && deadline != null && deadline.remainingMs() == 0) {
            ++brought;
            bringing = true;
            lapse();
            revokeArrival();
            return false;
        }
        if (toItsEnd) appOpened();
        if (toItsEnd && temporary) bring(deadline);
        return toItsEnd;
    }

    /** The music left is on its screen for what remains of the original return window. */
    private void bring(ScreenReturnWindow deadline) {
        int now = ++brought;
        revokeArrival();
        bringing = true;
        returnWindow = deadline;
        later.after(() -> {
            if (now == brought) lapse();
        }, deadline == null ? BROUGHT_BACK_MS : deadline.remainingMs());
    }

    /** The device sleeps: no sound of the session is to turn it on through {@link #bring}. */
    void asleep() {
        seen(false);
        lapse();
    }

    private void lapse() {
        if (!bringing) return;
        bringing = false;
        leftOnceGone = !lapsed.getAsBoolean();
    }

    /** Whether play/pause went from the video heard alone to the card, or back, since asked. */
    boolean playPauseTurned() {
        boolean turned = unseenRead != unseen;
        unseenRead = unseen;
        return turned;
    }

    /** The viewer hid the card. */
    void hide() { hidden = true; revokeArrival(); }

    /**
     * MoonCast was opened: a card the viewer hid comes back after it, and the music brought
     * back by a video seen is on its screen as if opened, which lapses no more.
     */
    void appOpened() {
        if (pending != null) pending.temporary = false;
        hidden = false;
        bringing = false;
        leftOnceGone = false;
    }

    /**
     * Something else begins: music without a declared pause closes after
     * {@link NowPlaying#CLOSE_DELAY_MS}, or a video or a photo of its sender takes the screen.
     * A card the viewer hid comes back with it. Without this reset, a long-running session
     * could leave the card hidden indefinitely; while the session stays otherwise unchanged,
     * only opening MoonCast brings the card back.
     */
    void somethingElseBegins() { hidden = false; }

    /** The session is over: it lends the screen no longer, and no video of it is heard. */
    void forget() {
        revokeArrival();
        lent(false);
        unseen = false;
        hidden = false;
        seen = false;
        leaving = false;
        brought++;
        bringing = false;
        leftOnceGone = false;
    }

    boolean leftOnceGone() { return leftOnceGone; }

    /** A song arriving now is still entitled to the temporary return to its screen. */
    boolean bringing() {
        if (bringing && returnWindow != null && returnWindow.remainingMs() == 0) lapse();
        return bringing;
    }

    /** Eligibility is recorded when the sound arrives, before its ordinary opening delay. */
    Arrival arrivalTicket() {
        revokeArrival();
        if (!bringing() || media || lent || hidden || leaving) return null;
        return pending = new Arrival();
    }

    boolean arrivalRevoked(Arrival ticket) { return ticket != null && !ticket.valid; }

    /** Expiry alone cannot take a timely arrival away; its later departure still leaves it. */
    boolean claimArrival(Arrival ticket) {
        if (ticket == null || arrivalRevoked(ticket)) return false;
        if (ticket.temporary && !bringing) leftOnceGone = true;
        return true;
    }

    /** Unlike the deadline, an explicit departure or a new presentation cancels arrivals. */
    void revokeArrival() {
        if (pending != null) pending.valid = false;
        pending = null;
    }

    boolean lent() { return lent; }

    /** Nothing stands in front of the card. */
    boolean clear() {
        return !hidden && !home && !otherCard && !soundCard && (unseen || (!media && !lent));
    }

    /**
     * What stands in front goes by itself, and the card comes back after it: a silence the
     * card said is kept meanwhile. Not so for the home screen of the app, which shows the
     * music on its own screen, nor for a card the viewer hid.
     */
    boolean cardComesBack() {
        return !hidden && (otherCard || soundCard || media || lent);
    }
}
