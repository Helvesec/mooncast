package tv.mooncast.receiver;

import android.view.accessibility.AccessibilityEvent;
import java.util.List;
import java.util.Set;
import tv.mooncast.receiver.keys.OkPress;
import tv.mooncast.receiver.music.CardReach;
import tv.mooncast.receiver.music.CardRemote;
import tv.mooncast.receiver.music.Launchers;

/**
 * What the service of the card's remote ({@link CardRemoteService}) does with what it hears,
 * without Android: the service reads the fields of what Android gives it and hands them on
 * here. A key goes to the card laid, which says whether it keeps it, then to
 * {@link CardReach}, which gives the card the remote at the bottom of the launcher; an event
 * goes to {@link CardReach} as a window that came in front or a move of the focus. Without a
 * card laid, {@link CardReach} hears none; an opening OK duplicate already in flight can
 * still be kept through its release.
 *
 * <p>The windows of MoonCast, the card among them, and those of the system UI of Android
 * leave the app in front as it was. This includes the Android volume panel. A dialog of the
 * system UI that says its focus, as it does when it opens, takes the remote back all the
 * same: the volume panel says none.
 *
 * <p>Of an event it takes its type and its app, of a key its code, whether it went down, its
 * repeats and its time. Its key diagnostic {@code Key duplicate_ok interval_ms=N} records
 * only the interval between presses, in milliseconds. Android's constants of
 * {@link AccessibilityEvent} are all this takes of Android. Used from the main thread only.
 */
final class CardRemoteHearing {
    /**
     * The system UI of Android, whose panels (the volume) come over the launcher without
     * leaving it.
     */
    static final String SYSTEM_UI = "com.android.systemui";

    private final CardRemoteLink link;
    /** The apps whose windows leave the app in front as it was, and that are no launchers. */
    private final Set<String> aside;
    private final CardReach reach;

    /**
     * @param ownPackage the package of MoonCast
     * @param later runs a task later, on the main thread
     * @param link where the card laid meets the service
     */
    CardRemoteHearing(String ownPackage, CardRemote.Later later, CardRemoteLink link) {
        this.link = link;
        aside = Set.of(ownPackage, SYSTEM_UI);
        reach = new CardReach(aside, later, this::cardHolds,
                new CardReach.Hands() {
                    @Override public void take() {
                        CardRemoteLink.Card card = link.card();
                        if (card != null) card.take();
                    }

                    @Override public void giveBack() {
                        CardRemoteLink.Card card = link.card();
                        if (card != null) card.release();
                    }
                });
    }

    /** A card is laid; {@code answers} are what answers MAIN/HOME on the device now. */
    void laid(List<Launchers.Candidate> answers) {
        reach.onCardLaid(Launchers.of(answers, aside));
    }

    /** The card is taken away. */
    void lifted() {
        reach.onCardLifted();
    }

    /**
     * An event of {@code type}, one of {@link AccessibilityEvent}'s, from the package
     * {@code app}, or null, at {@code atMs} on the clock of the uptime.
     */
    void event(int type, String app, long atMs) {
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            reach.onWindowOpened(app);
        } else if (type == AccessibilityEvent.TYPE_VIEW_FOCUSED) {
            reach.onFocusMoved(app, atMs);
        }
    }

    /**
     * A key, before the app in front: whether the card laid keeps it.
     *
     * @param code its code, one of {@code KeyEvent}'s
     * @param down it went down; false for its release
     * @param repeats how often it repeated since it went down
     * @param atMs when, on the clock of the uptime
     */
    boolean key(int code, boolean down, int repeats, long atMs) {
        boolean kept = OkPress.afterCardOpen(code, down, repeats, atMs, false, new LogcatLog());
        CardRemoteLink.Card card = link.card();
        if (card == null) return kept;
        kept = kept || card.key(code, down, repeats, atMs);
        reach.onKey(code, down, repeats, atMs);
        return kept;
    }

    private boolean cardHolds() {
        CardRemoteLink.Card card = link.card();
        return card != null && card.holds();
    }
}
