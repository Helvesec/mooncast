package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;

public class LifetimeWatchTest {
    private static final long MINUTE = Lifetime.LAST_MINUTE_MS;

    private final AppFront front = new AppFront();
    private final FakeTimer timer = new FakeTimer();
    private final List<String> said = new ArrayList<>();
    /** What was asked of the lock that keeps the processor awake, in order. */
    private final List<String> awake = new ArrayList<>();
    private DeviceKind kind = DeviceKind.HANDHELD;
    private boolean serves;
    /** What the sender is served holds locks of its own: a session, a video, a photo. */
    private boolean underLocks;
    private int ends;
    private final LifetimeWatch watch = new LifetimeWatch(front, timer,
            new LifetimeWatch.Host() {
                @Override public DeviceKind kind() { return kind; }

                @Override public boolean servesASender() { return serves; }

                @Override public boolean servesUnderLocks() { return underLocks; }

                @Override public long nowMs() { return timer.now; }

                @Override public void stopForGood() { ends++; }
            },
            new ReceiverLog() {
                @Override public void info(String message) { said.add(message); }

                @Override public void warn(String message, Throwable cause) {
                    said.add("WARN " + message);
                }
            },
            new LifetimeWatch.Awake() {
                @Override public void hold(long forMs) { awake.add("hold " + forMs); }

                @Override public void letGo() { awake.add("let go"); }
            });

    /** The home screen opens and the service starts, as when the app is opened. */
    private void openApp() {
        front.onStarted();
        watch.open();
        watch.look();
    }

    private String lastSaid() {
        return said.isEmpty() ? "" : said.get(said.size() - 1);
    }

    @Test public void whileTheAppIsInFrontNothingIsWaitedFor() {
        openApp();
        timer.pass(100 * MINUTE);
        assertEquals(0, ends);
        assertEquals(0, timer.waiting());
        assertTrue(said.isEmpty());
    }

    @Test public void theServiceIsToldToEndAMinuteAfterTheAppWasLeft() {
        openApp();
        timer.pass(5 * MINUTE);
        front.onStopped();
        assertTrue(lastSaid(), lastSaid().contains("stops in 60 s"));
        timer.pass(MINUTE - 1);
        assertEquals(0, ends);
        timer.pass(1);
        assertEquals(1, ends);
        assertTrue(lastSaid(), lastSaid().endsWith("the receiver stops"));
    }

    @Test public void itIsToldOnceAndNothingIsLookedAtAfterwards() {
        openApp();
        front.onStopped();
        timer.pass(MINUTE);
        int lines = said.size();
        // The service is on its way out; what still reaches it changes nothing.
        watch.look();
        front.onStarted();
        front.onStopped();
        timer.pass(10 * MINUTE);
        assertEquals(1, ends);
        assertEquals(0, timer.waiting());
        assertEquals(lines, said.size());
    }

    @Test public void comingBackBeforeTheMinuteIsOverKeepsTheReceiver() {
        openApp();
        front.onStopped();
        timer.pass(MINUTE - 1);
        front.onStarted();
        assertEquals("The receiver stays: the app is back in front", lastSaid());
        assertEquals(0, timer.waiting());
        timer.pass(100 * MINUTE);
        assertEquals(0, ends);
    }

    @Test public void leavingAgainGivesAWholeMinute() {
        openApp();
        front.onStopped();
        timer.pass(MINUTE - 1);
        front.onStarted();
        timer.pass(10);
        front.onStopped();
        timer.pass(MINUTE - 1);
        assertEquals(0, ends);
        timer.pass(1);
        assertEquals(1, ends);
    }

    /** The device is turned: the system takes the home screen down and builds it again. */
    @Test public void aScreenTheSystemBuildsAgainStartsNoLastMinute() {
        openApp();
        front.onStoppedToBeRebuilt();
        front.onStarted();
        front.onRebuilt();
        assertTrue(said.toString(), said.isEmpty());
        assertTrue(awake.toString(), awake.isEmpty());
        assertEquals(0, timer.waiting());
        timer.pass(100 * MINUTE);
        assertEquals(0, ends);
    }

    /** The viewer leaves the app while music plays: it goes on, display on or off. */
    @Test public void aSessionKeepsTheReceiverBehindForAsLongAsItLasts() {
        openApp();
        serves = true;
        watch.look();
        front.onStopped();
        timer.pass(500 * MINUTE);
        assertEquals(0, ends);
        assertTrue(said.toString(), said.isEmpty());
    }

    @Test public void theMinuteRunsFromTheEndOfASessionThatEndsBehind() {
        openApp();
        serves = true;
        watch.look();
        front.onStopped();
        timer.pass(30 * MINUTE + 1_234);
        // The service says so when a session ends.
        serves = false;
        watch.look();
        assertTrue(lastSaid(), lastSaid().contains("stops in 60 s"));
        timer.pass(MINUTE - 1);
        assertEquals(0, ends);
        timer.pass(1);
        assertEquals(1, ends);
    }

    /** A sender that was only connected leaves without the service being told. */
    @Test public void aSenderThatLeavesUntoldIsFoundGoneAtTheNextLook() {
        openApp();
        serves = true;
        front.onStopped();
        timer.pass(3 * Lifetime.LOOK_AGAIN_MS);
        serves = false;
        timer.pass(Lifetime.LOOK_AGAIN_MS);
        assertTrue(lastSaid(), lastSaid().contains("stops in 60 s"));
        timer.pass(MINUTE - 1);
        assertEquals(0, ends);
        timer.pass(1);
        assertEquals(1, ends);
    }

    @Test public void aSenderThatArrivesDuringTheLastMinuteKeepsTheReceiver() {
        openApp();
        front.onStopped();
        timer.pass(MINUTE / 2);
        serves = true;
        watch.look();
        assertEquals("A sender is served: the receiver stays", lastSaid());
        timer.pass(100 * MINUTE);
        assertEquals(0, ends);
    }

    /**
     * A sender connects twenty seconds into the last minute, opens no session and leaves
     * twenty seconds later: the receiver stops a minute after it left, not after the app
     * was left.
     */
    @Test public void aSenderThatOnlyConnectedDuringTheLastMinuteGivesAWholeMinuteWhenItLeaves() {
        openApp();
        front.onStopped();
        timer.pass(MINUTE / 3);
        serves = true;
        watch.onSenderConnected();
        assertEquals("A sender is served: the receiver stays", lastSaid());
        timer.pass(MINUTE / 3);
        serves = false;
        // Found gone at the next look, as nothing tells of a sender that leaves.
        timer.pass(Lifetime.LOOK_AGAIN_MS);
        assertTrue(lastSaid(), lastSaid().startsWith("The app is not in front"));
        timer.pass(MINUTE - 1);
        assertEquals(0, ends);
        timer.pass(1);
        assertEquals(1, ends);
    }

    /** Gone before the main thread looked: the coming alone starts the minute afresh. */
    @Test public void aSenderThatCameAndLeftAtOnceDuringTheLastMinuteGivesAWholeMinute() {
        openApp();
        front.onStopped();
        timer.pass(MINUTE - 1);
        watch.onSenderConnected();
        assertEquals("A sender came and left: the receiver stops in 60 s from now unless the"
                + " app or a sender comes back", lastSaid());
        timer.pass(MINUTE - 1);
        assertEquals(0, ends);
        timer.pass(1);
        assertEquals(1, ends);
        assertTrue(lastSaid(), lastSaid().endsWith("the receiver stops"));
    }

    @Test public void aSenderThatConnectsWhileTheAppIsInFrontIsNotSpokenOf() {
        openApp();
        serves = true;
        watch.onSenderConnected();
        serves = false;
        watch.onSenderConnected();
        assertTrue(said.toString(), said.isEmpty());
        assertEquals(0, timer.waiting());
    }

    @Test public void aSenderThatConnectsToAServiceThatWentAwayChangesNothing() {
        openApp();
        front.onStopped();
        timer.pass(MINUTE);
        int lines = said.size();
        watch.onSenderConnected();
        assertEquals(1, ends);
        assertEquals(lines, said.size());
        assertEquals(0, timer.waiting());
    }

    /** One that connected without a session, which nothing told: seen when the minute is over. */
    @Test public void aSenderFoundServedWhenTheMinuteIsOverKeepsTheReceiver() {
        openApp();
        front.onStopped();
        timer.pass(MINUTE - 1);
        serves = true;
        timer.pass(10 * MINUTE);
        assertEquals(0, ends);
        serves = false;
        timer.pass(Lifetime.LOOK_AGAIN_MS + MINUTE);
        assertEquals(1, ends);
    }

    @Test public void aTelevisionIsNeverToldToEnd() {
        kind = DeviceKind.TELEVISION;
        openApp();
        front.onStopped();
        timer.pass(1000 * MINUTE);
        assertEquals(0, ends);
        assertEquals(0, timer.waiting());
        assertTrue(said.isEmpty());
    }

    /** A bench imposes the kind of a receiver that runs, and the service looks. */
    @Test public void aDeviceThatBecomesATelevisionDuringTheLastMinuteRunsOn() {
        openApp();
        front.onStopped();
        timer.pass(MINUTE / 2);
        kind = DeviceKind.TELEVISION;
        watch.look();
        assertEquals("The receiver stays: this device is a television", lastSaid());
        timer.pass(100 * MINUTE);
        assertEquals(0, ends);
    }

    /** Started with no screen of the app in front, which a bench can do. */
    @Test public void aServiceStartedBehindIsGivenItsMinute() {
        watch.open();
        watch.look();
        timer.pass(MINUTE - 1);
        assertEquals(0, ends);
        timer.pass(1);
        assertEquals(1, ends);
    }

    @Test public void aServiceThatWentAwayIsNotToldToEnd() {
        openApp();
        front.onStopped();
        watch.close();
        assertEquals(0, timer.waiting());
        timer.pass(10 * MINUTE);
        front.onStarted();
        front.onStopped();
        watch.look();
        assertEquals(0, ends);
        assertEquals(0, timer.waiting());
    }

    // ---- The processor kept awake through the last minute ----

    private static final String HELD = "hold " + (MINUTE + LifetimeWatch.CLOSING_MS);

    @Test public void theProcessorIsKeptAwakeThroughTheLastMinuteAndTheClosing() {
        openApp();
        assertTrue(awake.isEmpty());
        front.onStopped();
        assertEquals(List.of(HELD), awake);
        timer.pass(MINUTE);
        assertEquals(1, ends);
        // Not let go: the service still has its announcement to withdraw, and the lock
        // falls by itself.
        watch.close();
        assertEquals(List.of(HELD), awake);
    }

    @Test public void itIsLetGoWhenTheAppComesBack() {
        openApp();
        front.onStopped();
        timer.pass(MINUTE / 2);
        front.onStarted();
        assertEquals(List.of(HELD, "let go"), awake);
        front.onStopped();
        assertEquals(List.of(HELD, "let go", HELD), awake);
    }

    /** The session of a sender has locks of its own. */
    @Test public void itIsLetGoWhenASessionOpensAndNotHeldWhileItLasts() {
        openApp();
        front.onStopped();
        serves = true;
        underLocks = true;
        watch.look();
        assertEquals(List.of(HELD, "let go"), awake);
        timer.pass(10 * MINUTE);
        assertEquals(List.of(HELD, "let go"), awake);
    }

    // ---- And from look to look, for a sender that keeps nothing awake itself ----

    private static final String TO_NEXT_LOOK =
            "hold " + (Lifetime.LOOK_AGAIN_MS + LifetimeWatch.LATE_LOOK_MS);

    /**
     * A sender connects during the last minute and opens no session. The lock of the
     * minute was let go at its coming, as if it had brought locks of its own, and nothing
     * kept the processor awake until the look that found it gone: twenty seconds on the
     * bench, in which a telephone that fell asleep took no look at all, and kept its
     * receiver announced until it next woke.
     */
    @Test public void itStaysHeldForASenderThatOnlyConnectsDuringTheLastMinute() {
        openApp();
        front.onStopped();
        timer.pass(MINUTE / 3);
        serves = true;
        watch.onSenderConnected();
        assertEquals(List.of(HELD, TO_NEXT_LOOK), awake);

        // Held anew at each look, for as long as the sender is found there.
        timer.pass(3 * Lifetime.LOOK_AGAIN_MS);
        assertEquals(List.of(HELD, TO_NEXT_LOOK, TO_NEXT_LOOK, TO_NEXT_LOOK, TO_NEXT_LOOK),
                awake);
        serves = false;
        timer.pass(Lifetime.LOOK_AGAIN_MS);
        // Found gone: held through the minute that begins, and never let go meanwhile.
        assertEquals(List.of(HELD, TO_NEXT_LOOK, TO_NEXT_LOOK, TO_NEXT_LOOK, TO_NEXT_LOOK,
                HELD), awake);
        timer.pass(MINUTE);
        assertEquals(1, ends);
        assertFalse(awake.toString(), awake.contains("let go"));
    }

    /** What is held to the next look lasts longer than the wait for it. */
    @Test public void whatIsHeldToTheNextLookOutlastsTheWaitForIt() {
        assertTrue(Lifetime.LOOK_AGAIN_MS + LifetimeWatch.LATE_LOOK_MS > Lifetime.LOOK_AGAIN_MS);
        openApp();
        serves = true;
        front.onStopped();
        assertEquals(List.of(TO_NEXT_LOOK), awake);
        assertEquals(1, timer.waiting());
        assertEquals(Lifetime.LOOK_AGAIN_MS, timer.nextIn());
    }

    /** A sender that was only connected when the app was left, as one found at the end of a minute. */
    @Test public void itIsHeldForASenderOnlyConnectedWhenTheAppIsLeft() {
        openApp();
        serves = true;
        watch.onSenderConnected();
        assertTrue(awake.toString(), awake.isEmpty());
        front.onStopped();
        timer.pass(Lifetime.LOOK_AGAIN_MS);
        assertEquals(List.of(TO_NEXT_LOOK, TO_NEXT_LOOK), awake);
    }

    /** The session ends and its locks with it, and its sender stays connected a while. */
    @Test public void itIsHeldForTheSenderThatStaysConnectedWhenItsSessionEnds() {
        openApp();
        serves = true;
        underLocks = true;
        front.onStopped();
        timer.pass(10 * MINUTE);
        assertTrue(awake.toString(), awake.isEmpty());
        // The service says so when a session ends.
        underLocks = false;
        watch.look();
        assertEquals(List.of(TO_NEXT_LOOK), awake);
        serves = false;
        timer.pass(Lifetime.LOOK_AGAIN_MS);
        assertEquals(List.of(TO_NEXT_LOOK, HELD), awake);
    }

    @Test public void itIsLetGoWhenAConnectedSenderOpensItsSession() {
        openApp();
        serves = true;
        front.onStopped();
        underLocks = true;
        watch.look();
        assertEquals(List.of(TO_NEXT_LOOK, "let go"), awake);
        timer.pass(10 * MINUTE);
        assertEquals(List.of(TO_NEXT_LOOK, "let go"), awake);
    }

    @Test public void itIsLetGoWhenTheAppComesBackToAConnectedSender() {
        openApp();
        serves = true;
        front.onStopped();
        front.onStarted();
        assertEquals(List.of(TO_NEXT_LOOK, "let go"), awake);
        timer.pass(10 * MINUTE);
        assertEquals(List.of(TO_NEXT_LOOK, "let go"), awake);
    }

    @Test public void itIsLetGoWhenTheServiceGoesAwayUnderAConnectedSender() {
        openApp();
        serves = true;
        front.onStopped();
        watch.close();
        assertEquals(List.of(TO_NEXT_LOOK, "let go"), awake);
    }

    @Test public void aTelevisionHoldsNothingForAConnectedSender() {
        kind = DeviceKind.TELEVISION;
        openApp();
        serves = true;
        front.onStopped();
        watch.onSenderConnected();
        timer.pass(10 * MINUTE);
        assertTrue(awake.toString(), awake.isEmpty());
    }

    /** The lock was taken for the minute that ran: it is taken anew for the one that begins. */
    @Test public void itIsHeldAnewForTheMinuteASenderThatCameAndLeftStartsAfresh() {
        openApp();
        front.onStopped();
        timer.pass(MINUTE / 2);
        watch.onSenderConnected();
        assertEquals(List.of(HELD, HELD), awake);
    }

    @Test public void aLookDuringTheLastMinuteDoesNotHoldItTwice() {
        openApp();
        front.onStopped();
        timer.pass(MINUTE / 2);
        watch.look();
        assertEquals(List.of(HELD), awake);
    }

    @Test public void itIsLetGoWhenTheServiceGoesAwayDuringTheLastMinute() {
        openApp();
        front.onStopped();
        watch.close();
        assertEquals(List.of(HELD, "let go"), awake);
    }

    @Test public void aTelevisionNeverHoldsIt() {
        kind = DeviceKind.TELEVISION;
        openApp();
        front.onStopped();
        timer.pass(10 * MINUTE);
        watch.close();
        assertTrue(awake.isEmpty());
    }

    /** Runs what is due as its time passes; the clock of the rule is its own. */
    private static final class FakeTimer implements WhileInFront.Timer {
        private final List<Runnable> tasks = new ArrayList<>();
        private final List<Long> dueAt = new ArrayList<>();
        long now = 123_456;

        @Override public void after(long delayMs, Runnable task) {
            tasks.add(task);
            dueAt.add(now + delayMs);
        }

        @Override public void cancel(Runnable task) {
            for (int i = tasks.size() - 1; i >= 0; i--) {
                if (tasks.get(i) == task) {
                    tasks.remove(i);
                    dueAt.remove(i);
                }
            }
        }

        int waiting() {
            return tasks.size();
        }

        /** How long until the first task that waits is due. */
        long nextIn() {
            long first = Long.MAX_VALUE;
            for (long due : dueAt) first = Math.min(first, due);
            return first - now;
        }

        /** Passes time, from one task that is due to the next. */
        void pass(long millis) {
            long end = now + millis;
            while (true) {
                int next = -1;
                for (int i = 0; i < tasks.size(); i++) {
                    if (dueAt.get(i) <= end && (next < 0 || dueAt.get(i) < dueAt.get(next))) {
                        next = i;
                    }
                }
                if (next < 0) break;
                now = Math.max(now, dueAt.remove(next));
                tasks.remove(next).run();
            }
            now = end;
        }
    }
}
