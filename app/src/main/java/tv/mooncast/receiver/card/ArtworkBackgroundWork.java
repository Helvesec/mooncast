package tv.mooncast.receiver.card;

import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/** One presentation's latest artwork request, prepared off-thread and delivered if still wanted. */
final class ArtworkBackgroundWork<T> {
    private final Executor worker;
    private final Executor publish;
    @FunctionalInterface interface Preparation<T> { T apply(T source, float titleTop); }
    private final Preparation<T> prepare;
    private T requested;
    private int revision;
    private float titleTop;
    private T pending;
    private T ready;
    private long readyGeneration;
    private Consumer<T> callback;
    private long generation;
    private boolean seen;
    private boolean running;
    private boolean publicationQueued;

    ArtworkBackgroundWork(Executor worker, Executor publish, UnaryOperator<T> prepare) {
        this(worker, publish, (source, top) -> prepare.apply(source));
    }

    ArtworkBackgroundWork(Executor worker, Executor publish, Preparation<T> prepare) {
        this.worker = worker;
        this.publish = publish;
        this.prepare = prepare;
    }

    /** Repeated refreshes reuse the request; a newer cover replaces work not yet started. */
    void request(T cover, int version, Consumer<T> completed) {
        request(cover, version, .52f, completed);
    }

    synchronized void request(T cover, int version, float top, Consumer<T> completed) {
        if (seen && cover == requested && version == revision && top == titleTop) return;
        seen = true;
        requested = cover;
        revision = version;
        titleTop = top;
        generation++;
        pending = cover;
        ready = null;
        callback = completed;
        if (cover == null) completed.accept(null);
        else if (!running) {
            running = true;
            worker.execute(this::drain);
        }
    }

    private void drain() {
        while (true) {
            T cover;
            long ticket;
            float top;
            synchronized (this) {
                cover = pending;
                pending = null;
                ticket = generation;
                top = titleTop;
                if (cover == null) { running = false; return; }
            }
            T prepared = prepare.apply(cover, top);
            boolean enqueue;
            synchronized (this) {
                if (ticket != generation) continue;
                ready = prepared;
                readyGeneration = ticket;
                enqueue = !publicationQueued;
                publicationQueued = true;
            }
            // The queued task owns no image: newer results replace this one bounded slot.
            if (enqueue) publish.execute(this::publishPrepared);
        }
    }

    private void publishPrepared() {
        T prepared;
        Consumer<T> done;
        synchronized (this) {
            prepared = ready;
            ready = null;
            done = readyGeneration == generation ? callback : null;
            publicationQueued = false;
        }
        if (done != null) done.accept(prepared);
    }

    /** Invalidates both in-flight work and already posted results, releasing pending covers. */
    synchronized void close() {
        generation++;
        requested = null;
        pending = null;
        ready = null;
        callback = null;
        revision = 0;
        seen = false;
    }
}
