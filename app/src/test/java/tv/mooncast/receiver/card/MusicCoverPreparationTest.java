package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.junit.Test;

/** Exercises the real queue and ownership policy without a native Bitmap or a UI looper. */
public final class MusicCoverPreparationTest {
    @Test public void repeatedFramesShareOneOffThreadSnapshotEvenAfterFailure() {
        Fixture f = new Fixture();
        f.failed = true;
        for (int i = 0; i < 100; i++) f.request("one");
        assertEquals(1, f.worker.tasks.size());
        assertEquals(0, f.prepared.size());
        f.worker.next();
        assertEquals(List.of("one"), f.prepared);
        assertEquals(0, f.delivered.size());
        f.ui.next();
        assertEquals(1, f.delivered.size());
        assertNull(f.delivered.get(0));
        f.request("one");
        assertTrue(f.worker.tasks.isEmpty());
    }

    @Test public void replacingTheCoverKeepsOnlyTheLastPendingRequest() {
        Fixture f = new Fixture();
        f.during = cover -> {
            if (cover.equals("one")) {
                f.request("two");
                f.request("three");
            }
        };
        f.request("one");
        f.worker.next();
        assertEquals(List.of("one", "three"), f.prepared);
        assertEquals(List.of("snapshot:one"), f.released);
        assertEquals(1, f.ui.tasks.size());
        assertTrue(f.worker.tasks.isEmpty());
        f.ui.next();
        assertEquals(List.of("snapshot:three"), f.delivered);
    }

    @Test public void aBlockedUiRetainsOnlyOneResultAndReleasesEverySupersededSnapshot() {
        Fixture f = new Fixture();
        for (int i = 0; i < 100; i++) {
            f.request("cover" + i);
            f.worker.next();
            assertEquals(1, f.ui.tasks.size());
        }
        assertEquals(99, f.released.size());
        f.ui.next();
        assertEquals(List.of("snapshot:cover99"), f.delivered);
    }

    @Test public void aNewRequestCannotDisplayThePreviousPostedSnapshot() {
        Fixture f = new Fixture();
        f.request("one");
        f.worker.next();
        f.request("two");
        assertEquals(List.of("snapshot:one"), f.released);
        f.ui.next();
        assertTrue(f.delivered.isEmpty());
        f.worker.next();
        f.ui.next();
        assertEquals(List.of("snapshot:two"), f.delivered);
    }

    @Test public void leavingReleasesAPostedResultAndInvalidatesItsCallback() {
        Fixture f = new Fixture();
        f.request("one");
        f.worker.next();
        f.work.close();
        assertEquals(List.of("snapshot:one"), f.released);
        f.ui.next();
        assertTrue(f.delivered.isEmpty());
        f.request("one");
        f.worker.next();
        f.ui.next();
        assertEquals(List.of("snapshot:one"), f.delivered);
    }

    @Test public void leavingBeforePreparationStartsReleasesItsSource() {
        Fixture f = new Fixture();
        f.request("one");
        f.work.close();
        f.worker.next();
        assertTrue(f.prepared.isEmpty());
        assertTrue(f.ui.tasks.isEmpty());
        f.request("two");
        f.worker.next();
        f.ui.next();
        assertEquals(List.of("snapshot:two"), f.delivered);
    }

    @Test public void closingNeverWaitsForTheSnapshotAndTheLateResultIsReleased() throws Exception {
        ManualExecutor ui = new ManualExecutor();
        CountDownLatch entered = new CountDownLatch(1), finish = new CountDownLatch(1);
        List<String> released = new ArrayList<>();
        Thread[] thread = new Thread[1];
        MusicCoverPreparation<String, String> work = new MusicCoverPreparation<>(task -> {
            thread[0] = new Thread(task);
            thread[0].start();
        }, ui, request -> {
            entered.countDown();
            try { assertTrue(finish.await(2, TimeUnit.SECONDS)); }
            catch (InterruptedException e) { throw new AssertionError(e); }
            return "pixels";
        }, released::add, ignored -> fail("An abandoned screen must not be redrawn"));
        work.request("one", 1, 700, 700, 40);
        assertTrue(entered.await(2, TimeUnit.SECONDS));
        try {
            work.close();
            assertTrue(thread[0].isAlive());
        } finally {
            finish.countDown();
            thread[0].join(2000);
        }
        assertFalse(thread[0].isAlive());
        assertEquals(List.of("pixels"), released);
        assertTrue(ui.tasks.isEmpty());
    }

    @Test public void anAllocationFailureKeepsTheFallbackAndDoesNotStrandTheWorker() {
        Fixture f = new Fixture();
        f.during = cover -> { if (cover.equals("one")) throw new OutOfMemoryError("fixture"); };
        f.request("one");
        f.worker.next();
        f.ui.next();
        assertNull(f.delivered.get(0));
        f.request("two");
        f.worker.next();
        f.ui.next();
        assertEquals("snapshot:two", f.delivered.get(1));
    }

    @Test public void changedSizeCornerOrPixelsReprepareButStableFramesDoNot() {
        Fixture f = new Fixture();
        assertTrue(f.work.request("one", 1, 350, 350, 20));
        assertFalse(f.work.request("one", 1, 350, 350, 20));
        assertTrue(f.work.request("one", 2, 350, 350, 20));
        assertTrue(f.work.request("one", 2, 700, 700, 20));
        assertTrue(f.work.request("one", 2, 700, 700, 40));
        f.worker.next();
        f.ui.next();
        assertEquals(1, f.prepared.size());
    }

    @Test public void aSnapshotFitsItsMemoryBudgetWithoutUpscalingTheTelevisionCover() {
        for (int width : new int[] {1, 355, 710, 768, 1920, 3840, 7680}) {
            for (int height : new int[] {1, 355, 710, 1080, 2160, 4320}) {
                float scale = MusicCoverPreparation.resolution(width, height);
                int w = Math.max(1, Math.round(width * scale));
                int h = Math.max(1, Math.round(height * scale));
                assertTrue(w <= 768 && h <= 768);
                assertTrue(4L * w * h <= 2_359_296);
                assertTrue(scale > 0 && scale <= 1);
                if (Math.max(width, height) <= 768) assertEquals(1, scale, 0);
            }
        }
    }

    private static final class Fixture {
        final ManualExecutor worker = new ManualExecutor(), ui = new ManualExecutor();
        final List<String> prepared = new ArrayList<>(), released = new ArrayList<>();
        final List<String> delivered = new ArrayList<>();
        Consumer<String> during = ignored -> { };
        boolean failed;
        final MusicCoverPreparation<String, String> work = new MusicCoverPreparation<>(
                worker, ui, request -> {
                    prepared.add(request.source());
                    during.accept(request.source());
                    return failed ? null : "snapshot:" + request.source();
                }, released::add, delivered::add);
        void request(String source) { work.request(source, 1, 700, 700, 40); }
    }

    private static final class ManualExecutor implements Executor {
        final ArrayDeque<Runnable> tasks = new ArrayDeque<>();
        @Override public void execute(Runnable task) { tasks.addLast(task); }
        void next() { tasks.removeFirst().run(); }
    }
}
