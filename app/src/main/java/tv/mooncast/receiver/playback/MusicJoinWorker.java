package tv.mooncast.receiver.playback;

import java.util.PriorityQueue;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

/** Prestarted preparation worker; submitting a preallocated request never acquires its lock. */
final class MusicJoinWorker {
    private record Retry(long dueNs, MusicJoinPreparation preparation) implements Comparable<Retry> {
        @Override public int compareTo(Retry other) { return Long.compare(dueNs, other.dueNs); }
    }

    private final AtomicReference<MusicJoinPreparation> incoming = new AtomicReference<>();
    private final PriorityQueue<Retry> waiting = new PriorityQueue<>();
    private final Thread thread;
    private volatile int warmups;

    MusicJoinWorker() {
        thread = new Thread(this::run, "music-join-preparation");
        thread.setDaemon(true);
        thread.start();
    }

    /** One request per preparation; next is immutable once that request is published. */
    void submit(MusicJoinPreparation preparation) {
        MusicJoinPreparation previous;
        do {
            previous = incoming.get();
            preparation.nextRequest = previous;
        } while (!incoming.compareAndSet(previous, preparation));
        LockSupport.unpark(thread);
    }

    /** Only the preparation worker allocates or modifies its delayed work queue. */
    void retry(MusicJoinPreparation preparation) {
        waiting.add(new Retry(System.nanoTime() + 5_000_000L, preparation));
    }

    private void run() {
        MusicJoinWarmup.run();
        warmups++;
        while (true) {
            MusicJoinPreparation requests = incoming.getAndSet(null);
            while (requests != null) {
                MusicJoinPreparation next = requests.nextRequest;
                requests.nextRequest = null;
                prepare(requests);
                requests = next;
            }
            Retry next;
            while ((next = waiting.peek()) != null && next.dueNs <= System.nanoTime()) {
                prepare(waiting.remove().preparation);
                if (incoming.get() != null) break;
            }
            if (incoming.get() != null) continue;
            if (next == null) LockSupport.park(this);
            else LockSupport.parkNanos(this, Math.max(1, next.dueNs - System.nanoTime()));
        }
    }

    private static void prepare(MusicJoinPreparation request) {
        try { request.prepare(); }
        catch (RuntimeException failure) { request.workerFailed(); }
    }
}
