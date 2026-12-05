package tv.mooncast.receiver;

import java.util.function.BooleanSupplier;
import tv.mooncast.receiver.media.FailureCause;

/**
 * The card that says why a video or a sound handed over failed, and how long it says it.
 * The player is gone and its screen closed by then: the card is laid over what the screen
 * of the video covered, the mirror of a session, its music, or another app, for
 * {@link #SAID_MS}, counted from the moment it is seen, then goes by itself. What is shown
 * next takes it away at once ({@link #over}), and the viewer who closes it ends its words.
 *
 * <p>The card is a screen of its own, in a task of its own. The screen that the video
 * covered comes back when the receiver core gives its session back, which is often after
 * the card was asked for: brought in front then, it would hide the card. Whatever is brought
 * in front while the card says why is brought through {@link #under}, which brings the card
 * in front again after it.
 *
 * <p>Used from the main thread only.
 */
final class FailureBoard {
    /** The card, while it is up. */
    interface Screen {
        /** Says why, in place of what it said if anything. */
        void onFailure(FailureCause cause);

        /** Its time is over, or something else is shown: it is already let go, and leaves. */
        void onFailureOver();
    }

    /** What opens the card and keeps its time. */
    interface Host {
        /** Opens the card, or brings the one that is up in front again. */
        void openCard();

        /** Whether the device is still awake for an existing card to follow a screen. */
        default boolean mayReopen() { return true; }

        /**
         * Covers other cards from the request until its window has fully left. The reason
         * itself may have ended already ({@link #says}) while the last card fades out.
         */
        void onSays(boolean says);

        void after(long delayMs, Runnable task);

        void cancel(Runnable task);
    }

    /**
     * How long the card says why: eight seconds, the time to read its words twice from
     * across a room. The viewer who has read them
     * sooner closes it with Back or "Close".
     */
    static final long SAID_MS = 8_000;

    private final Host host;
    private final Runnable timeUp = this::over;
    /** Why the last video failed, while the card says so; null otherwise. */
    private FailureCause cause;
    private Screen attached;
    /** The last card retains coverage until its departure actually finishes. */
    private Screen departing;
    private boolean told;
    /** A card was asked for and has not come yet; it is asked for once per failure said. */
    private boolean asked;

    FailureBoard(Host host) {
        this.host = host;
    }

    /** A video failed for {@code why}: the card says so, the one that is up or a new one. */
    void say(FailureCause why) {
        boolean said = cause != null;
        cause = why;
        if (!said) tell(true);
        restart();
        if (attached != null) {
            attached.onFailure(why);
            return;
        }
        if (asked) return;
        asked = true;
        host.openCard();
    }

    /** True while a card says why a video failed, or is on its way to. */
    boolean says() {
        return cause != null;
    }

    /** Its time is over, or something else is shown: the card leaves. */
    void over() {
        host.cancel(timeUp);
        cause = null;
        asked = false;
        Screen closing = attached;
        attached = null;
        if (closing != null) {
            departing = closing;
            closing.onFailureOver();
        } else if (departing == null) tell(false);
    }

    /**
     * A card is up and asks what to say. Its words are read from now.
     *
     * @return false when there is nothing to say, in which case it has no reason to stay
     */
    boolean attach(Screen shown) {
        if (cause == null) return false;
        attached = shown;
        if (departing == shown) departing = null;
        asked = false;
        shown.onFailure(cause);
        restart();
        return true;
    }

    /** The viewer closed the card, or left it: its words are over. */
    void detach(Screen gone) {
        if (departing == gone) {
            departing = null;
            if (attached == null && !asked) tell(false);
        }
        if (attached != gone) return;
        attached = null;
        cause = null;
        asked = false;
        host.cancel(timeUp);
        tell(departing != null);
    }

    /**
     * The card is no longer shown. A viewer who brought something else to the front, as
     * Home does, left it: its words are over, and the card goes. Left to their eight
     * seconds, the card stayed behind the launcher, and the card of the music with it,
     * with nothing on screen while the music played. Anything else that hides it, a television
     * that goes to sleep or a screen brought in front for a moment before the card follows it
     * ({@link #under}), leaves its words their time.
     *
     * @return true when the card is to go
     */
    boolean hidden(Screen card, boolean viewerWentElsewhere) {
        if (!viewerWentElsewhere) return false;
        detach(card);
        return true;
    }

    /**
     * Brings a screen in front with {@code opening}, under the card while it says why: the
     * card follows only a request that was accepted, while its host can still show it.
     */
    void under(BooleanSupplier opening) {
        if (opening.getAsBoolean() && cause != null && host.mayReopen()) host.openCard();
    }

    private void tell(boolean says) {
        if (told == says) return;
        told = says;
        host.onSays(says);
    }

    private void restart() {
        host.cancel(timeUp);
        host.after(SAID_MS, timeUp);
    }
}
