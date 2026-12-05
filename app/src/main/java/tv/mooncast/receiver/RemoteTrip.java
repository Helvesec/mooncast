package tv.mooncast.receiver;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The way to the settings "Ouvrir les réglages" of the card that offers the remote of the card
 * opens, and back: what the card says when the viewer comes back to
 * the home screen. "Never a screen that closes without a word": on the Philips 55OLED807 the
 * screen opened came back in 296 ms with a toast, and the card said "Prêt" (20 November
 * 2026, 11:24:32).
 *
 * <ol>
 *   <li>The service on, whatever the way back (Back, Home then MoonCast, the recent apps):
 *       {@link Outcome#ON}, the card "Le réglage est activé" once (the settings-flow rule).
 *   <li>Off, MoonCast opened again after Home: {@link Outcome#NOTHING}, a new opening, which
 *       forgets the screens noted closed.
 *   <li>Off, back within {@link #CLOSED_WITHIN_MS}, or the home screen never left that long
 *       after: {@link Outcome#CLOSED}, the screen noted closed for this opening, and the card
 *       tells the next way before going there; never a departure by itself. So is a screen
 *       that refused to open.
 *   <li>Off, a real visit: {@link Outcome#NOT_YET}, the card shows the steps again (the
 *       the settings-flow rule). A screen of one chance, the page of the setting itself
 *       ({@link RemoteScreens.Kind#oneChance}), is then spent: passed over until the next
 *       opening, the card shows the steps of the next way. Opened on a screen it did not
 *       expect, that page may stay empty, and the viewer back by Back would be offered it
 *       again without end.
 * </ol>
 * While the viewer is away a second "Ouvrir les réglages" does nothing: pressed again before the
 * screen showed, it opened it again over itself, emptied first.
 *
 * <p>Nothing of Android here; used from the main thread only. What it keeps while the system
 * builds the home screen again goes in the Bundle of that screen ({@link #kept}), the time
 * of the departure not with it, the screens spent with it.
 */
final class RemoteTrip {
    /** What coming back says. */
    enum Outcome { NOTHING, ON, CLOSED, NOT_YET }

    /** What the card that offers the remote says of the way ({@link RemoteWords}). */
    enum Stage {
        /** What is gained, and the steps. */
        ASK,
        /** What the accessibility service reads, immediately before opening the settings. */
        DISCLOSURE,
        /** A screen closed or refused to open: that the television does not open it. */
        DETOUR,
        /** The service still off after a visit: the steps again. */
        NOT_YET
    }

    /**
     * Back sooner than this after "Ouvrir les réglages", the screen closed by itself: 250 ms and
     * 296 ms were measured on the Philips 55OLED807; the launcher of the reference layout judges the
     * same.
     */
    static final long CLOSED_WITHIN_MS = 1_500;
    private static final long UNKNOWN = -1;
    /** What {@link #kept} writes before the screens noted closed, their number the last of it. */
    private static final int KEPT_BEFORE_CLOSED = 5;

    private boolean away;
    /** When the viewer left, in the time of the screen; unknown on a screen built again. */
    private long leftAt = UNKNOWN;
    /** "package/class" of the screen left for. */
    private String screen;
    /** Whether that screen has one chance at this opening. */
    private boolean oneChance;
    private boolean openedAgain;
    private final Set<String> closed = new LinkedHashSet<>();
    /** The screens of one chance tried once at this opening, the service not turned on. */
    private final Set<String> spent = new LinkedHashSet<>();
    private Stage stage = Stage.ASK;
    private boolean saysOn;

    /** Whether "Ouvrir les réglages" may open a screen: not while the viewer is away to one. */
    boolean mayLeave() {
        return !away;
    }

    /**
     * "Ouvrir les réglages" opens {@code screen}, "package/class", at {@code now}; a screen of
     * {@code oneChance} at each opening ({@link RemoteScreens.Kind#oneChance}).
     */
    void left(String screen, boolean oneChance, long now) {
        away = true;
        leftAt = now;
        this.screen = screen;
        this.oneChance = oneChance;
        openedAgain = false;
    }

    /** The screen of {@link #left} refused to open: as one that closed by itself. */
    Outcome refused() {
        away = false;
        return noteClosed();
    }

    /** MoonCast was opened again while the viewer was away (Home, then MoonCast). */
    void openedAgain() {
        if (away) openedAgain = true;
    }

    /**
     * The home screen is in front again at {@code now}, the service on or not; nothing
     * when the viewer was not away.
     */
    Outcome back(boolean serviceOn, long now) {
        if (!away) return Outcome.NOTHING;
        away = false;
        boolean reopened = openedAgain;
        openedAgain = false;
        if (serviceOn) {
            saysOn = true;
            stage = Stage.ASK;
            return Outcome.ON;
        }
        if (reopened) {
            forget();
            return Outcome.NOTHING;
        }
        if (leftAt != UNKNOWN && now - leftAt < CLOSED_WITHIN_MS) return noteClosed();
        if (oneChance && screen != null) spent.add(screen);
        stage = Stage.NOT_YET;
        return Outcome.NOT_YET;
    }

    /**
     * {@link #CLOSED_WITHIN_MS} after "Ouvrir les réglages", the home screen was never left: what
     * was opened closed before it showed.
     */
    Outcome neverLeft(boolean serviceOn) {
        return back(serviceOn, leftAt);
    }

    /**
     * The home screen stopped: left by Home or another app, unless the system builds it
     * again, a screen of a session or the screen of the settings lies over it, or the device
     * sleeps. Left, the next opening begins anew: "Le réglage est activé" is said no more, and
     * the screens noted closed or spent are forgotten.
     */
    void stopped(boolean rebuilt, boolean underSession, boolean asleep) {
        if (rebuilt || underSession || asleep || away) return;
        saysOn = false;
        forget();
    }

    /** "Continuer" on "Le réglage est activé": said. */
    void onSaid() {
        saysOn = false;
    }

    /** Whether the card says "Le réglage est activé". */
    boolean saysOn() {
        return saysOn;
    }

    Stage stage() {
        return stage;
    }

    /** Shows the disclosure that must precede the accessibility settings. */
    void disclose() {
        if (mayLeave()) stage = Stage.DISCLOSURE;
    }

    /** Whether the disclosure has been shown and the settings may now open. */
    boolean mayOpen() {
        return mayLeave() && stage == Stage.DISCLOSURE;
    }

    /** The screens noted closed at this opening, "package/class". */
    Set<String> closed() {
        return Collections.unmodifiableSet(closed);
    }

    /** The screens of one chance spent at this opening, "package/class". */
    Set<String> spent() {
        return Collections.unmodifiableSet(spent);
    }

    /** The screens "Ouvrir les réglages" passes over at this opening: closed, or spent. */
    Set<String> passedOver() {
        Set<String> passedOver = new LinkedHashSet<>(closed);
        passedOver.addAll(spent);
        return Collections.unmodifiableSet(passedOver);
    }

    /**
     * What the home screen keeps of the way while the system builds it again: the stage,
     * whether the card says the service is on, the screen the viewer is away to ("" for
     * none) and whether it has one chance, the number of the screens noted closed, them, then
     * the screens spent.
     */
    ArrayList<String> kept() {
        ArrayList<String> kept = new ArrayList<>();
        kept.add(stage.name());
        kept.add(Boolean.toString(saysOn));
        kept.add(away ? screen : "");
        kept.add(Boolean.toString(away && oneChance));
        kept.add(Integer.toString(closed.size()));
        kept.addAll(closed);
        kept.addAll(spent);
        return kept;
    }

    /**
     * Takes back what {@link #kept} gave, the time of the departure lost; nothing for null or
     * for what is not of that form, the way then from its start.
     */
    void keep(List<String> kept) {
        if (kept == null || kept.size() < KEPT_BEFORE_CLOSED) return;
        int closedCount;
        try {
            closedCount = Integer.parseInt(kept.get(KEPT_BEFORE_CLOSED - 1));
        } catch (NumberFormatException notACount) {
            return;
        }
        int closedEnd = KEPT_BEFORE_CLOSED + closedCount;
        if (closedCount < 0 || closedEnd > kept.size()) return;
        try {
            stage = Stage.valueOf(kept.get(0));
        } catch (IllegalArgumentException unknown) {
            stage = Stage.ASK;
        }
        saysOn = Boolean.parseBoolean(kept.get(1));
        away = !kept.get(2).isEmpty();
        screen = away ? kept.get(2) : null;
        oneChance = away && Boolean.parseBoolean(kept.get(3));
        leftAt = UNKNOWN;
        closed.clear();
        closed.addAll(kept.subList(KEPT_BEFORE_CLOSED, closedEnd));
        spent.clear();
        spent.addAll(kept.subList(closedEnd, kept.size()));
    }

    private Outcome noteClosed() {
        if (screen != null) closed.add(screen);
        stage = Stage.DETOUR;
        return Outcome.CLOSED;
    }

    private void forget() {
        closed.clear();
        spent.clear();
        stage = Stage.ASK;
    }
}
