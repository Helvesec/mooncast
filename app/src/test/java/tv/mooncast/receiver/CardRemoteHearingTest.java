package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;
import org.junit.Test;
import tv.mooncast.receiver.music.Launchers;

/**
 * What the service of the card's remote does with what it hears ({@link CardRemoteHearing}),
 * with a card of its own: the key to the card, then to the reach of the bottom of the
 * launcher; the windows and the moves of the focus to the reach; the card given the remote
 * and taking it back. The service itself only reads Android's fields and hands them on here
 * (CardRemoteServiceTest).
 */
public class CardRemoteHearingTest {
    private static final String OWN = "tv.mooncast.receiver";
    private static final String HOME = "com.google.android.tvlauncher";
    private static final String STORE = "com.android.vending";
    private static final int WINDOW = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
    private static final int FOCUS = AccessibilityEvent.TYPE_VIEW_FOCUSED;
    private static final int UP = KeyEvent.KEYCODE_DPAD_UP;
    private static final int DOWN = KeyEvent.KEYCODE_DPAD_DOWN;

    /** A card laid, which says what it was told, and keeps the keys while it holds the remote. */
    private final class Card implements CardRemoteLink.Card {
        boolean holds;

        @Override public boolean holds() {
            return holds;
        }

        @Override public void take() {
            holds = true;
            done.add("take");
        }

        @Override public void release() {
            if (holds) done.add("release");
            holds = false;
        }

        @Override public boolean key(int code, boolean down, int repeats, long atMs) {
            keys.add(code + (down ? " down " : " up ") + repeats + " at " + atMs);
            return holds;
        }
    }

    private static final class Task implements Comparable<Task> {
        final long dueMs;
        final long order;
        final Runnable run;

        Task(long dueMs, long order, Runnable run) {
            this.dueMs = dueMs;
            this.order = order;
            this.run = run;
        }

        @Override public int compareTo(Task other) {
            int byTime = Long.compare(dueMs, other.dueMs);
            return byTime != 0 ? byTime : Long.compare(order, other.order);
        }
    }

    private final List<String> done = new ArrayList<>();
    private final List<String> keys = new ArrayList<>();
    private final PriorityQueue<Task> tasks = new PriorityQueue<>();
    private long now;
    private long made;
    private final CardRemoteLink link = new CardRemoteLink();
    private final Card card = new Card();
    private final CardRemoteHearing hearing = new CardRemoteHearing(OWN,
            (task, delayMs) -> tasks.add(new Task(now + delayMs, made++, task)), link);

    private void runTo(long until) {
        while (!tasks.isEmpty() && tasks.peek().dueMs <= until) {
            Task due = tasks.poll();
            now = Math.max(now, due.dueMs);
            due.run.run();
        }
        now = Math.max(now, until);
    }

    /**
     * A press of {@code code} at {@code at}, let go 40 ms later; {@code moved} says a move of
     * its focus 10 ms after it, or nobody when null. Whether the press was kept.
     */
    private boolean press(int code, long at, String moved) {
        runTo(at);
        boolean kept = hearing.key(code, true, 0, at);
        if (moved != null) {
            runTo(at + 10);
            hearing.event(FOCUS, moved, at + 10);
        }
        runTo(at + 40);
        assertEquals(kept, hearing.key(code, false, 0, at + 40));
        return kept;
    }

    /** The card laid over the launcher, whose window came in front, and which moved once. */
    private void cardOverTheLauncher() {
        hearing.event(WINDOW, HOME, 0);
        link.laid(card);
        hearing.laid(List.of(new Launchers.Candidate(HOME, 0),
                new Launchers.Candidate("com.android.tv.settings", -1000)));
        press(UP, 1_000, HOME);
    }

    /** The card laid over the launcher, holding the remote from Down at its bottom. */
    private void cardHoldingTheRemote() {
        cardOverTheLauncher();
        press(DOWN, 2_000, null);
        runTo(3_000);
        assertEquals(List.of("take"), done);
    }

    @Test public void downAtTheBottomOfTheLauncherGivesTheCardTheRemote() {
        cardHoldingTheRemote();
        assertTrue(card.holds);
        // The keys went to the card, the press and the release, as they came.
        assertEquals(List.of(UP + " down 0 at 1000", UP + " up 0 at 1040",
                DOWN + " down 0 at 2000", DOWN + " up 0 at 2040"), keys);
    }

    /**
     * A card taken away between the press and the release of a key it kept keeps nothing
     * more: out of the link, it is not asked, and the release goes to the app in front.
     */
    @Test public void theReleaseOfAKeptKeyPassesOnceTheCardIsTakenAway() {
        cardHoldingTheRemote();
        keys.clear();
        runTo(4_000);
        assertTrue(hearing.key(KeyEvent.KEYCODE_DPAD_CENTER, true, 0, 4_000));

        link.lifted(card);

        assertFalse(hearing.key(KeyEvent.KEYCODE_DPAD_CENTER, false, 0, 4_040));
        assertEquals(List.of(KeyEvent.KEYCODE_DPAD_CENTER + " down 0 at 4000"), keys);
    }

    /** A Down that moves the launcher gives the card nothing. */
    @Test public void aDownThatMovesTheLauncherTakesNothing() {
        cardOverTheLauncher();
        press(DOWN, 2_000, HOME);
        runTo(3_000);
        assertTrue(done.isEmpty());
    }

    /** The card keeps the keys it holds: the service keeps them from the app in front. */
    @Test public void theKeysTheCardHoldsAreKept() {
        cardHoldingTheRemote();
        assertTrue(press(DOWN, 4_000, null));
        card.holds = false;
        assertFalse(press(DOWN, 5_000, null));
    }

    /** The volume panel of Android, a window of its system UI, leaves the remote to the card. */
    @Test public void aWindowOfTheSystemUiLeavesTheRemoteToTheCard() {
        cardHoldingTheRemote();
        hearing.event(WINDOW, CardRemoteHearing.SYSTEM_UI, 3_500);
        assertEquals(List.of("take"), done);
        assertTrue(card.holds);
    }

    /** A window of MoonCast leaves the remote to the card too. */
    @Test public void aWindowOfMoonCastLeavesTheRemoteToTheCard() {
        cardHoldingTheRemote();
        hearing.event(WINDOW, OWN, 3_500);
        assertTrue(card.holds);
    }

    /** A window of another app takes the remote back from the card. */
    @Test public void aWindowOfAnotherAppTakesTheRemoteBack() {
        cardHoldingTheRemote();
        hearing.event(WINDOW, STORE, 3_500);
        assertEquals(List.of("take", "release"), done);
    }

    /**
     * Without a card laid no key is kept, and none reaches the reach: the moves of the
     * launcher heard then do not show that it says its moves.
     */
    @Test public void withoutACardNoKeyIsKeptNorHeard() {
        hearing.event(WINDOW, HOME, 0);
        assertFalse(press(UP, 1_000, HOME));
        assertTrue(keys.isEmpty());
        link.laid(card);
        hearing.laid(List.of(new Launchers.Candidate(HOME, 0),
                new Launchers.Candidate("com.android.tv.settings", -1000)));
        press(DOWN, 2_000, null);
        runTo(3_000);
        assertTrue(done.isEmpty());
    }

    /** The card lifted, Down at the bottom of the launcher takes nothing. */
    @Test public void theCardLiftedTakesNothing() {
        cardOverTheLauncher();
        hearing.lifted();
        press(DOWN, 2_000, null);
        runTo(3_000);
        assertTrue(done.isEmpty());
    }

    /** A card laid with no launcher known takes nothing: the launcher is what it reaches. */
    @Test public void aCardLaidWithoutALauncherTakesNothing() {
        hearing.event(WINDOW, HOME, 0);
        link.laid(card);
        hearing.laid(List.of());
        press(UP, 1_000, HOME);
        press(DOWN, 2_000, null);
        runTo(3_000);
        assertTrue(done.isEmpty());
    }

    /** MoonCast and the system UI answering MAIN/HOME are not the launcher it reaches. */
    @Test public void moonCastAndTheSystemUiAreNoLaunchers() {
        for (String app : new String[] {OWN, CardRemoteHearing.SYSTEM_UI}) {
            done.clear();
            hearing.event(WINDOW, app, 0);
            link.laid(card);
            hearing.laid(List.of(new Launchers.Candidate(app, 0)));
            press(UP, 1_000, app);
            press(DOWN, 2_000, null);
            runTo(3_000);
            assertTrue(app, done.isEmpty());
            link.lifted(card);
            hearing.lifted();
        }
    }

    /** Events of other types are not heard. */
    @Test public void otherEventsAreNotHeard() {
        cardOverTheLauncher();
        hearing.event(AccessibilityEvent.TYPE_VIEW_CLICKED, STORE, 1_500);
        press(DOWN, 2_000, null);
        runTo(3_000);
        assertEquals(List.of("take"), done);
    }
}
