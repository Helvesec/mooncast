package tv.mooncast.receiver.card;

import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** One running snapshot, one latest request and one replaceable publication per music screen. */
final class MusicCoverPreparation<S, R> {
    static final int MAX_SIDE = 768;
    record Request<S>(S source, int version, int width, int height, float corner) { }
    @FunctionalInterface interface Factory<S, R> { R prepare(Request<S> request); }

    private final Executor worker;
    private final Executor ui;
    private final Factory<S, R> factory;
    private final Consumer<R> release;
    private final Consumer<R> completed;
    private final Runnable drainTask = this::drain;
    private final Runnable publishTask = this::publish;
    private Request<S> requested;
    private Request<S> pending;
    private R ready;
    private long generation;
    private long readyGeneration;
    private boolean running;
    private boolean posted;

    MusicCoverPreparation(Executor worker, Executor ui, Factory<S, R> factory,
            Consumer<R> release, Consumer<R> completed) {
        this.worker = worker;
        this.ui = ui;
        this.factory = factory;
        this.release = release;
        this.completed = completed;
    }

    /** Refreshing a stable image neither allocates a request nor queues another worker. */
    boolean request(S source, int version, int width, int height, float corner) {
        R obsolete;
        boolean start;
        synchronized (this) {
            if (requested != null && requested.source == source && requested.version == version
                    && requested.width == width && requested.height == height
                    && requested.corner == corner) return false;
            requested = new Request<>(source, version, width, height, corner);
            pending = requested;
            generation++;
            obsolete = ready;
            ready = null;
            start = !running;
            running = true;
        }
        discard(obsolete);
        if (start) worker.execute(drainTask);
        return true;
    }

    private void drain() {
        while (true) {
            Request<S> request;
            long ticket;
            synchronized (this) {
                request = pending;
                pending = null;
                ticket = generation;
                if (request == null) { running = false; return; }
            }
            R prepared;
            try { prepared = factory.prepare(request); }
            catch (RuntimeException | OutOfMemoryError failure) { prepared = null; }
            R obsolete;
            boolean enqueue;
            synchronized (this) {
                if (ticket != generation) {
                    obsolete = prepared;
                    enqueue = false;
                } else {
                    obsolete = ready;
                    ready = prepared;
                    readyGeneration = ticket;
                    enqueue = !posted;
                    posted = true;
                }
            }
            discard(obsolete);
            if (enqueue) ui.execute(publishTask);
        }
    }

    /** This runs on the same UI executor as request and close; ownership goes to the renderer. */
    private void publish() {
        R result;
        boolean wanted;
        synchronized (this) {
            result = ready;
            ready = null;
            wanted = requested != null && readyGeneration == generation;
            posted = false;
        }
        if (wanted) completed.accept(result);
        else discard(result);
    }

    /** Invalidates both the worker and the posted callback without waiting for either. */
    void close() {
        R obsolete;
        synchronized (this) {
            generation++;
            requested = null;
            pending = null;
            obsolete = ready;
            ready = null;
        }
        discard(obsolete);
    }

    private void discard(R value) { if (value != null) release.accept(value); }

    static float resolution(int width, int height) {
        return Math.min(1f, MAX_SIDE / (float) Math.max(1, Math.max(width, height)));
    }
}
