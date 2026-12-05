package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.ArrayDeque;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.LongSupplier;
import org.junit.Test;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;

public class MusicJoinContentionTest {
    @Test public void previewSkipsAContendedWorkerSnapshotWithoutWaiting() throws Exception {
        preview(false);
    }

    @Test public void aFinishedPreparationDoesNotEnterTheWorkerSnapshotLock() throws Exception {
        preview(true);
    }

    private static void preview(boolean finished) throws Exception {
        MusicJoinPreparation plan = new MusicJoinPreparation(MusicJoinTestInput.FORMAT,
                MusicJoinTestInput.DEVICES);
        MusicJoinTestInput.field(plan, "finished", finished);
        AudioQueue<AudioPlayer.Arrival> queue = new AudioQueue<>(MusicJoinTestInput.FORMAT);
        try (HeldSnapshot held = new HeldSnapshot(plan)) {
            CountDownLatch done = new CountDownLatch(1);
            Thread audio = new Thread(() -> { plan.preview(queue); done.countDown(); }, "test-audio-preview");
            audio.start();
            try { assertTrue("preview must skip a worker-owned snapshot", done.await(500, TimeUnit.MILLISECONDS)); }
            finally { held.release.countDown(); audio.join(2000); }
        }
    }

    @Test public void packetOfferDoesNotInheritThePreparationWorkersLock() throws Exception {
        SimulatedOutput.Clock time = new SimulatedOutput.Clock();
        SenderClock clock = new SenderClock();
        clock.onExchange(time.now, time.now, time.now, time.now);
        AudioPlayer.Devices devices = new AudioPlayer.Devices() {
            @Override public AudioDecoder decoder(AudioFormat format) { return new PcmDecoder(); }
            @Override public PcmOutput output(AudioFormat format, ReceiverLog log) { return new SimulatedOutput(time); }
            @Override public LongSupplier nanoTime() { return () -> time.now; }
        };
        AudioPlayer player = new AudioPlayer(MusicJoinTestInput.FORMAT, clock, new PlaybackDelay(),
                new PlaybackStats(false), ReceiverLog.NONE, 1, devices, new ResumeGate(() -> time.now));
        player.turn(false);
        MusicJoinPreparation plan = new MusicJoinPreparation(MusicJoinTestInput.FORMAT, devices);
        SoundResume resume = (SoundResume) MusicJoinTestInput.field(player, "resume");
        MusicJoinTestInput.field(resume, "preparation", plan);
        @SuppressWarnings("unchecked")
        ArrayDeque<SoundPiece> ready = (ArrayDeque<SoundPiece>) MusicJoinTestInput.field(resume, "ready");
        ready.add(new SoundPiece(0, 352, new short[704], time.now + 100_000_000L, time.now).heldAt(0, time.now + 100_000_000L));
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch turned = new CountDownLatch(1), offered = new CountDownLatch(1);
        try (HeldSnapshot held = new HeldSnapshot(plan)) {
            Thread audio = new Thread(() -> {
                try { player.turn(false); } catch (Throwable problem) { failure.set(problem); }
                finally { turned.countDown(); }
            }, "test-audio-turn");
            audio.start();
            long deadline = System.nanoTime() + 1_000_000_000L;
            while (turned.getCount() != 0 && audio.getState() != Thread.State.BLOCKED
                    && System.nanoTime() < deadline) Thread.yield();
            Thread network = new Thread(() -> {
                player.offer(SentFrames.frame(new byte[1408], 352, time.now)); offered.countDown();
            }, "test-packet-offer");
            network.start();
            try {
                assertTrue("offer must not wait for the preparation worker through queueLock",
                        offered.await(500, TimeUnit.MILLISECONDS));
                assertTrue("the audio turn must skip the busy preview", turned.await(500, TimeUnit.MILLISECONDS));
                if (failure.get() != null) throw new AssertionError(failure.get());
            } finally {
                held.release.countDown(); audio.join(2000); network.join(2000);
                ((AudioPlayback) MusicJoinTestInput.field(player, "playback")).closeDiagnostic();
            }
        }
    }

    /** Holds precisely the synchronization primitive used by the worker's snapshot copy. */
    private static final class HeldSnapshot implements AutoCloseable {
        final CountDownLatch release = new CountDownLatch(1);
        final Thread owner;
        HeldSnapshot(MusicJoinPreparation plan) throws Exception {
            CountDownLatch entered = new CountDownLatch(1);
            ReentrantLock found;
            try { found = (ReentrantLock) MusicJoinTestInput.field(plan, "previewLock"); }
            catch (NoSuchFieldException previousImplementation) { found = null; }
            ReentrantLock lock = found;
            owner = new Thread(() -> {
                if (lock == null) { synchronized (plan) { hold(entered); } }
                else { lock.lock(); try { hold(entered); } finally { lock.unlock(); } }
            }, "test-preparation-snapshot-owner");
            owner.start();
            assertTrue(entered.await(2, TimeUnit.SECONDS));
        }
        private void hold(CountDownLatch entered) {
            entered.countDown();
            try { release.await(); }
            catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
        }
        @Override public void close() throws InterruptedException { release.countDown(); owner.join(2000); }
    }
}
