package tv.mooncast.receiver.bubble;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.card.BubbleRegion;

/** Caller, selected launcher, lifetime, and queue bounds at the placement decision boundary. */
public class BubblePlacementRequestsTest {
    private static final String OWNER = "tv.example.launcher";
    private static final BubbleRegion FIRST = new BubbleRegion(0, 0, .5f, .5f);
    private static final BubbleRegion LAST = new BubbleRegion(.1f, .1f, .9f, .9f);

    @Test public void anUnselectedOrForeignPackageCannotEnqueueWork() {
        Fixture f = new Fixture();
        assertFalse(f.requests.request(7, OWNER, null, FIRST));
        assertFalse(f.requests.request(7, OWNER, f.token, null));
        assertFalse(f.requests.request(42, OWNER, f.token, FIRST));
        assertFalse(f.requests.request(7, "tv.example.foreign", f.token, FIRST));
        f.home = false;
        assertFalse(f.requests.request(7, OWNER, f.token, FIRST));
        assertTrue(f.queue.isEmpty());
        assertTrue(f.shown.isEmpty());
    }

    @Test public void launcherAndUidOwnershipAreCheckedAgainAfterPosting() {
        for (boolean launcherChange : new boolean[] {false, true}) {
            Fixture f = new Fixture();
            assertTrue(f.requests.request(7, OWNER, f.token, FIRST));
            if (launcherChange) f.home = false;
            else f.owned = false;
            f.advance(0);
            assertNull(f.current());
            assertEquals(0, f.token.links);
        }
    }

    @Test public void frequentRequestsAreIgnoredWithoutQueuedReplay() {
        Fixture f = new Fixture();
        assertTrue(f.requests.request(7, OWNER, f.token, FIRST));
        for (int i = 0; i < 1000; i++) {
            assertFalse(f.requests.request(7, OWNER, f.token, LAST));
        }
        assertEquals(1, f.queue.size());
        f.advance(0);
        assertSame(FIRST, f.current());
        f.advance(249);
        assertFalse(f.requests.request(7, OWNER, f.token, LAST));
        assertTrue(f.queue.isEmpty());
        f.advance(250);
        assertSame(FIRST, f.current());
        assertTrue(f.requests.request(7, OWNER, f.token, LAST));
        f.advance(250);
        assertSame(LAST, f.current());
        assertEquals(2, f.shown.size());
        assertEquals(1, f.token.links);
    }

    @Test public void ignoredFloodsDoNotQueryPackageOwnershipOrTheHomeAgain() {
        Fixture f = new Fixture();
        assertFalse(f.requests.request(42, OWNER, f.token, FIRST));
        assertTrue(f.requests.request(7, OWNER, f.token, FIRST));
        f.ownsCalls = f.homeCalls = 0;
        for (int i = 0; i < 1000; i++) {
            assertFalse(f.requests.request(7, OWNER, f.token, LAST));
        }
        assertEquals(0, f.ownsCalls);
        assertEquals(0, f.homeCalls);
        f.advance(0);
        f.ownsCalls = f.homeCalls = 0;
        assertFalse(f.requests.request(7, OWNER, f.token, LAST));
        assertEquals(0, f.ownsCalls);
        assertEquals(0, f.homeCalls);
    }

    @Test public void aStalledMainThreadNeverAccumulatesMoreThanOnePendingRequest() {
        Fixture f = new Fixture();
        assertTrue(f.requests.request(7, OWNER, f.token, FIRST));
        f.now = 10000;
        assertFalse(f.requests.request(7, OWNER, f.token, LAST));
        assertEquals(1, f.queue.size());
        f.advance(10000);
        assertSame(FIRST, f.current());
    }

    @Test public void withdrawalAfterPauseDoesNotWaitForTheRateLimit() {
        Fixture f = new Fixture();
        f.requests.request(7, OWNER, f.token, FIRST);
        f.advance(0);
        f.requests.request(7, OWNER, f.token, LAST);
        f.home = false;
        assertTrue(f.requests.clear(7, OWNER, f.token));
        assertEquals(1, f.queue.size());
        f.advance(1);
        assertNull(f.current());
        assertEquals(0, f.token.links);
        assertTrue(f.queue.isEmpty());
    }

    @Test public void withdrawalDoesNotResetTheRequestRate() {
        Fixture f = new Fixture();
        f.requests.request(7, OWNER, f.token, FIRST);
        f.advance(0);
        assertTrue(f.requests.clear(7, OWNER, f.token));
        f.advance(1);
        assertNull(f.current());
        assertFalse(f.requests.request(7, OWNER, f.token, LAST));
        assertTrue(f.queue.isEmpty());
        f.advance(250);
        assertTrue(f.requests.request(7, OWNER, f.token, LAST));
        f.advance(250);
        assertSame(LAST, f.current());
    }

    @Test public void aDifferentOwnerOrTokenCannotClearTheActiveRequest() {
        Fixture f = new Fixture();
        f.requests.request(7, OWNER, f.token, FIRST);
        f.advance(0);
        assertFalse(f.requests.clear(42, OWNER, f.token));
        assertFalse(f.requests.clear(7, "tv.example.foreign", f.token));
        assertFalse(f.requests.clear(7, OWNER, new Token()));
        assertSame(FIRST, f.current());
        assertTrue(f.queue.isEmpty());
    }

    @Test public void changingTheSelectedLauncherRestoresDefaultWithoutResumingAnOldRequest() {
        Fixture f = new Fixture();
        f.requests.request(7, OWNER, f.token, FIRST);
        f.advance(0);
        f.home = false;
        f.requests.refresh();
        f.advance(1);
        assertNull(f.current());
        f.home = true;
        f.requests.refresh();
        f.advance(500);
        assertNull(f.current());
        assertTrue(f.queue.isEmpty());
    }

    @Test public void aDeadQueuedTokenIsNeverAppliedAndAnActiveDeathRestoresDefault() {
        Fixture f = new Fixture();
        f.requests.request(7, OWNER, f.token, FIRST);
        f.token.alive = false;
        f.advance(0);
        assertNull(f.current());
        f.token.alive = true;
        f.advance(250);
        f.requests.request(7, OWNER, f.token, LAST);
        f.advance(250);
        f.token.die();
        f.advance(251);
        assertNull(f.current());
        assertEquals(0, f.token.links);
    }

    @Test public void anOldDeathCallbackCannotWithdrawAReplacement() {
        Fixture f = new Fixture();
        f.requests.request(7, OWNER, f.token, FIRST);
        f.advance(0);
        Runnable staleDeath = f.token.death;
        Token replacement = new Token();
        f.advance(250);
        f.requests.request(7, OWNER, replacement, LAST);
        f.advance(250);
        staleDeath.run();
        assertTrue(f.queue.isEmpty());
        f.advance(251);
        assertSame(LAST, f.current());
        assertEquals(1, replacement.links);
    }

    @Test public void closingRemovesQueuedWorkAndTheRecipient() {
        Fixture f = new Fixture();
        f.requests.request(7, OWNER, f.token, FIRST);
        f.advance(0);
        f.advance(250);
        f.requests.request(7, OWNER, f.token, LAST);
        f.requests.close();
        assertTrue(f.queue.isEmpty());
        assertNull(f.current());
        assertEquals(0, f.token.links);
        assertFalse(f.requests.request(7, OWNER, f.token, FIRST));
    }

    @Test public void revokingTheScopeUnlinksActiveAndInvalidatesEveryQueuedCallback() {
        Fixture f = new Fixture();
        f.requests.request(7, OWNER, f.token, FIRST);
        Runnable firstDelivery = f.queue.get(0);
        f.advance(0);
        Runnable oldDeath = f.token.death;
        f.advance(250);
        Token next = new Token();
        f.requests.request(7, OWNER, next, LAST);
        Runnable pendingDelivery = f.queue.get(0);
        f.requests.revoke();
        assertTrue(f.queue.isEmpty());
        assertEquals(0, f.token.links);
        assertEquals(0, next.links);
        assertNull(f.current());
        firstDelivery.run();
        pendingDelivery.run();
        oldDeath.run();
        assertTrue(f.queue.isEmpty());
        assertNull(f.current());
        f.advance(500);
        assertTrue(f.requests.request(7, OWNER, next, LAST));
        firstDelivery.run();
        pendingDelivery.run();
        assertNull(f.current());
        f.advance(500);
        assertSame(LAST, f.current());
    }

    @Test public void reapplyingChecksTheActiveOwnerAtThatExactApplication() {
        for (boolean homeChanged : new boolean[] {false, true}) {
            Fixture f = new Fixture();
            f.requests.request(7, OWNER, f.token, FIRST);
            f.advance(0);
            f.requests.reapply();
            assertSame(FIRST, f.current());
            if (homeChanged) f.home = false;
            else f.owned = false;
            f.requests.reapply();
            assertNull(f.current());
            assertEquals(0, f.token.links);
        }
    }

    @Test public void reapplyingCannotDeliverANewQueuedRequestEarly() {
        Fixture f = new Fixture();
        f.requests.request(7, OWNER, f.token, FIRST);
        f.advance(0);
        f.advance(250);
        f.requests.request(7, OWNER, new Token(), LAST);
        f.requests.reapply();
        assertSame(FIRST, f.current());
        assertEquals(1, f.queue.size());
        f.advance(250);
        assertSame(LAST, f.current());
        f.requests.revoke();
        f.requests.reapply();
        assertNull(f.current());
        assertTrue(f.queue.isEmpty());
    }

    @Test public void withdrawingAPendingTokenDoesNotClearADifferentActiveToken() {
        for (boolean sameToken : new boolean[] {false, true}) {
            Fixture f = new Fixture();
            f.requests.request(7, OWNER, f.token, FIRST);
            f.advance(0);
            f.advance(250);
            Token pending = sameToken ? f.token : new Token();
            f.requests.request(7, OWNER, pending, LAST);
            assertTrue(f.requests.clear(7, OWNER, pending));
            f.advance(250);
            if (sameToken) assertNull(f.current());
            else assertSame(FIRST, f.current());
        }
    }

    @Test public void aRevokedScopeCannotResetTheRateLimit() {
        Fixture f = new Fixture();
        assertTrue(f.requests.request(7, OWNER, f.token, FIRST));
        f.requests.revoke();
        assertFalse(f.requests.request(7, OWNER, f.token, LAST));
        assertTrue(f.queue.isEmpty());
    }

    static final class Token implements BubblePlacementRequests.Token {
        boolean alive = true;
        int links;
        Runnable death;
        @Override public Object key() { return this; }
        @Override public boolean isAlive() { return alive; }
        @Override public boolean link(Runnable died) { death = died; links++; return alive; }
        @Override public void unlink(Runnable died) { death = null; links--; }
        void die() { alive = false; death.run(); }
    }

    private static final class Fixture implements BubblePlacementRequests.Authority,
            BubblePlacementRequests.Queue {
        final Token token = new Token();
        final List<Runnable> queue = new ArrayList<>();
        final List<Long> due = new ArrayList<>();
        final List<BubbleRegion> shown = new ArrayList<>();
        long now;
        final BubblePlacementRequests requests = new BubblePlacementRequests(this, this,
                () -> now, shown::add);
        boolean home = true, owned = true;
        int ownsCalls, homeCalls;
        @Override public boolean owns(int uid, String name) {
            ownsCalls++;
            return owned && uid == 7 && OWNER.equals(name);
        }
        @Override public boolean isCurrentHome(int uid, String name) {
            homeCalls++;
            return home;
        }
        @Override public void postDelayed(Runnable task, long delay) {
            queue.add(task); due.add(now + delay);
        }
        @Override public void remove(Runnable task) {
            int index = queue.indexOf(task);
            if (index >= 0) { queue.remove(index); due.remove(index); }
        }
        void advance(long until) {
            now = until;
            while (!queue.isEmpty() && due.get(0) <= until) {
                Runnable task = queue.remove(0);
                due.remove(0);
                task.run();
            }
        }
        BubbleRegion current() { return shown.isEmpty() ? null : shown.get(shown.size() - 1); }
    }
}
