package tv.mooncast.receiver;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * What the viewer answered of the cards of the home screen ({@link HomeMessages}), until the
 * next opening of the app. The answers are kept while the system builds the screen again (a
 * telephone turned), while a screen of a session lies over it, and while a setting or a
 * dialog the card opened does, and while the device sleeps; they are forgotten as soon as
 * the viewer leaves the screen otherwise (Home, another app), which on a television without
 * the permission does not close it: coming back to it is opening the app again. So is opening
 * MoonCast again after leaving by Home the setting the card opened ({@link #openingRequested}).
 * Nothing is kept anywhere else: no preference. The card of a screen not shown is answered for
 * that one only: another one asks again.
 *
 * <p>Used from the main thread only.
 */
final class HomeAnswers {
    private final Set<HomeMessages.Message> answered =
            EnumSet.noneOf(HomeMessages.Message.class);
    /** What the card of a screen not shown said when it was answered. */
    private Unshown unshownAnswered;
    /** The card opened a setting or a dialog of the system, which lies over the screen. */
    private boolean cardOpened;
    /** The screen stopped under what the card opened, and is not in front again since. */
    private boolean stoppedUnderCard;

    /** The viewer answered {@code message}; {@code unshown} is what the card said of a screen. */
    void answer(HomeMessages.Message message, Unshown unshown) {
        answered.add(message);
        if (message == HomeMessages.Message.UNSHOWN) unshownAnswered = unshown;
    }

    /**
     * The messages answered, as {@link HomeMessages#first} takes them.
     *
     * @param unshown what the card would say now of a screen not shown, or null
     */
    Set<HomeMessages.Message> answered(Unshown unshown) {
        Set<HomeMessages.Message> now = EnumSet.noneOf(HomeMessages.Message.class);
        now.addAll(answered);
        if (unshown != unshownAnswered) now.remove(HomeMessages.Message.UNSHOWN);
        return now;
    }

    /** The card opened a setting or a dialog of the system, over the screen. */
    void cardOpened() {
        cardOpened = true;
    }

    /**
     * The screen stays in front again: whatever the card opened is gone. Told once it stays,
     * not as Android takes a screen it builds again under what the card opened through being
     * in front and pauses it in the same message ({@link RemoteSetting#inFront}): told there,
     * the screen forgot that the card opened what still lay over it.
     */
    void inFront() {
        cardOpened = false;
        stoppedUnderCard = false;
    }

    /**
     * The screen is no longer seen.
     *
     * @param rebuilt the system takes it down to build it again
     * @param underSession a screen of a session lies over it, and gives it back
     * @param asleep the device went to sleep, the screen in front: the viewer left nothing,
     *        and the cards answered asked again when it woke
     * @return whether answers were forgotten
     */
    boolean stopped(boolean rebuilt, boolean underSession, boolean asleep) {
        if (rebuilt || underSession || asleep) return false;
        if (cardOpened) {
            stoppedUnderCard = true;
            return false;
        }
        return forget();
    }

    /**
     * A request to open the app came to the screen ({@code onNewIntent}, "singleTop"). Stopped
     * under what the card opened, and not in front since, the screen had been left there by
     * Home or another app, and the request opens the app again: the answers are forgotten as
     * {@link #stopped} forgets them. Back from that setting brings no request. A request to
     * the screen in front, or under the dialog of the notifications, which does not stop it,
     * changes nothing.
     *
     * @return whether the request opens the app again, answers forgotten or none to forget:
     *         the way to the settings of the remote of the card needs to know it, which
     *         answers nothing as it leaves ({@link RemoteTrip})
     */
    boolean openingRequested() {
        if (!stoppedUnderCard) return false;
        stoppedUnderCard = false;
        forget();
        return true;
    }

    /** Forgets the answers; whether there were any. */
    private boolean forget() {
        if (answered.isEmpty()) return false;
        answered.clear();
        unshownAnswered = null;
        return true;
    }

    /**
     * What the screen keeps of the answers while the system builds it again. The card of a
     * screen not shown is not among them: what it said is not kept, and it would ask again
     * if the service still had it to say.
     */
    ArrayList<String> kept() {
        ArrayList<String> kept = new ArrayList<>();
        for (HomeMessages.Message message : answered) {
            if (message != HomeMessages.Message.UNSHOWN) kept.add(message.name());
        }
        return kept;
    }

    /**
     * Whether the screen stopped under what the card opened, for what it keeps of itself
     * while the system builds it again: changing the size of the text on the screen of
     * Accessibility builds it again, and the request that comes after Home there is still an
     * opening ({@link #openingRequested}).
     */
    boolean keptUnderCard() {
        return stoppedUnderCard;
    }

    /** Takes back what {@link #keptUnderCard} gave, on a screen built again. */
    void keepUnderCard(boolean underCard) {
        stoppedUnderCard = underCard;
    }

    /**
     * Whether the card opened what lies over the screen, for what it keeps of itself while
     * the system builds it again: under the panel of Accessibility the screen is only paused,
     * and once built again there, Home then MoonCast is still an opening.
     */
    boolean keptCardOpened() {
        return cardOpened;
    }

    /** Takes back what {@link #keptCardOpened} gave, on a screen built again. */
    void keepCardOpened(boolean opened) {
        cardOpened = opened;
    }

    /** Takes back what {@link #kept} gave, on a screen built again; null for nothing. */
    void keep(List<String> kept) {
        if (kept == null) return;
        for (String message : kept) {
            try {
                answered.add(HomeMessages.Message.valueOf(message));
            } catch (IllegalArgumentException unknown) {
                // Not a message of this version of the app: nothing to keep.
            }
        }
    }
}
