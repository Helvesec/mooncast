package tv.mooncast.receiver;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.bubble.BubblePlacementRequests;
import tv.mooncast.receiver.card.BubbleRegion;

/** The real scope connects IPC, existing accessibility events and bubble lifetime. */
public class BubblePlacementHubTest {
    private static final String HOME = "example.launcher";
    private static final BubbleRegion AREA = new BubbleRegion(0, 0, .8f, .7f);

    @Test public void aLauncherAreaSurvivesEveryBubbleWhileItsActivityStaysInFront() {
        Rig r = new Rig();
        r.request(); r.advance(0);
        for (int session = 0; session < 3; session++) {
            BubblePlacementRequests.Sink nextBubble = region -> r.last = region;
            r.hub.attach(nextBubble);
            assertSame(AREA, r.last);
            r.hub.detach(nextBubble);
            assertNotNull(r.token.death);
            r.last = null;
        }
        r.hub.attach(r.view);
        assertSame(AREA, r.last);
        assertTrue(r.hub.requests().clear(7, HOME, r.token));
        r.advance(1);
        assertNull(r.last);
        assertNull(r.token.death);
    }

    @Test public void removingABubbleDoesNotDiscardAnAlreadyQueuedLauncherRequest() {
        Rig r = new Rig(); r.hub.attach(r.view); r.request();
        r.hub.detach(r.view);
        r.advance(0);
        r.hub.attach(r.view);
        assertSame(AREA, r.last);
    }

    @Test public void anotherAppRevokesAndHomeComingBackDoesNotRestoreTheRequest() {
        Rig r = new Rig(); r.hub.attach(r.view); r.request(); r.advance(0);
        for (String ignored : new String[] {null, "own.app", "com.android.systemui", HOME}) {
            r.hub.windowSeen(ignored); r.advance(0); assertSame(AREA, r.last);
        }
        r.hub.windowSeen("example.video");
        assertNull(r.last); assertTrue(r.tasks.isEmpty());
        r.hub.windowSeen(HOME); r.advance(500); assertNull(r.last);
        r.request(); r.advance(500); assertSame(AREA, r.last);
    }

    @Test public void changingHomeWithoutAccessibilityRevokesWithinOnePoll() {
        Rig r = new Rig(); r.hub.attach(r.view); r.request(); r.advance(0);
        r.home = "example.other";
        r.advance(499); assertSame(AREA, r.last);
        r.advance(500); assertNull(r.last);
        assertTrue(r.tasks.isEmpty());
        r.home = HOME; r.advance(1000); assertNull(r.last);
    }

    @Test public void applicationAtAttachAndConfigurationChangeRevalidatesHomeImmediately() {
        for (boolean attached : new boolean[] {false, true}) {
            Rig r = new Rig(); r.request(); r.advance(0);
            if (attached) r.hub.attach(r.view);
            r.home = "example.other";
            if (attached) r.hub.reapply(); else r.hub.attach(r.view);
            assertNull(r.last); assertTrue(r.tasks.isEmpty());
        }
    }

    @Test public void removingAnOldBubbleDoesNotRemoveTheReplacement() {
        Rig r = new Rig(); r.hub.attach(r.view); r.request(); r.advance(0);
        BubblePlacementRequests.Sink replacement = region -> r.last = region;
        r.hub.attach(replacement); r.hub.detach(r.view);
        assertSame(AREA, r.last);
        r.hub.detach(replacement); assertNotNull(r.token.death);
    }

    @Test public void aDepartingWindowIsFinishedBeforeItsReplacementGetsThePlacement() {
        Rig r = new Rig();
        List<String> events = new ArrayList<>();
        r.hub.attach(r.view);
        r.hub.shown(r.view, () -> {
            events.add("old removed");
            r.hub.gone(r.view);
        });
        r.hub.detach(r.view);
        assertTrue(events.isEmpty()); // An unopposed departure can still animate.
        BubblePlacementRequests.Sink replacement = region -> events.add("next placed");
        r.hub.attach(replacement);
        assertEquals(List.of("old removed", "next placed"), events);
    }

    @Test public void aRefusedReplacementRestoresThePreviousWindowAndItsPlacement() {
        Rig r = new Rig();
        List<String> events = new ArrayList<>();
        r.hub.attach(r.view);
        r.hub.shown(r.view, () -> events.add("previous removed"));
        r.request(); r.advance(0);
        BubblePlacementRequests.Sink replacement = region -> events.add("next placed");
        r.hub.attach(replacement);
        r.last = null;
        r.hub.detach(replacement);
        assertSame(AREA, r.last);
        assertEquals(List.of("next placed"), events);

        r.hub.attach(replacement);
        r.hub.shown(replacement, () -> events.add("next removed"));
        r.hub.detach(r.view);
        r.hub.gone(r.view);
        r.hub.detach(replacement);
        r.hub.attach(r.view);
        assertEquals(List.of("next placed", "next placed", "previous removed", "next removed"),
                events);
    }

    @Test public void callerDeathClearsTheWindowAndStopsPolling() {
        Rig r = new Rig(); r.hub.attach(r.view); r.request(); r.advance(0);
        r.token.alive = false; r.token.death.run(); r.advance(1);
        assertNull(r.last); assertTrue(r.tasks.isEmpty());
    }

    @Test public void foreignWindowEventsDoNoWorkWithoutAPendingOrActiveRequest() {
        Rig r = new Rig(); r.hub.attach(r.view);
        r.resolutions = r.changes = 0;
        for (int i = 0; i < 5; i++) r.hub.windowSeen("example.video");
        assertEquals(0, r.resolutions);
        assertEquals(0, r.changes);
        assertTrue(r.tasks.isEmpty());
        r.request();
        r.hub.windowSeen("example.video");
        r.advance(0);
        assertEquals(1, r.resolutions);
        assertNull(r.last);
    }

    @Test public void retainedPlacementIsNotPolledUntilABubbleIsAttached() {
        Rig r = new Rig(); r.request(); r.advance(0);
        assertTrue(r.tasks.isEmpty());
        r.hub.attach(r.view);
        assertEquals(1, r.tasks.size());
        Runnable oldCheck = r.tasks.get(0).task;
        r.hub.detach(r.view);
        assertTrue(r.tasks.isEmpty());
        r.authorityCalls = 0;
        oldCheck.run(); r.advance(3000);
        assertEquals(0, r.authorityCalls);
        assertTrue(r.tasks.isEmpty());
        r.home = "example.other";
        r.hub.attach(r.view);
        assertNull(r.last);
        assertTrue(r.tasks.isEmpty());
        assertTrue(r.authorityCalls > 0);
    }

    private static final class Token implements BubblePlacementRequests.Token {
        boolean alive = true;
        Runnable death;
        public Object key() { return this; }
        public boolean isAlive() { return alive; }
        public boolean link(Runnable died) { death = died; return alive; }
        public void unlink(Runnable died) { death = null; }
    }
    private static final class Task {
        final Runnable task; final long at;
        Task(Runnable task, long at) { this.task = task; this.at = at; }
    }
    private static final class Rig implements BubblePlacementHub.Home,
            BubblePlacementRequests.Queue {
        String home = HOME;
        long now;
        int resolutions, changes, authorityCalls;
        BubbleRegion last;
        final Token token = new Token();
        final List<Task> tasks = new ArrayList<>();
        final BubblePlacementRequests.Sink view = region -> { changes++; last = region; };
        final BubblePlacementHub hub = new BubblePlacementHub(this, "own.app", this, () -> now);
        public boolean owns(int uid, String name) {
            authorityCalls++; return uid == 7 && HOME.equals(name);
        }
        public boolean isCurrentHome(int uid, String name) {
            authorityCalls++; return name.equals(home);
        }
        public String packageName() { resolutions++; return home; }
        public void postDelayed(Runnable task, long delay) { tasks.add(new Task(task, now + delay)); }
        public void remove(Runnable task) { tasks.removeIf(item -> item.task == task); }
        void request() { assertTrue(hub.requests().request(7, HOME, token, AREA)); }
        void advance(long until) {
            while (true) {
                Task next = tasks.stream().filter(t -> t.at <= until)
                        .min((a, b) -> Long.compare(a.at, b.at)).orElse(null);
                if (next == null) break;
                tasks.remove(next); now = next.at; next.task.run();
            }
            now = until;
        }
    }
}
