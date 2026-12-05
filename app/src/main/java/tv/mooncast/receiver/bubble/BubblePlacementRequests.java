package tv.mooncast.receiver.bubble;

import java.util.Objects;
import tv.mooncast.receiver.card.BubbleRegion;

/** A trusted current launcher's temporary placement, with one bounded main-thread delivery. */
public final class BubblePlacementRequests {
    public static final long UPDATE_INTERVAL_MS = 250;

    public interface Authority {
        /** Checks the Binder caller's UID against the package it named. */
        boolean owns(int uid, String packageName);
        /** Checks the selected launcher, not proof that its screen is currently visible. */
        boolean isCurrentHome(int uid, String packageName);
    }

    public interface Queue {
        void postDelayed(Runnable task, long delayMs);
        void remove(Runnable task);
    }
    public interface Clock { long now(); }
    public interface Sink { void changed(BubbleRegion region); }
    public interface Token {
        Object key();
        boolean isAlive();
        boolean link(Runnable died);
        void unlink(Runnable died);
    }

    private final Authority authority;
    private final Queue queue;
    private final Clock clock;
    private final Sink sink;
    private Request pending;
    private Request active;
    private Delivery delivery;
    private boolean closed;
    private long nextRequest;
    private long revision;

    public BubblePlacementRequests(Authority authority, Queue queue, Clock clock, Sink sink) {
        this.authority = authority;
        this.queue = queue;
        this.clock = clock;
        this.sink = sink;
    }

    /** Captured Binder identity is checked before posting and again before applying. */
    public boolean request(int uid, String packageName, Token token, BubbleRegion region) {
        if (region == null || !validCaller(uid, packageName, token)) return false;
        long checkedRevision;
        synchronized (this) {
            if (!canRequest()) return false;
            checkedRevision = revision;
        }
        if (!token.isAlive() || !authorized(uid, packageName)) return false;
        synchronized (this) {
            if (!canRequest() || revision != checkedRevision || !token.isAlive()) return false;
            pending = new Request(uid, packageName, token, region);
            nextRequest = clock.now() + UPDATE_INTERVAL_MS;
            revision++;
            enqueue();
            return true;
        }
    }

    /** A screen may withdraw after onPause, but cannot withdraw another token's area. */
    public boolean clear(int uid, String packageName, Token token) {
        if (!validCaller(uid, packageName, token)) return false;
        synchronized (this) {
            if (closed || !matchesCurrent(uid, packageName, token)) return false;
        }
        if (!authority.owns(uid, packageName)) return false;
        synchronized (this) {
            if (closed || !matchesCurrent(uid, packageName, token)) return false;
            if (matches(pending, uid, packageName, token)) pending = null;
            if (matches(active, uid, packageName, token)) active.withdrawn = true;
            revision++;
            enqueue();
            return true;
        }
    }

    public synchronized boolean hasPreference() { return pending != null || active != null; }

    /** Revalidates package ownership and launcher selection; removed requests never resume. */
    public void refresh() {
        Selection selected;
        synchronized (this) {
            if (closed) return;
            selected = selection();
        }
        boolean nextEligible = eligible(selected.pending);
        boolean activeEligible = eligible(selected.active);
        synchronized (this) {
            if (closed) return;
            if (pending == selected.pending && pending != null && !nextEligible) {
                pending = null;
                revision++;
            }
            if (active == selected.active && active != null && !activeEligible) {
                active.withdrawn = true;
                revision++;
                enqueue();
            }
        }
    }

    /** On the main thread: replay only the active area after checking its owner again. */
    public void reapply() {
        Request selected;
        synchronized (this) {
            if (closed) return;
            selected = active;
        }
        boolean allowed = eligible(selected);
        synchronized (this) {
            if (closed || active != selected) return;
            if (active != null && (!allowed || active.withdrawn || !active.token.isAlive())) {
                active.token.unlink(active.died);
                active = null;
                revision++;
            }
            // A new, queued request still goes through its own delivery and validation.
            sink.changed(active == null ? null : active.region);
        }
    }

    /** On the main thread: end the current scope without preventing a later fresh request. */
    public synchronized void revoke() {
        revision++;
        pending = null;
        if (delivery != null) queue.remove(delivery);
        delivery = null;
        if (active != null) active.token.unlink(active.died);
        active = null;
        // Keep the rate limit: repeated withdrawal cannot buy extra placement requests.
        sink.changed(null);
    }

    /** On the main thread: permanently stop this instance and release its current scope. */
    public synchronized void close() {
        closed = true;
        revoke();
    }

    private boolean canRequest() {
        return !closed && pending == null && clock.now() >= nextRequest;
    }

    private static boolean validCaller(int uid, String packageName, Token token) {
        return uid >= 0 && BubblePlacementWire.validPackage(packageName) && token != null
                && token.key() != null;
    }

    /** PackageManager may block: never call it with this placement monitor held. */
    private boolean authorized(int uid, String packageName) {
        return authority.owns(uid, packageName) && authority.isCurrentHome(uid, packageName);
    }

    private boolean eligible(Request request) {
        return request != null && !request.withdrawn && request.token.isAlive()
                && authorized(request.uid, request.packageName);
    }

    private boolean matchesCurrent(int uid, String packageName, Token token) {
        return matches(pending, uid, packageName, token)
                || (matches(active, uid, packageName, token) && !active.withdrawn);
    }

    private static boolean matches(Request request, int uid, String packageName, Token token) {
        return request != null && request.uid == uid && request.packageName.equals(packageName)
                && Objects.equals(request.token.key(), token.key());
    }

    private void enqueue() {
        if (delivery != null) return;
        delivery = new Delivery();
        queue.postDelayed(delivery, 0);
    }

    private Selection selection() { return new Selection(pending, active, revision); }

    private void drain(Delivery task) {
        Selection selected;
        synchronized (this) {
            if (delivery != task || closed) return;
            selected = selection();
        }
        Request next = eligible(selected.pending) ? selected.pending : null;
        boolean linked = false;
        if (next != null) {
            Request candidate = next;
            candidate.died = () -> died(candidate);
            linked = candidate.token.link(candidate.died);
            if (!linked || !eligible(candidate)) {
                candidate.token.unlink(candidate.died);
                next = null;
                linked = false;
            }
        }
        boolean keepActive = next == null && eligible(selected.active);
        synchronized (this) {
            if (delivery != task || closed || revision != selected.revision) {
                if (linked) next.token.unlink(next.died);
                // A withdrawal or death during an authority query needs its own fresh snapshot.
                if (delivery == task && !closed) { delivery = null; enqueue(); }
                return;
            }
            delivery = null;
            pending = null;
            revision++;
            if (keepActive) return;
            if (active != null) active.token.unlink(active.died);
            active = next;
            sink.changed(active == null ? null : active.region);
        }
    }

    private synchronized void died(Request request) {
        if (active != request && pending != request) return;
        request.withdrawn = true;
        revision++;
        enqueue();
    }

    private final class Delivery implements Runnable {
        @Override public void run() { drain(this); }
    }

    private static final class Selection {
        final Request pending, active;
        final long revision;
        Selection(Request pending, Request active, long revision) {
            this.pending = pending;
            this.active = active;
            this.revision = revision;
        }
    }

    private static final class Request {
        final int uid;
        final String packageName;
        final Token token;
        final BubbleRegion region;
        Runnable died;
        volatile boolean withdrawn;

        Request(int uid, String packageName, Token token, BubbleRegion region) {
            this.uid = uid;
            this.packageName = packageName;
            this.token = token;
            this.region = region;
        }
    }
}
