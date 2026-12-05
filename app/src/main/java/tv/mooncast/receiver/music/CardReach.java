package tv.mooncast.receiver.music;

import android.view.KeyEvent;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * When Down at the bottom of the launcher gives the card of the music laid over it the remote.
 * Android tells no
 * app that the focus of another one cannot go further down. What the service of MoonCast
 * hears instead is enough: the keys of the remote, before the app in front, and that the
 * launcher moved its focus. At the last row, a Down that cannot move focus emits no event.
 * The service listens for focus events because a focus query can report no next item
 * while a list is still scrolling.
 *
 * <p>The card takes the remote when, all together:
 * <ul>
 *   <li>Down went down and came up. The service hears no repeat of a key held down: Android
 *       makes the repeats after it, for the app in front alone. A Down held down from above
 *       moves the launcher, which says so, and takes nothing; held down at the last row, it
 *       takes the remote as it is let go, as a press does. A repeat that comes anyway takes
 *       nothing;
 *   <li>a launcher is in front, any app that answers MAIN/HOME ({@link Launchers}), chosen as
 *       the default or not. Other apps may also emit no focus event after Down. The app
 *       in front is the one whose focus last moved within {@link #MOVE_FOLLOWS_KEY_MS} of an
 *       arrow, as it is the one that hears the arrows, or an app that is no launcher whose
 *       focus moved at all, or the one whose window came in front since;
 *   <li>the launcher said no move of its focus within {@link #SETTLE_MS} of the press, nor
 *       until it came up, and no other key came in between;
 *   <li>the launcher rests: no launcher said a move of its focus within {@link #REST_MS}
 *       before the press. the reference layout
 *       slides its pages 220 ms, asks for the focus of the page that comes two frames in, and
 *       swallows a Down pressed meanwhile without moving: that Down, the move of the focus
 *       just before it and none after, looks like the last row, and the card took the remote
 *       in the middle of its pages, nothing to undo it. At the last row the viewer has
 *       stopped; who goes down fast presses once more there;
 *   <li>since the service runs, that launcher has said a move within
 *       {@link #MOVE_FOLLOWS_KEY_MS} of an arrow: a launcher that never says its moves would
 *       have every Down taken from it, at any row. The moves of one launcher do not stand for
 *       another;
 *   <li>a card is laid, and does not hold the remote already.
 * </ul>
 * The launcher hears that Down as always, and does nothing with it. If it says a move within
 * {@link #DENIED_WITHIN_MS} of the take, no key in between, the take is undone. A window of
 * another app, another launcher among them, that opens while the card holds the remote takes
 * it back, and so does a move of the focus of an app other than the launcher it was taken
 * over: a dialog of the system UI says its focus as it
 * opens, and its window is left out below; the card kept every arrow and OK under the dialog
 * "Audio output" until Back. Those of MoonCast,
 * the card among them, and those of the system UI of Android leave the app in front as it
 * was. Opening the system volume panel must leave the remote with the card. A window does
 * not say whether it leaves the launcher in front or takes the keys. A window laid over the
 * launcher (the volume panel of a maker) stood for the app in front until the launcher came
 * in front again, and the service connected while the launcher was in front never knew it
 * was. The moves of the focus say it instead: once the launcher's follows an arrow again,
 * it is in front; once a dialog of the system UI that takes the keys says its focus, it is.
 * Such a dialog says it as it opens, before any arrow, and the volume panel never does.
 * A Down at the last row of a dialog that holds focus cannot give the card the remote.
 *
 * <p>Nothing is kept but the times of the last keys and moves, the names of the launchers and
 * of the app in front, and which launcher was heard saying a move. Not thread-safe: the
 * service hears all of it on the main thread.
 */
public final class CardReach {
    /** How long after Down the launcher has to say a move it made. */
    public static final long SETTLE_MS = 200;
    /** How soon after an arrow a move of the launcher shows that it says its moves. */
    public static final long MOVE_FOLLOWS_KEY_MS = 300;
    /** How soon after a take a move of the launcher, no key in between, undoes it. */
    public static final long DENIED_WITHIN_MS = 500;
    /** How long a launcher must have said no move of its focus before a Down that takes. */
    public static final long REST_MS = 400;

    /** What gives the card the remote, and takes it back. */
    public interface Hands {
        void take();

        void giveBack();
    }

    /** The apps whose windows leave the app in front as it was: MoonCast, the system UI. */
    private final Set<String> aside;
    private final CardRemote.Later later;
    /** Whether the card laid holds the remote. */
    private final BooleanSupplier holds;
    private final Hands hands;
    /** The launchers of the device, none while no card is laid. */
    private Set<String> homes = Set.of();
    /** The launcher that was heard saying a move after an arrow, or null. */
    private String heard;
    /**
     * The app that hears the arrows, as far as the service knows: the one whose focus last
     * moved within {@link #MOVE_FOLLOWS_KEY_MS} of an arrow, an app other than the launcher
     * whose focus moved at all (a dialog of the system UI says its focus as it opens), or the
     * one whose window came in front since; the windows of those {@link #aside} are left out,
     * their moves of focus are not; "" for none yet.
     */
    private String front = "";
    private long lastArrowAtMs = Long.MIN_VALUE / 2;
    /** When a launcher last said a move of its focus, after an arrow or not. */
    private long launcherMovedAtMs = Long.MIN_VALUE / 2;
    /** Counts the presses of Down and what ends them: the wait of an earlier one is over. */
    private int press;
    /** The press of Down that may take the remote: when it went down, -1 for none. */
    private long downAtMs = -1;
    private boolean released;
    private boolean settled;
    /** When the card last took the remote, and whether a key came since; -1 for none. */
    private long tookAtMs = -1;

    /**
     * @param aside the packages whose windows leave the app in front as it was: MoonCast's,
     *        and the system UI's
     * @param later runs a task later, on the main thread
     */
    public CardReach(Set<String> aside, CardRemote.Later later, BooleanSupplier holds,
            Hands hands) {
        this.aside = Set.copyOf(aside);
        this.later = later;
        this.holds = holds;
        this.hands = hands;
    }

    /** A card is laid; {@code launchers} are those of the device now ({@link Launchers}). */
    public void onCardLaid(Set<String> launchers) {
        homes = Set.copyOf(launchers);
        forget();
        tookAtMs = -1;
    }

    /** The card is taken away. */
    public void onCardLifted() {
        homes = Set.of();
        forget();
        tookAtMs = -1;
    }

    /**
     * A key the service heard: its code, whether it went down or repeats (false for its
     * release), how often it repeated, and when, on the clock of the uptime.
     */
    public void onKey(int code, boolean down, int repeats, long atMs) {
        boolean arrow = code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
                || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT;
        if (down && arrow) lastArrowAtMs = atMs;
        if (down) tookAtMs = -1;
        if (code != KeyEvent.KEYCODE_DPAD_DOWN) {
            if (down) forget();
            return;
        }
        if (!down) {
            if (downAtMs < 0) return;
            released = true;
            if (settled) takeIfDue(atMs);
            return;
        }
        forget();
        if (repeats != 0 || homes.isEmpty() || holds.getAsBoolean()) return;
        // The launcher still moves, a page of it sliding: this Down is no last row.
        if (atMs - launcherMovedAtMs < REST_MS) return;
        downAtMs = atMs;
        int mine = press;
        later.later(() -> {
            if (mine != press) return;
            settled = true;
            if (released) takeIfDue(downAtMs + SETTLE_MS);
        }, SETTLE_MS);
    }

    /** {@code app} said that the focus moved in its window, at {@code atMs}. */
    public void onFocusMoved(String app, long atMs) {
        if (app == null) return;
        // Its focus follows the arrows: it hears them, it is in front.
        boolean followsAnArrow = atMs - lastArrowAtMs <= MOVE_FOLLOWS_KEY_MS;
        boolean launcher = homes.contains(app);
        if (launcher) launcherMovedAtMs = atMs;
        // The card holds the remote over the launcher heard; any other app moved its focus.
        boolean another = !app.equals(heard);
        if (followsAnArrow && launcher) heard = app;
        // An app that is no launcher moved its focus at all: a window of it took the keys, as
        // the dialogs of the system UI say as they open, before any arrow.
        if (followsAnArrow || !launcher) front = app;
        // That window took the keys: the card that holds the remote gives it back.
        if (another && holds.getAsBoolean()) hands.giveBack();
        if (downAtMs >= 0 && atMs >= downAtMs) forget();
        if (tookAtMs >= 0 && app.equals(heard) && atMs - tookAtMs <= DENIED_WITHIN_MS) {
            tookAtMs = -1;
            if (holds.getAsBoolean()) hands.giveBack();
        }
    }

    /** A window of {@code app} came in front. */
    public void onWindowOpened(String app) {
        if (app == null || aside.contains(app)) return;
        front = app;
        forget();
        // The launcher the card was taken over is the one heard: any other app took the front.
        if (!app.equals(heard) && holds.getAsBoolean()) hands.giveBack();
    }

    /**
     * The press of Down is over, and its 200 ms passed, at {@code atMs}: the card takes the
     * remote if all says so.
     */
    private void takeIfDue(long atMs) {
        forget();
        if (!homes.contains(front) || !front.equals(heard) || holds.getAsBoolean()) {
            return;
        }
        tookAtMs = atMs;
        hands.take();
    }

    /** No press of Down may take the remote any more. */
    private void forget() {
        press++;
        downAtMs = -1;
        released = false;
        settled = false;
    }
}
