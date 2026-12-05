package tv.mooncast.receiver.bubble;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import tv.mooncast.receiver.card.BubbleRegion;

/** Slow package lookups cannot hold the placement lock or revive a revoked request. */
public class BubblePlacementConcurrencyTest {
    private static final String HOME = "example.launcher";
    private static final BubbleRegion AREA = new BubbleRegion(0, 0, .8f, .7f);

    @Test public void everyAuthorityLookupRunsOutsideThePlacementMonitor() {
        Rig r = new Rig();
        assertTrue(r.request(7));
        r.drain();
        r.requests.refresh();
        r.requests.reapply();
        assertTrue(r.requests.clear(7, HOME, r.token));
        r.drain();
        assertTrue(r.lookups >= 8);
        assertNull(r.last);
    }

    @Test public void aStalledForeignLookupDoesNotHoldTheLockNeededToRevoke() throws Exception {
        Rig r = new Rig(); r.block = true;
        AtomicBoolean accepted = new AtomicBoolean();
        Thread caller = new Thread(() -> accepted.set(r.request(42)));
        Thread main = new Thread(() -> { r.requests.revoke(); r.revoked.countDown(); });
        try {
            caller.start();
            assertTrue(r.entered.await(2, TimeUnit.SECONDS));
            main.start();
            assertTrue("revoke must not wait for PackageManager", r.revoked.await(1, TimeUnit.SECONDS));
        } finally {
            r.release.countDown(); caller.join(2000); main.join(2000);
        }
        assertFalse(caller.isAlive()); assertFalse(main.isAlive());
        assertFalse(accepted.get());
    }

    @Test public void aRequestWhoseLookupCrossesRevocationCannotBeQueued() throws Exception {
        Rig r = new Rig(); r.block = true;
        AtomicBoolean accepted = new AtomicBoolean();
        Thread caller = new Thread(() -> accepted.set(r.request(7)));
        try {
            caller.start();
            assertTrue(r.entered.await(2, TimeUnit.SECONDS));
            r.requests.revoke();
        } finally { r.release.countDown(); caller.join(2000); }
        assertFalse(caller.isAlive());
        assertFalse(accepted.get());
        assertTrue(r.tasks.isEmpty());
        assertFalse(r.requests.hasPreference());
    }

    @Test public void aWithdrawalDuringDeliveryLookupCannotApplyItsOldSnapshot() throws Exception {
        Rig r = new Rig(); assertTrue(r.request(7));
        Runnable queued = r.tasks.remove(0);
        r.block = true;
        Thread main = new Thread(queued);
        try {
            main.start();
            assertTrue(r.entered.await(2, TimeUnit.SECONDS));
            assertTrue(r.requests.clear(7, HOME, r.token));
        } finally { r.release.countDown(); main.join(2000); }
        assertFalse(main.isAlive());
        r.drain();
        assertFalse(r.requests.hasPreference());
        assertNull(r.last);
        assertEquals(0, r.token.links);
    }

    private static final class Rig implements BubblePlacementRequests.Authority,
            BubblePlacementRequests.Queue {
        final BubblePlacementRequestsTest.Token token = new BubblePlacementRequestsTest.Token();
        final List<Runnable> tasks = new ArrayList<>();
        final CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        final CountDownLatch revoked = new CountDownLatch(1);
        final BubblePlacementRequests requests = new BubblePlacementRequests(this, this,
                () -> 0, region -> last = region);
        volatile boolean block;
        BubbleRegion last;
        int lookups;
        public boolean owns(int uid, String name) {
            outsideMonitor();
            return HOME.equals(name);
        }
        public boolean isCurrentHome(int uid, String name) {
            outsideMonitor();
            if (block) {
                entered.countDown();
                try { if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("lookup held"); }
                catch (InterruptedException e) { throw new AssertionError(e); }
            }
            return uid == 7;
        }
        private void outsideMonitor() {
            assertFalse("authority under placement lock", Thread.holdsLock(requests));
            lookups++;
        }
        public synchronized void postDelayed(Runnable task, long delay) { tasks.add(task); }
        public synchronized void remove(Runnable task) { tasks.remove(task); }
        boolean request(int uid) { return requests.request(uid, HOME, token, AREA); }
        void drain() { while (!tasks.isEmpty()) tasks.remove(0).run(); }
    }
}
