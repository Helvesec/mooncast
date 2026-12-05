package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;
import org.junit.Test;

/**
 * When Down at the bottom of the launcher gives the card of the music the remote: the sequences of keys the bench of 19
 * played on an Android TV launcher, replayed with what the launcher said of its focus. The
 * launcher reported a move 7 to 25 ms after each Down that moved its focus, and nothing at
 * its last row.
 */
public class CardReachTest {
    private static final String HOME = "com.google.android.tvlauncher";
    private static final String STORE = "com.android.vending";
    private static final String OWN = "tv.mooncast.receiver";
    private static final String SYSTEM_UI = "com.android.systemui";
    /** A window of another app that comes over the launcher without leaving it. */
    private static final String PANEL = "org.example.tv.volume";
    private static final int DOWN = KeyEvent.KEYCODE_DPAD_DOWN;
    private static final int UP = KeyEvent.KEYCODE_DPAD_UP;
    private static final int RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT;

    /** The tasks the reach asked to run later, by when they are due. */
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

    private final PriorityQueue<Task> tasks = new PriorityQueue<>();
    private long now;
    private long made;
    /** What the reach did: "take" or "give back", with when. */
    private final List<String> done = new ArrayList<>();
    private boolean holds;
    private final CardReach reach = new CardReach(java.util.Set.of(OWN, SYSTEM_UI),
            (task, delayMs) -> tasks.add(new Task(now + delayMs, made++, task)),
            () -> holds, new CardReach.Hands() {
                @Override public void take() {
                    holds = true;
                    done.add("take at " + now);
                }

                @Override public void giveBack() {
                    holds = false;
                    done.add("give back at " + now);
                }
            });

    /** Lets the time run to {@code until}, running what is due. */
    private void runTo(long until) {
        while (!tasks.isEmpty() && tasks.peek().dueMs <= until) {
            Task due = tasks.poll();
            now = Math.max(now, due.dueMs);
            due.run.run();
        }
        now = Math.max(now, until);
    }

    /** The launcher in front, the card laid, the service just turned on. */
    private void cardOverTheLauncher() {
        reach.onWindowOpened(HOME);
        reach.onCardLaid(java.util.Set.of(HOME));
    }

    /**
     * A press of {@code code} at {@code at}, let go 40 ms later; the launcher says a move
     * {@code movedAfter} ms after it, or nothing when it is negative.
     */
    private void press(int code, long at, long movedAfter, String front) {
        runTo(at);
        reach.onKey(code, true, 0, at);
        if (movedAfter >= 0 && movedAfter < 40) {
            runTo(at + movedAfter);
            reach.onFocusMoved(front, at + movedAfter);
        }
        runTo(at + 40);
        reach.onKey(code, false, 0, at + 40);
        if (movedAfter >= 40) {
            runTo(at + movedAfter);
            reach.onFocusMoved(front, at + movedAfter);
        }
    }

    /**
     * Downs every {@code everyMs} from the top of a launcher of {@code rows} rows below its
     * focus, then {@code more} at its last row.
     */
    private long downs(long from, long everyMs, int rows, int more) {
        long at = from;
        for (int row = 0; row < rows + more; row++) {
            press(DOWN, at, row < rows ? 7 + (row * 7) % 19 : -1, HOME);
            at += everyMs;
        }
        return at;
    }

    @Test public void theNamesOfItsTimes() {
        assertEquals(200, CardReach.SETTLE_MS);
        assertEquals(300, CardReach.MOVE_FOLLOWS_KEY_MS);
        assertEquals(500, CardReach.DENIED_WITHIN_MS);
        assertEquals(400, CardReach.REST_MS);
    }

    /** A Down every 0.9 s: the card takes the remote at the last row, 200 ms after the Down. */
    @Test public void aDownEveryNineTenthsTakesAtTheLastRowOnly() {
        cardOverTheLauncher();
        long last = downs(1_000, 900, 4, 1) - 900;
        runTo(last + 1_000);
        assertEquals(List.of("take at " + (last + CardReach.SETTLE_MS)), done);
    }

    /**
     * A Down every quarter of a second: the first at the last row comes 227 ms after the last
     * move of the launcher, before it rests, and takes nothing; the next takes, 200 ms after it.
     * It took at the first until then.
     */
    @Test public void aDownEveryQuarterSecondTakesAtTheSecondDownOfTheLastRow() {
        cardOverTheLauncher();
        long last = downs(1_000, 250, 6, 1) - 250;
        runTo(last + 1_000);
        assertTrue(done.toString(), done.isEmpty());
        press(DOWN, last + 1_000, -1, HOME);
        runTo(last + 2_000);
        assertEquals(List.of("take at " + (last + 1_000 + CardReach.SETTLE_MS)), done);
    }

    /** Bursts of 2, 3, 4 and 10 Downs 70 ms apart, all in the middle of the list: nothing. */
    @Test public void burstsInTheMiddleOfTheListTakeNothing() {
        cardOverTheLauncher();
        long at = 1_000;
        for (int burst : new int[] {2, 3, 4, 10}) {
            at = downs(at, 70, burst, 0) + 1_500;
        }
        runTo(at);
        assertTrue(done.toString(), done.isEmpty());
    }

    /**
     * A burst that reaches the last row: the Downs past it come before the 200 ms of the one
     * before are over, and the card takes the remote once, after the last.
     */
    @Test public void aBurstThatReachesTheBottomTakesOnceAfterItsLastDown() {
        cardOverTheLauncher();
        long last = downs(1_000, 70, 3, 7) - 70;
        runTo(last + 1_000);
        assertEquals(List.of("take at " + (last + CardReach.SETTLE_MS)), done);
    }

    /**
     * Just turned on, the service has not heard the launcher say a move yet: the first Down at
     * the bottom takes nothing, while one after a move does.
     */
    @Test public void aLauncherNotHeardYetIsNeverTakenFrom() {
        cardOverTheLauncher();
        press(DOWN, 1_000, -1, HOME);
        runTo(2_000);
        assertTrue(done.isEmpty());
        press(UP, 2_000, 9, HOME);
        press(DOWN, 3_000, 12, HOME);
        press(DOWN, 4_000, -1, HOME);
        runTo(5_000);
        assertEquals(List.of("take at 4200"), done);
    }

    /** A launcher that never says its moves: the card is never taken, wherever its focus is. */
    @Test public void aSilentLauncherIsNeverTakenFrom() {
        cardOverTheLauncher();
        downs(1_000, 900, 0, 8);
        runTo(10_000);
        assertTrue(done.isEmpty());
    }

    /** A move said long after an arrow does not show that the launcher says its moves. */
    @Test public void aMoveLongAfterAnArrowSaysNothingOfTheLauncher() {
        cardOverTheLauncher();
        press(RIGHT, 1_000, CardReach.MOVE_FOLLOWS_KEY_MS + 50, HOME);
        press(DOWN, 2_000, -1, HOME);
        runTo(3_000);
        assertTrue(done.isEmpty());
    }

    /** Another app in front, the Play Store, whose focus may not move: no Down is taken. */
    @Test public void anotherAppInFrontIsNeverTakenFrom() {
        cardOverTheLauncher();
        downs(1_000, 900, 2, 0);
        reach.onWindowOpened(STORE);
        press(DOWN, 4_000, -1, STORE);
        press(DOWN, 5_000, -1, STORE);
        runTo(6_000);
        assertTrue(done.isEmpty());
    }

    /** The windows of MoonCast itself, the card among them, leave the app in front as it was. */
    @Test public void theWindowsOfMoonCastLeaveTheAppInFront() {
        cardOverTheLauncher();
        long last = downs(1_000, 900, 2, 0);
        reach.onWindowOpened(OWN);
        press(DOWN, last, -1, HOME);
        runTo(last + 1_000);
        assertEquals(List.of("take at " + (last + CardReach.SETTLE_MS)), done);
    }

    /** The launcher says a move after the 200 ms, no key in between: the take is undone. */
    @Test public void aTakeTheLauncherDeniesIsUndone() {
        cardOverTheLauncher();
        long last = downs(1_000, 900, 2, 0);
        press(DOWN, last, CardReach.SETTLE_MS + 150, HOME);
        runTo(last + 2_000);
        assertEquals(List.of("take at " + (last + 200), "give back at " + (last + 350)), done);
    }

    /** A move of the launcher after a key the card took is not a denial. */
    @Test public void aMoveAfterAKeyOfTheCardIsNoDenial() {
        cardOverTheLauncher();
        long last = downs(1_000, 900, 2, 0);
        press(DOWN, last, -1, HOME);
        runTo(last + 250);
        reach.onKey(DOWN, true, 0, last + 300);
        reach.onFocusMoved(HOME, last + 320);
        runTo(last + 2_000);
        assertEquals(List.of("take at " + (last + 200)), done);
    }

    /**
     * A Down held down from above: the service hears its press and its release only, Android
     * repeats it to the launcher alone, which moves to its last row and says so. Nothing is
     * taken, even once the launcher is at its last row.
     */
    @Test public void aDownHeldDownFromAboveTakesNothing() {
        cardOverTheLauncher();
        long last = downs(1_000, 900, 2, 0);
        runTo(last);
        reach.onKey(DOWN, true, 0, last);
        for (long moved : new long[] {12, 412, 462}) {
            runTo(last + moved);
            reach.onFocusMoved(HOME, last + moved);
        }
        runTo(last + 1_500);
        reach.onKey(DOWN, false, 0, last + 1_500);
        runTo(last + 3_000);
        assertTrue(done.toString(), done.isEmpty());
    }

    /**
     * A Down held down 1.5 s at the last row takes the remote as it is let go, as a press does
     * because the service never hears it repeat.
     */
    @Test public void aDownHeldDownAtTheLastRowTakesAsItIsLetGo() {
        cardOverTheLauncher();
        long last = downs(1_000, 900, 2, 0);
        runTo(last);
        reach.onKey(DOWN, true, 0, last);
        runTo(last + 1_500);
        assertTrue(done.isEmpty());
        reach.onKey(DOWN, false, 0, last + 1_500);
        runTo(last + 3_000);
        assertEquals(List.of("take at " + (last + 1_500)), done);
    }

    /** A repeat of Down that comes anyway is no press: it takes nothing. */
    @Test public void aRepeatOfDownThatComesAnywayTakesNothing() {
        cardOverTheLauncher();
        long last = downs(1_000, 900, 2, 0);
        runTo(last);
        reach.onKey(DOWN, true, 1, last);
        runTo(last + 100);
        reach.onKey(DOWN, false, 0, last + 100);
        runTo(last + 1_000);
        assertTrue(done.isEmpty());
    }

    /** A Down let go after the 200 ms takes the remote as it is let go. */
    @Test public void aSlowDownTakesAsItIsLetGo() {
        cardOverTheLauncher();
        long last = downs(1_000, 900, 2, 0);
        runTo(last);
        reach.onKey(DOWN, true, 0, last);
        runTo(last + 300);
        assertTrue(done.isEmpty());
        reach.onKey(DOWN, false, 0, last + 300);
        runTo(last + 1_000);
        assertEquals(List.of("take at " + (last + 300)), done);
    }

    /** Another key between the Down and the end of its 200 ms: nothing. */
    @Test public void anotherKeyInBetweenTakesNothing() {
        cardOverTheLauncher();
        long last = downs(1_000, 900, 2, 0);
        press(DOWN, last, -1, HOME);
        reach.onKey(KeyEvent.KEYCODE_VOLUME_UP, true, 0, last + 100);
        runTo(last + 1_000);
        assertTrue(done.isEmpty());
    }

    /** The card lifted within the 200 ms, or one that holds the remote already: nothing. */
    @Test public void noCardOrACardThatHoldsTakesNothing() {
        cardOverTheLauncher();
        long last = downs(1_000, 900, 2, 0);
        press(DOWN, last, -1, HOME);
        reach.onCardLifted();
        runTo(last + 1_000);
        assertTrue(done.isEmpty());
        reach.onCardLaid(java.util.Set.of(HOME));
        holds = true;
        press(DOWN, last + 2_000, -1, HOME);
        runTo(last + 3_000);
        assertTrue(done.isEmpty());
    }

    /** A window of another app opens while the card holds the remote: it gives it back. */
    @Test public void aWindowOfAnotherAppTakesTheRemoteBack() {
        cardOverTheLauncher();
        long last = downs(1_000, 900, 2, 1);
        runTo(last + 500);
        assertEquals(1, done.size());
        reach.onWindowOpened(OWN);
        assertEquals(1, done.size());
        reach.onWindowOpened(STORE);
        assertEquals(List.of("take at " + (last - 900 + 200), "give back at " + (last + 500)),
                done);
    }

    /**
     * The volume panel of Android, a window of its system UI, neither takes the remote back
     * nor stands for the app in front. The card keeps the remote on the first volume press.
     */
    @Test public void theVolumePanelLeavesTheRemoteToTheCard() {
        cardOverTheLauncher();
        long last = downs(1_000, 900, 2, 1);
        runTo(last + 500);
        assertEquals(1, done.size());
        reach.onKey(KeyEvent.KEYCODE_VOLUME_UP, true, 0, last + 600);
        reach.onWindowOpened(SYSTEM_UI);
        runTo(last + 3_000);
        assertEquals(1, done.size());
        holds = false;
        press(DOWN, last + 4_000, -1, HOME);
        runTo(last + 5_000);
        assertEquals(List.of("take at " + (last - 900 + 200), "take at " + (last + 4_200)), done);
    }

    /**
     * A window of an app other than MoonCast and the system UI comes over the launcher while
     * the card holds the remote (the volume panel of a maker, a window laid by another app):
     * the card gives the remote back. The launcher is still in front, and says so as its
     * focus follows the arrows again: Down at its bottom gives the card the remote again.
     */
    @Test public void aWindowOverTheLauncherLeavesItInFrontOnceItMovesAgain() {
        cardOverTheLauncher();
        long last = downs(1_000, 900, 2, 1);
        runTo(last + 600);
        reach.onKey(KeyEvent.KEYCODE_VOLUME_UP, true, 0, last + 600);
        reach.onWindowOpened(PANEL);
        assertEquals(List.of("take at " + (last - 900 + 200), "give back at " + (last + 600)),
                done);
        press(UP, last + 1_000, 9, HOME);
        press(DOWN, last + 2_000, 12, HOME);
        press(DOWN, last + 3_000, -1, HOME);
        runTo(last + 4_000);
        assertEquals(List.of("take at " + (last - 900 + 200), "give back at " + (last + 600),
                "take at " + (last + 3_200)), done);
    }

    /**
     * The service connected while the launcher is in front hears no window come in front: the
     * launcher shows it is, as its focus follows the arrows.
     */
    @Test public void aServiceConnectedOverTheLauncherTakesOnceTheLauncherMoves() {
        reach.onCardLaid(java.util.Set.of(HOME));
        press(DOWN, 1_000, -1, HOME);
        runTo(2_000);
        assertTrue(done.isEmpty());
        press(UP, 2_000, 9, HOME);
        press(DOWN, 3_000, 12, HOME);
        press(DOWN, 4_000, -1, HOME);
        runTo(5_000);
        assertEquals(List.of("take at 4200"), done);
    }

    /** The Play Store in front says the moves of its own focus: they are not the launcher's. */
    @Test public void theMovesOfAnotherAppNeverStandForTheLauncher() {
        cardOverTheLauncher();
        downs(1_000, 900, 2, 0);
        reach.onWindowOpened(STORE);
        press(UP, 4_000, 9, STORE);
        press(DOWN, 5_000, 12, STORE);
        press(DOWN, 6_000, -1, STORE);
        runTo(7_000);
        assertTrue(done.toString(), done.isEmpty());
    }

    /**
     * A window of the system UI that takes the keys (the dialog of a debugging by USB) leaves
     * the launcher in front as far as its windows say, but its focus follows the arrows: it
     * hears them, and Down at its last button takes nothing.
     */
    @Test public void aWindowOfTheSystemThatHearsTheArrowsIsNoLauncher() {
        cardOverTheLauncher();
        long last = downs(1_000, 900, 2, 0);
        reach.onWindowOpened(SYSTEM_UI);
        press(DOWN, last, 10, SYSTEM_UI);
        press(DOWN, last + 1_000, -1, SYSTEM_UI);
        runTo(last + 2_000);
        assertTrue(done.toString(), done.isEmpty());
        // Gone, the launcher says its moves again and is in front.
        press(UP, last + 3_000, 9, HOME);
        press(DOWN, last + 4_000, -1, HOME);
        runTo(last + 5_000);
        assertEquals(List.of("take at " + (last + 4_200)), done);
    }

    /**
     * A dialog of the system UI that takes the keys says its focus as it opens, no arrow
     * before it; the volume panel does not.
     * Down as its first key, its focus already on its last row, takes nothing under it. Gone,
     * the launcher is in front again once its focus follows an arrow.
     */
    @Test public void aDialogOfTheSystemThatSaysItsFocusAsItOpensIsNoLauncher() {
        cardOverTheLauncher();
        long last = downs(1_000, 900, 2, 0);
        runTo(last);
        reach.onWindowOpened(SYSTEM_UI);
        reach.onFocusMoved(SYSTEM_UI, last);
        press(DOWN, last + 1_000, -1, SYSTEM_UI);
        runTo(last + 2_000);
        assertTrue(done.toString(), done.isEmpty());
        press(UP, last + 3_000, 9, HOME);
        press(DOWN, last + 4_000, -1, HOME);
        runTo(last + 5_000);
        assertEquals(List.of("take at " + (last + 4_200)), done);
    }

    /**
     * A dialog of the system UI opens while the card holds the remote, and says its focus as
     * it opens: it took the keys, and the card gives the remote back. The card kept every
     * arrow and OK, which turned the sound of the music off under the dialog "Audio output";
     * only Back gave the remote back. Gone, the
     * launcher says its window, and Down at its bottom takes the remote again.
     */
    @Test public void aDialogOfTheSystemOpenedWhileTheCardHoldsTakesTheRemoteBack() {
        cardOverTheLauncher();
        long last = downs(1_000, 900, 2, 1);
        runTo(last + 500);
        assertEquals(1, done.size());

        reach.onWindowOpened(SYSTEM_UI);
        reach.onFocusMoved(SYSTEM_UI, last + 500);

        assertEquals(List.of("take at " + (last - 900 + 200), "give back at " + (last + 500)),
                done);
        press(DOWN, last + 1_500, -1, SYSTEM_UI);
        runTo(last + 2_500);
        assertEquals("Down under it takes nothing", 2, done.size());
        reach.onWindowOpened(HOME);
        press(DOWN, last + 3_000, -1, HOME);
        runTo(last + 4_000);
        assertEquals(List.of("take at " + (last - 900 + 200), "give back at " + (last + 500),
                "take at " + (last + 3_200)), done);
    }

    // ---- The launcher at rest ----

    /**
     * A page of the reference layout slides: its focus moves 50 ms after a Down, and a second Down 120 ms
     * after the first is swallowed, with no move. It is no last row: nothing is taken.
     */
    @Test public void aDownWhileTheLauncherStillMovesTakesNothing() {
        cardOverTheLauncher();
        long last = downs(1_000, 900, 2, 0);
        press(DOWN, last, 50, HOME);
        press(DOWN, last + 120, -1, HOME);
        runTo(last + 2_000);
        assertTrue(done.toString(), done.isEmpty());
    }

    /** Once the launcher rests, Down where it does not move takes the remote. */
    @Test public void aDownOnceTheLauncherRestsTakesTheRemote() {
        cardOverTheLauncher();
        long last = downs(1_000, 900, 2, 0);
        press(DOWN, last, 50, HOME);
        press(DOWN, last + 120, -1, HOME);
        press(DOWN, last + 50 + CardReach.REST_MS, -1, HOME);
        runTo(last + 2_000);
        assertEquals(List.of("take at " + (last + 50 + CardReach.REST_MS
                + CardReach.SETTLE_MS)), done);
    }

    /** A move of the launcher with no arrow before it, as a page that slides on, counts too. */
    @Test public void anyMoveOfTheLauncherKeepsItFromResting() {
        cardOverTheLauncher();
        long last = downs(1_000, 900, 2, 0);
        runTo(last);
        reach.onFocusMoved(HOME, last);
        press(DOWN, last + CardReach.REST_MS - 1, -1, HOME);
        runTo(last + 2_000);
        assertTrue(done.toString(), done.isEmpty());
    }

    // ---- Launchers that are not the default ----

    private static final String REFERENCE_LAUNCHER = "tv.reference.launcher";

    /** A take at the bottom of {@code launcher}, heard once, its window in front. */
    private void takenAtTheBottomOf(String launcher, long from) {
        reach.onWindowOpened(launcher);
        press(UP, from, 9, launcher);
        press(DOWN, from + 1_000, 12, launcher);
        press(DOWN, from + 2_000, -1, launcher);
        runTo(from + 3_000);
    }

    /**
     * A Philips television, where no launcher is chosen and Android answers its own
     * chooser: the reference layout in front is a launcher all the same, and Down at its bottom takes.
     */
    @Test public void withNoDefaultLauncherTheOneInFrontIsTakenFrom() {
        reach.onCardLaid(java.util.Set.of(REFERENCE_LAUNCHER, HOME));
        takenAtTheBottomOf(REFERENCE_LAUNCHER, 1_000);
        assertEquals(List.of("take at 3200"), done);
    }

    /** One launcher chosen, another opened as an app: in front, it is taken from. */
    @Test public void aLauncherThatIsNotTheDefaultIsTakenFromWhenInFront() {
        reach.onCardLaid(java.util.Set.of(HOME, REFERENCE_LAUNCHER));
        takenAtTheBottomOf(HOME, 1_000);
        reach.onWindowOpened(REFERENCE_LAUNCHER);
        assertEquals(List.of("take at 3200", "give back at 4000"), done);
        takenAtTheBottomOf(REFERENCE_LAUNCHER, 5_000);
        assertEquals("take at 7200", done.get(2));
    }

    /** One launcher heard saying its moves does not show that another one says them. */
    @Test public void theMovesOfOneLauncherNeverStandForAnother() {
        reach.onCardLaid(java.util.Set.of(HOME, REFERENCE_LAUNCHER));
        reach.onWindowOpened(HOME);
        press(UP, 1_000, 9, HOME);
        reach.onWindowOpened(REFERENCE_LAUNCHER);
        press(DOWN, 2_000, -1, REFERENCE_LAUNCHER);
        runTo(3_000);
        assertTrue(done.toString(), done.isEmpty());
    }

    /**
     * The focus of another launcher than the one the card was taken over moves: a window of it
     * took the keys, as for any other app, and the card gives them back.
     */
    @Test public void aMoveOfAnotherLauncherTakesTheRemoteBack() {
        reach.onCardLaid(java.util.Set.of(HOME, REFERENCE_LAUNCHER));
        takenAtTheBottomOf(REFERENCE_LAUNCHER, 1_000);
        reach.onFocusMoved(HOME, 4_000);
        assertEquals(List.of("take at 3200", "give back at 4000"), done);
    }

    /** The focus of an app that is no launcher moves: it took the keys, the card lets them go. */
    @Test public void aMoveOfAnAppThatIsNoLauncherStillTakesTheRemoteBack() {
        reach.onCardLaid(java.util.Set.of(HOME, REFERENCE_LAUNCHER));
        takenAtTheBottomOf(REFERENCE_LAUNCHER, 1_000);
        reach.onFocusMoved(SYSTEM_UI, 4_000);
        assertEquals(List.of("take at 3200", "give back at 4000"), done);
    }

    /** No launcher on the device but those set aside: nothing is ever taken. */
    @Test public void noLauncherAtAllTakesNothing() {
        reach.onCardLaid(java.util.Set.of());
        takenAtTheBottomOf(HOME, 1_000);
        assertTrue(done.toString(), done.isEmpty());
    }

    /**
     * The launcher says a move of its focus with no arrow within 300 ms before it, another app
     * in front: that does not bring it in front, and Down takes nothing. No test said it: the
     * launcher brought in front by any move of its focus passed them all.
     */
    @Test public void aMoveOfTheLauncherWithNoArrowDoesNotBringItInFront() {
        cardOverTheLauncher();
        downs(1_000, 900, 2, 0);
        reach.onWindowOpened(STORE);
        runTo(4_000);

        reach.onFocusMoved(HOME, 4_000);
        press(DOWN, 5_000, -1, STORE);
        runTo(6_000);

        assertTrue(done.toString(), done.isEmpty());
    }
}
