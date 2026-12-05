package tv.mooncast.receiver.airplay;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;
import tv.mooncast.receiver.net.ServingThreads;

/**
 * One plain event connection for a session. Acknowledgements describe transport only;
 * the sender's progress reports alone can confirm a change of playback position.
 * A failed exchange disables commands while leaving the passive event drain available.
 */
final class EventCommands implements AutoCloseable {
    static final int DEADLINE_MS = 5_000;
    private final ReceiverInfo info;
    private final ReceiverLog log;
    private final int deadlineMs;
    private final ScheduledThreadPoolExecutor deadlines;
    private final ExecutorService writer;
    private Socket socket;
    private OutputStream output;
    private boolean connected;
    private boolean stopped;
    private boolean writing;
    private boolean updated;
    private int sequence;
    private Pending pending;
    private Target waiting;

    EventCommands(ReceiverInfo info, ReceiverLog log) {
        this(info, log, DEADLINE_MS);
    }

    EventCommands(ReceiverInfo info, ReceiverLog log, int deadlineMs) {
        this(info, log, deadlineMs, null);
    }

    EventCommands(ReceiverInfo info, ReceiverLog log, int deadlineMs,
            ScheduledThreadPoolExecutor scheduler) {
        this.info = info;
        this.log = log;
        this.deadlineMs = deadlineMs;
        ServingThreads threads = new ServingThreads((line, fault) -> stop("worker_fault"),
                () -> stop("worker_fault"));
        deadlines = scheduler != null ? scheduler : new ScheduledThreadPoolExecutor(1,
                work -> threads.daemon("airplay-event-deadline", work));
        deadlines.setRemoveOnCancelPolicy(true);
        writer = Executors.newSingleThreadExecutor(
                work -> threads.daemon("airplay-event-command", work));
    }

    /** Called by EventChannel only for the control peer. No writes precede a viewer order. */
    void serve(Socket accepted) throws IOException {
        InputStream wire = EventTransport.input(accepted);
        boolean use;
        String ignoredReason;
        synchronized (this) {
            use = !stopped && !connected;
            ignoredReason = connected ? "already_used" : "stopped";
            if (use) {
                socket = accepted;
                output = EventTransport.output(accepted);
                connected = true;
            }
        }
        if (!use) {
            event("connection_ignored", () -> "reason=" + ignoredReason);
            drain(wire);
            return;
        }
        event("connected", () -> "");
        InputStream input = new BufferedInputStream(wire, 4096);
        try {
            while (true) {
                EventMessage message = EventMessage.read(input);
                if (message == null) { stop("peer_eof"); return; }
                received(message);
            }
        } catch (Throwable failure) {
            stop("read_" + EventReadException.kind(failure));
            // A broken frame cannot be parsed again. Keep consuming the connection so
            // failure of optional commands cannot back up the sender's event writes.
            if (!accepted.isClosed()) drain(input);
        }
    }

    void ignoredPeer() { event("connection_ignored", () -> "reason=other_peer"); }

    void acceptFailed() { event("accept_failed", () -> ""); }

    /**
     * False only before an event connection exists, allowing the session's DACP fallback.
     * Once this transport has stopped it owns the refusal; no retry on another connection.
     * Every owned target has exactly one callback, including a replaced waiting target.
     */
    boolean position(long targetMs, Consumer<MusicCommand.Result> completion) {
        if (targetMs < 0) throw new IllegalArgumentException("Negative track position");
        Objects.requireNonNull(completion);
        Target target = new Target(targetMs, completion);
        Target replaced;
        boolean ended;
        try {
            synchronized (this) {
                if (!connected && !stopped) return false;
                ended = stopped;
                replaced = waiting;
                if (!ended) {
                    waiting = target;
                    next();
                }
            }
        } catch (Throwable failure) {
            stop("submit_error");
            finish(target, MusicCommand.Result.CLOSED, "submit_error");
            return true;
        }
        if (ended) {
            try { event("skipped", () -> "target_ms=" + targetMs + " reason=stopped"); }
            catch (Throwable ignored) { /* Even diagnostic allocation must not skip completion. */ }
            finish(target, MusicCommand.Result.CLOSED, "stopped");
        } else if (replaced != null) {
            finish(replaced, MusicCommand.Result.SUPERSEDED, "replaced");
        }
        return true;
    }

    /** Guarded by this. The handshake leaves the target replaceable until it completes. */
    private void next() {
        if (stopped || pending != null || waiting == null) return;
        Target target = updated ? waiting : null;
        if (updated) waiting = null;
        Pending job = new Pending(++sequence, target);
        pending = job;
        job.deadline = deadlines.schedule(() -> stop("deadline", MusicCommand.Result.TIMED_OUT, job, true),
                deadlineMs, TimeUnit.MILLISECONDS);
        writer.execute(() -> send(job));
    }

    private void send(Pending job) {
        try {
            byte[] body = job.target == null ? EventCommandMessage.updateInfo(info)
                    : EventCommandMessage.position(job.target.positionMs);
            byte[] request = EventCommandMessage.request(job.sequence, body);
            OutputStream wire;
            synchronized (this) {
                if (stopped || pending != job) return;
                writing = true;
                job.startedNs = System.nanoTime();
                if (job.target != null) job.target.startedNs = job.startedNs;
                wire = output;
            }
            boolean written = false;
            try {
                wire.write(request);
                wire.flush();
                written = true;
            } finally {
                synchronized (this) {
                    writing = false;
                    if (written) job.markWritten();
                }
            }
            event("sent", () -> job.fields());
        } catch (Throwable failure) {
            stop("write_error", MusicCommand.Result.CLOSED, job);
        }
    }

    private void received(EventMessage message) throws Exception {
        if (message.command) return;
        Pending job;
        synchronized (this) {
            job = pending;
            if (stopped || job == null) return;
            if (job.target != null) job.target.status = message.status;
            // A matching response proves receipt even before the writer returns from flush.
            if (message.sequence == null || message.sequence.equals(Integer.toString(job.sequence))) {
                job.markWritten();
            }
        }
        if (message.sequence != null && !message.sequence.equals(Integer.toString(job.sequence))) {
            stop("sequence_mismatch", MusicCommand.Result.REJECTED, job);
            return;
        }
        boolean refused = message.status < 200 || message.status >= 300
                || EventCommandMessage.refuses(message.body);
        if (job.target == null) event("ack", () -> job.fields() + " status=" + message.status
                + " delay_ms=" + elapsed(job.written ? job.startedNs : 0));
        if (refused) {
            stop("response_rejected", MusicCommand.Result.REJECTED, job);
            return;
        }
        synchronized (this) {
            if (stopped || pending != job) return;
            job.deadline.cancel(false);
            pending = null;
            if (job.target == null) updated = true;
            next();
        }
        if (job.target != null) finish(job.target, MusicCommand.Result.ACKNOWLEDGED, "acknowledged");
    }

    void stop(String reason) { stop(reason, MusicCommand.Result.CLOSED, null); }

    private void stop(String reason, MusicCommand.Result result, Pending expected) {
        stop(reason, result, expected, false);
    }

    private void stop(String reason, MusicCommand.Result result, Pending expected, boolean deadline) {
        Pending active;
        Target queued;
        Socket blocked;
        String eventSocket;
        synchronized (this) {
            if (stopped || expected != null && pending != expected) return;
            stopped = true;
            active = pending;
            pending = null;
            queued = waiting;
            waiting = null;
            if (active != null && active.deadline != null) active.deadline.cancel(false);
            blocked = deadline && writing ? socket : null;
            eventSocket = blocked == null ? "kept" : "closed";
        }
        // A deadline closes the socket while writing is set, including after write/flush
        // returns but before the writer reacquires the lock to clear that flag.
        // Other stops preserve draining; EventChannel owns session-end socket closure.
        if (blocked != null) {
            try { blocked.close(); } catch (Throwable ignored) { }
        }
        // Interrupting NIO can close a channel after its write returned. Never interrupt it.
        try { deadlines.shutdown(); } catch (Throwable ignored) { }
        try { writer.shutdown(); } catch (Throwable ignored) { }
        try {
            event("stopped", () -> "reason=" + reason + (active == null ? "" : " " + active.fields())
                    + " delay_ms=" + (active == null || !active.written ? -1 : elapsed(active.startedNs))
                    + " event_socket=" + eventSocket);
        } catch (Throwable ignored) { /* Complete targets even if diagnostic allocation fails. */ }
        if (active != null && active.target != null) finish(active.target, result, reason);
        if (queued != null) finish(queued, result, reason);
    }

    @Override public void close() { stop("session_end"); }

    private void finish(Target target, MusicCommand.Result result, String reason) {
        synchronized (target) {
            if (target.finished) return;
            target.finished = true;
        }
        try {
            event("position", () -> "target_ms=" + target.positionMs + " sent=" + target.written
                    + " status=" + (target.status == 0 ? "none" : target.status)
                    + " result=" + result + " delay_ms=" + elapsed(target.written ? target.startedNs : 0)
                    + " reason=" + reason);
        } catch (Throwable ignored) { /* Complete the target even if diagnostic allocation fails. */ }
        // An observer must not break the event reader, deadlines, or other command callbacks.
        try { target.completion.accept(result); } catch (Throwable ignored) { }
    }

    private void event(String event, Supplier<String> fields) {
        try { log.info("EventCommands event=" + event + " " + fields.get()); }
        catch (Throwable ignored) { /* The journal cannot fail a media session. */ }
    }

    private static long elapsed(long startedNs) {
        return startedNs == 0 ? -1 : Math.max(0, (System.nanoTime() - startedNs) / 1_000_000L);
    }

    private static void drain(InputStream input) throws IOException {
        byte[] sink = new byte[4096];
        while (input.read(sink) >= 0) { /* Preserve the passive event connection. */ }
    }

    private static final class Target {
        final long positionMs;
        final Consumer<MusicCommand.Result> completion;
        volatile long startedNs;
        volatile boolean written;
        volatile int status;
        boolean finished;
        Target(long positionMs, Consumer<MusicCommand.Result> completion) {
            this.positionMs = positionMs;
            this.completion = completion;
        }
    }

    private static final class Pending {
        final int sequence;
        final Target target;
        volatile long startedNs;
        volatile boolean written;
        ScheduledFuture<?> deadline;
        Pending(int sequence, Target target) { this.sequence = sequence; this.target = target; }
        /** Called under the commands lock after flush or a matching response. */
        void markWritten() {
            written = true;
            if (target != null) target.written = true;
        }
        String fields() {
            return "kind=" + (target == null ? "updateInfo" : "position") + " cseq=" + sequence
                    + (target == null ? "" : " target_ms=" + target.positionMs);
        }
    }
}
