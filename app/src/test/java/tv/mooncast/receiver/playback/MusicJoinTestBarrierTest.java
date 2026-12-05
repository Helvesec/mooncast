package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import org.junit.Test;

public class MusicJoinTestBarrierTest {
    @Test public void aSkippedSnapshotIsPublishedAgainBeforeAdvancingTheSimulatedClock() throws Exception {
        MusicJoinTestInput input = new MusicJoinTestInput();
        MusicJoinPreparation plan = new MusicJoinPreparation(MusicJoinTestInput.FORMAT,
                MusicJoinTestInput.DEVICES);
        AudioQueue<AudioPlayer.Arrival> queue = new AudioQueue<>(MusicJoinTestInput.FORMAT);
        plan.preview(queue); // Production already published before a later contended turn.
        int rate = MusicJoinTestInput.RATE, frame = MusicJoinTestInput.FRAME;
        for (int at = rate + frame; at < rate + rate * 450 / 1000; at += frame) {
            queue.add(input.packet(at, at, frame));
        }
        ReentrantLock lock = (ReentrantLock) MusicJoinTestInput.field(plan, "previewLock");
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread fixture = new Thread(() -> {
            try { MusicJoinTestBarrier.prepare(plan, queue); }
            catch (Throwable error) { failure.set(error); }
        }, "test-prefix-barrier");
        lock.lock();
        try {
            plan.begin(input.pieces(frame), rate * 260 / 1000, true);
            fixture.start();
            long until = System.nanoTime() + 1_000_000_000L;
            while (fixture.getState() != Thread.State.TIMED_WAITING && System.nanoTime() < until) {
                java.util.concurrent.locks.LockSupport.parkNanos(100_000L);
            }
            assertEquals("the first preview skipped the occupied exchange", Thread.State.TIMED_WAITING,
                    fixture.getState());
        } finally { lock.unlock(); }
        fixture.join(6000);
        assertFalse("test barrier completed", fixture.isAlive());
        assertNull(failure.get() == null ? "" : failure.get().toString(), failure.get());
        int from = rate - rate / 10;
        assertNotNull(plan.copy(input.pcm, from * 2, frame * 2, from, new short[frame * 2]));
    }
}
