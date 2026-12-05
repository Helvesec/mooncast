package tv.mooncast.receiver.music;

import java.util.function.Consumer;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.media.Jumps;
import tv.mooncast.receiver.media.SeekRhythm;
import tv.mooncast.receiver.media.ViewerCommand;
import tv.mooncast.receiver.media.ViewerKeys;
import tv.mooncast.receiver.playback.SeekOutputGain;

/**
 * One main-thread aim for the screen and card of a track. Steps draw immediately; only the
 * beginning and end of a gesture ask the sender to move. An acknowledgment alone is not
 * movement: the reported position must match the last order. Once a jump was confirmed on
 * this stream and track, an acknowledgment also carries the effects of a move.
 * BUSY and SUPERSEDED did not leave the
 * receiver and are retried here, independently of the playback remote's DACP exchange.
 */
public final class BarAim {
    public static final long SETTLE_MS = 300;
    public static final long STUCK_KEY_MS = 1_500;
    public static final long MIN_ORDER_GAP_MS = 700;
    public static final long CONFIRM_WINDOW_MS = 300;
    public static final long UNKNOWN_WAIT_MS = 2_000;
    public static final long MOVING_WAIT_MS = 4_000;
    public static final long ACK_WAIT_MS = 1_000;
    public static final long RETRY_MS = 50;
    public static final int IMMOBILE_AFTER = 2;
    /** The same length tolerance as ResumeGate; metadata alone carries no duration. */
    public static final long SAME_LENGTH_MS = 1_000;

    public enum AppState { UNKNOWN, MOVING, IMMOBILE }

    /** All methods and completions run on the main thread; time is monotonic. */
    public interface Host {
        default boolean enabled() { return true; }
        default SeekOutputGain seekOutputGain() { return null; }
        long nowMs();
        long positionMs();
        long durationMs();
        boolean timesShown();
        default Object progressToken() { return null; }
        default boolean reportApplied(Object token) { return false; }
        boolean paused();
        default boolean senderPaused() { return paused(); }
        void later(Runnable task, long delayMs);
        void changed();
        void send(MusicCommand command, Consumer<MusicCommand.Result> completed);
        void accepted(MusicCommand command);
        void log(String line);
    }

    enum Phase { START, END }

    private final Host host;
    private final MusicSeekSilence silence;
    private ViewerKeys cadence = new ViewerKeys();
    private AppState app = AppState.UNKNOWN;
    private int failures;
    private boolean gesture;
    private int down;
    private int keysLogged;
    private long eventAt;
    private long releaseAt;
    private boolean active;
    private boolean visible;
    private boolean clockBase;
    private boolean unavailable;
    private long aim;
    private long aimAt;
    private boolean paused;
    private boolean senderPaused;
    private Phase pending;
    private BarAimSubmission submission;
    private long retryAt;
    private BarAimOrder last;
    private BarAimOrder inFlight;
    private long nextOrderAt;
    private long timerAt = Long.MAX_VALUE;
    private int timer;
    private int generation;
    private int evidence;
    private String title;
    private long length;

    public BarAim(Host host) {
        this.host = host;
        silence = new MusicSeekSilence(host, host::seekOutputGain);
        paused = host.paused();
        senderPaused = host.senderPaused();
    }

    public AppState appState() { return app; }
    public void cancelSilence(String reason) { silence.cancel(reason); }

    /** eventMs is used only by the shared HUD cadence, never mixed with the host clock. */
    public void side(boolean forward, int repeats, long eventMs) {
        side(forward, repeats, eventMs, true);
    }

    public void side(boolean forward, int repeats, long eventMs, boolean logKey) {
        if (logKey) {
            key("DOWN", forward, repeats);
            keysLogged |= forward ? 2 : 1;
        }
        advance();
        if (!host.enabled() || !host.timesShown() || host.durationMs() <= 0) return;
        boolean newPress = down == 0 && repeats == 0;
        down |= forward ? 2 : 1;
        eventAt = host.nowMs();
        boolean fresh = !gesture;
        if (repeats > 0 && gesture) silence.repeated(!unavailable && app != AppState.IMMOBILE);
        if (fresh) cadence = new ViewerKeys();
        if (!cadence.due(forward ? ViewerCommand.FORWARD : ViewerCommand.BACK,
                repeats, eventMs)) { schedule(); return; }
        long from = active && !clockBase && !unavailable && app != AppState.IMMOBILE ? aim : host.positionMs();
        // Within an IMMOBILE gesture steps still accumulate for its one delayed start order.
        if (gesture && active && !clockBase) from = aim;
        long target = target(forward, from, host.durationMs(),
                SeekRhythm.stepMs(cadence.heldMs(), host.durationMs()));
        if (target < 0) { schedule(); return; }
        if (fresh) silence.started();
        else if (newPress) silence.pressed();
        clockBase = false;
        gesture = active = visible = true;
        aim = target;
        aimAt = host.nowMs();
        if (logKey) host.log("Bar aim step direction=" + (forward ? "right" : "left")
                + " target_ms=" + aim
                + (unavailable || app == AppState.IMMOBILE ? " shown=false" : ""));
        host.changed();
        if (fresh) queue(Phase.START, "press");
        sendIfDue();
        schedule();
    }

    public void up(boolean forward, int repeats, long eventMs) {
        up(forward, repeats, eventMs, true);
    }

    public void up(boolean forward, int repeats, long eventMs, boolean logKey) {
        if (logKey && (keysLogged & (forward ? 2 : 1)) != 0) key("UP", forward, repeats);
        keysLogged &= ~(forward ? 2 : 1);
        advance();
        down &= ~(forward ? 2 : 1);
        if (down == 0) silence.released();
        eventAt = releaseAt = host.nowMs();
        schedule();
    }

    private void key(String action, boolean forward, int repeats) {
        host.log("Bar aim " + action + " direction=" + (forward ? "right" : "left")
                + " repeatCount=" + repeats);
    }

    /** The bar lost its mark. Track-changing keys instead call abandon(). */
    public void endGesture() {
        down = 0;
        advance();
        finish("unmarked");
        sendIfDue();
        schedule();
    }

    private void finish(String reason) {
        if (!gesture) return;
        gesture = false;
        down = 0;
        if (active && app != AppState.IMMOBILE && pending != Phase.START
                && difference() >= Jumps.LEAST_GAIN_MS) queue(Phase.END, reason);
        else if (pending == null && (last == null || last.confirmed || last.expired)) handoff("settled");
        silence.finished(pending != null);
        if (pending != null && last != null && last.expired && inFlight != null && visible) {
            visible = false;
            clockBase = true;
            host.log("Bar aim clock reason=expired_start pending=true");
            host.changed();
        }
    }

    private void queue(Phase phase, String reason) {
        if (pending != null) drop("replaced");
        pending = phase;
        long now = host.nowMs();
        submission = new BarAimSubmission(now, reason, inFlight != null ? "in_flight"
                : now < retryAt ? "retry" : now < nextOrderAt ? "gap" : "none");
        host.log("Bar aim order=" + phase.name().toLowerCase(java.util.Locale.ROOT)
                + " reason=" + reason + " queued=true wait_reason=" + submission.waitReason);
    }

    private void drop(String reason) {
        if (pending != null) dropped(pending, reason);
        pending = null;
        submission = null;
    }

    private void dropped(Phase phase, String reason) {
        host.log("Bar aim order=" + phase.name().toLowerCase(java.util.Locale.ROOT)
                + " dropped reason=" + reason);
    }

    private long difference() {
        return Math.abs(aim - (last == null ? host.positionMs() : last.expected));
    }

    private void sendIfDue() {
        long now = host.nowMs();
        if (pending == null || inFlight != null || now < nextOrderAt || now < retryAt) return;
        if (!active) { drop("inactive"); return; }
        if (!host.timesShown() || host.durationMs() <= 0) { abandon(); return; }
        if (pending == Phase.END && difference() < Jumps.LEAST_GAIN_MS) {
            drop("no_final_gain");
            silence.finished(false);
            if (last == null || last.confirmed || last.expired) handoff("no_final_gain");
            return;
        }
        BarAimOrder order = new BarAimOrder(aim, now, app == AppState.MOVING ? MOVING_WAIT_MS
                : UNKNOWN_WAIT_MS, pending, last, senderPaused, evidence);
        order.natural = host.positionMs();
        order.provable = Math.abs(aim - order.natural) >= Jumps.LEAST_GAIN_MS + CONFIRM_WINDOW_MS;
        order.submission = submission;
        submission = null;
        pending = null;
        last = inFlight = order;
        silence.order(order);
        if (!visible && !clockBase) { visible = true; host.changed(); }
        nextOrderAt = now + MIN_ORDER_GAP_MS;
        int own = generation;
        watch(order, own, ACK_WAIT_MS);
        watch(order, own, order.wait);
        host.send(order.command, result -> {
            if (order.answered) return;
            if (result != MusicCommand.Result.BUSY && result != MusicCommand.Result.SUPERSEDED)
                departure(order, result);
            if (own != generation) {
                order.answered = true;
                if (result == MusicCommand.Result.BUSY || result == MusicCommand.Result.SUPERSEDED)
                    dropped(order.phase, "abandoned");
                if (inFlight == order) {
                    inFlight = null;
                    if (result != MusicCommand.Result.BUSY
                            && result != MusicCommand.Result.SUPERSEDED)
                        nextOrderAt = host.nowMs() + MIN_ORDER_GAP_MS;
                    advance();
                    sendIfDue();
                    schedule();
                }
                return;
            }
            advance();
            order.answered = true;
            if (inFlight == order) inFlight = null;
            if (result == MusicCommand.Result.BUSY || result == MusicCommand.Result.SUPERSEDED) {
                if (last == order) {
                    boolean displayed = active && visible && !unavailable && app != AppState.IMMOBILE;
                    order.expired = true;
                    if (order.counted && order.evidence == evidence && app != AppState.MOVING) {
                        failures = Math.max(0, failures - 1);
                        if (app == AppState.IMMOBILE) state(AppState.UNKNOWN);
                    }
                    last = order.previous;
                    silence.restored(last);
                    nextOrderAt = last == null ? 0 : last.at + MIN_ORDER_GAP_MS;
                    retryAt = host.nowMs() + (RETRY_MS << Math.min(2, order.submission.retries++));
                    if (!active) {
                        if (!paused) aim = bound(aim + Math.max(0, host.nowMs() - aimAt));
                        aimAt = host.nowMs();
                        active = true;
                    }
                    visible = !clockBase;
                    if (displayed != (active && visible && !unavailable && app != AppState.IMMOBILE))
                        host.changed();
                    if (!order.submission.busyLogged) host.log("Bar aim order=" + order.phase.name().toLowerCase(java.util.Locale.ROOT)
                            + " busy reason=" + result.name().toLowerCase(java.util.Locale.ROOT));
                    order.submission.busyLogged = true;
                    if (pending == null) {
                        pending = order.phase;
                        submission = order.submission;
                        submission.waitReason = "retry";
                    } else dropped(order.phase, "replaced");
                }
            } else if (result == MusicCommand.Result.ACKNOWLEDGED
                    || result == MusicCommand.Result.ACCEPTED) {
                order.acknowledged = true;
                // The transport has no write receipt. Spacing from its reply also covers
                // time spent waiting for updateInfo or an existing DACP exchange.
                nextOrderAt = host.nowMs() + MIN_ORDER_GAP_MS;
                if (app == AppState.MOVING && last == order) effects(order);
            } else if (last == order) {
                if (result == MusicCommand.Result.UNAVAILABLE) silence.cancel("unavailable");
                if (!unavailable && (result == MusicCommand.Result.CLOSED
                        || result == MusicCommand.Result.REJECTED)) {
                    unavailable = true;
                    silence.cancel("unavailable");
                    host.log("Bar aim unavailable reason="
                            + result.name().toLowerCase(java.util.Locale.ROOT));
                    host.changed();
                }
                nextOrderAt = host.nowMs() + MIN_ORDER_GAP_MS;
                expire(order, "transport_" + result.name().toLowerCase(java.util.Locale.ROOT),
                        result != MusicCommand.Result.TIMED_OUT);
            }
            pruneHistory();
            sendIfDue();
            schedule();
        });
    }

    /** The first reply other than BUSY/SUPERSEDED closes the order once and names the
     * transport outcome. ACKNOWLEDGED and ACCEPTED were written and answered; UNAVAILABLE
     * never left. CLOSED, REJECTED and TIMED_OUT can precede or follow the write; only the
     * transport's own journal distinguishes those cases. */
    private void departure(BarAimOrder order, MusicCommand.Result result) {
        if (order.submission.logged) return;
        order.submission.logged = true;
        host.log("Bar aim order=" + order.phase.name().toLowerCase(java.util.Locale.ROOT)
                + " target_ms=" + order.command.positionMs() + " reason=" + order.submission.reason
                + " wait_ms=" + (order.at - order.submission.queuedAt)
                + " wait_reason=" + order.submission.waitReason + " submitted_at_ms=" + order.at
                + " result=" + result.name().toLowerCase(java.util.Locale.ROOT));
    }

    /** TrackClock already received this position, even when it is older than the aim. */
    public void progress(long positionMs) { progress(positionMs, null); }

    public void progress(long positionMs, SeekOutputGain.Anchor observed) {
        advance();
        BarAimOrder order = last;
        if (order == null || order.expired || order.confirmed) return;
        expirePlayedBudget(order);
        expirePlayedBudget(order.previous);
        if (order.expired) { schedule(); return; }
        boolean confirms = confirms(order, positionMs);
        boolean previous = !confirms && confirms(order.previous, positionMs);
        long age = Math.max(0, host.nowMs() - (previous ? order.previous.at : order.at));
        host.log("Bar aim progress verdict=" + (confirms ? "confirmation" : previous ? "previous" : "older")
                + " position_ms=" + positionMs + " age_ms=" + age);
        if (confirms) {
            order.confirmation = host.progressToken();
            order.handoffMs = 0;
            order.confirmed = true;
            silence.confirmed(order, observed == null ? host.progressToken() : observed);
            order.resumeReport = false;
            failures = 0;
            state(AppState.MOVING);
            effects(order);
            if (!gesture && pending == null) handoff("confirmed");
        } else if (previous) {
            order.previous.confirmed = true;
            order.previous.resumeReport = false;
            silence.confirmed(order.previous, observed == null ? host.progressToken() : observed);
            pruneHistory();
            failures = 0;
            state(AppState.MOVING);
        } else if (order != null && order.resumeReport && !paused) {
            order.resumeReport = false;
            if (host.nowMs() - order.at >= order.wait) expire(order, "resume_report");
        }
        schedule();
    }

    private void expirePlayedBudget(BarAimOrder order) {
        if (order != null && order.paused && order.playedMs >= order.wait)
            expire(order, "resume_report", true);
    }

    private boolean confirms(BarAimOrder order, long positionMs) {
        return order != null && !order.expired && !order.confirmed
                && positionMs >= order.command.positionMs() - CONFIRM_WINDOW_MS
                && positionMs <= order.reach + CONFIRM_WINDOW_MS
                && Math.abs(positionMs - order.natural) >= Jumps.LEAST_GAIN_MS;
    }

    private void effects(BarAimOrder order) {
        if (order.effects) return;
        order.effects = true;
        host.accepted(order.command);
    }

    /** Called after the host's pause state changes, preserving elapsed playing time. */
    public void pausedChanged() { advance(); schedule(); }

    private void advance() {
        long now = host.nowMs();
        if (active) {
            if (!paused) aim = bound(aim + Math.max(0, now - aimAt));
            aimAt = now;
        }
        for (BarAimOrder order = last; order != null; order = order.previous) {
            if (!senderPaused) {
                long elapsed = Math.max(0, now - order.expectedAt);
                order.playedMs += elapsed;
                order.natural += elapsed;
                if (order.confirmed) order.handoffMs += elapsed;
            }
            if (!paused) {
                long elapsed = Math.max(0, now - order.expectedAt);
                order.expected = bound(order.expected + elapsed);
                order.reach += elapsed;
            }
            order.expectedAt = now;
            if (host.senderPaused() && !order.confirmed) {
                order.paused = true;
                order.resumeReport = true;
            } else if (order.resumeReport) {
                order.resumeReport = false;
                order.resumedAt = now;
                watch(order, generation, Math.max(0, order.wait - order.playedMs));
            }
        }
        pruneHistory();
        paused = host.paused();
        senderPaused = host.senderPaused();
    }

    private void pruneHistory() {
        BarAimHistory.prune(last, inFlight, order -> expire(order, "superseded", true));
    }

    public long shownPositionMs() {
        advance();
        if (!gesture && pending == null) handoff("applied");
        return active && visible && !unavailable && app != AppState.IMMOBILE ? aim : host.positionMs();
    }

    private void handoff(String reason) {
        if (last == null || last.expired || last.confirmed
                && (host.reportApplied(last.confirmation)
                    || Math.abs(host.positionMs() - aim) <= 500
                    || !senderPaused && last.handoffMs >= MOVING_WAIT_MS)) clock(reason);
    }

    private long bound(long position) {
        return Math.max(0, Math.min(position, host.durationMs() - Jumps.SHORT_OF_END_MS));
    }

    static long target(boolean forward, long position, long duration) {
        return target(forward, position, duration, Jumps.STEP_MS);
    }

    private static long target(boolean forward, long position, long duration, long stepMs) {
        if (position < 0 || duration <= 0) return -1;
        long to = forward ? Math.min(position + stepMs,
                Math.max(0, duration - Jumps.SHORT_OF_END_MS))
                : Math.max(0, position - stepMs);
        return forward ? (to - position < Jumps.LEAST_GAIN_MS ? -1 : to)
                : (to == position ? -1 : to);
    }

    private void schedule() {
        long now = host.nowMs();
        long due = Long.MAX_VALUE;
        if (gesture) due = down != 0 ? eventAt + STUCK_KEY_MS : releaseAt + SETTLE_MS;
        if (pending != null && inFlight == null)
            due = Math.min(due, Math.max(now, Math.max(nextOrderAt, retryAt)));
        if (active && !senderPaused && !gesture && pending == null && last != null && last.confirmed)
            due = Math.min(due, now + 100);
        if (due == timerAt) return;
        timerAt = due;
        int ticket = ++timer;
        if (due == Long.MAX_VALUE) return;
        host.later(() -> {
            if (ticket != timer) return;
            timerAt = Long.MAX_VALUE;
            advance();
            long at = host.nowMs();
            if (gesture && at >= (down != 0 ? eventAt + STUCK_KEY_MS : releaseAt + SETTLE_MS))
                finish(down != 0 ? "lost_release" : "released");
            sendIfDue();
            if (!gesture && pending == null) handoff("applied");
            schedule();
        }, Math.max(0, due - now));
    }

    private void watch(BarAimOrder order, int own, long delay) {
        host.later(() -> {
            if (own != generation) return;
            advance();
            if (order.resumeReport && order.playedMs >= order.wait)
                expire(order, "resume_report", true);
            if (order.resumedAt >= 0 && order.playedMs < order.wait) return;
            if (!order.acknowledged) expire(order, "no_ack");
            else if (host.nowMs() - order.at >= order.wait) expire(order, "no_confirmation");
            schedule();
        }, delay);
    }

    private void expire(BarAimOrder order, String reason) { expire(order, reason, false); }

    private void expire(BarAimOrder order, String reason, boolean definitive) {
        if (order.expired || order.confirmed || order.resumeReport && !definitive) return;
        order.expired = true;
        silence.expired(order);
        host.log("Bar aim expiration reason=" + reason + " age_ms=" + (host.nowMs() - order.at)
                + " provable=" + order.provable);
        if (last == order && !gesture) {
            if (pending == null) clock(reason);
            else {
                visible = false;
                clockBase = true;
                host.log("Bar aim clock reason=" + reason + " pending=true");
                host.changed();
            }
        }
        if (order.provable && order.evidence == evidence && !order.paused && app != AppState.MOVING) {
            order.counted = true;
            if (++failures >= IMMOBILE_AFTER) state(AppState.IMMOBILE, reason);
        }
    }

    private void clock(String reason) {
        if (!active) return;
        active = visible = false;
        if (app != AppState.IMMOBILE) host.log("Bar aim clock reason=" + reason);
        host.changed();
    }

    private void state(AppState value) { state(value, "capability"); }

    private void state(AppState value, String reason) {
        if (app == value) return;
        if (value == AppState.IMMOBILE && active && visible && !unavailable)
            host.log("Bar aim clock reason=" + reason);
        if (app == AppState.IMMOBILE && value == AppState.UNKNOWN) {
            if (pending != null) {
                visible = false;
                host.log("Bar aim clock reason=capability_reset pending=true");
            } else clock("capability_reset");
            clockBase = true;
        }
        app = value;
        if (value == AppState.IMMOBILE) silence.cancel("immobile");
        if (value == AppState.IMMOBILE && pending == Phase.END) drop("immobile");
        host.changed();
        host.log("Bar aim app=" + value.name());
    }

    /** SETUP resets capability evidence, not a move waiting across stream reopening. */
    public void streamOpened() {
        silence.streamOpened();
        advance();
        failures = 0;
        evidence++;
        state(AppState.UNKNOWN);
        schedule();
    }

    /** Repeated information about the same track is not a track change. */
    public void track(String newTitle, long durationMs) {
        boolean different = title != null && (!title.equals(newTitle)
                || length > 0 && durationMs > 0 && Math.abs(length - durationMs) > SAME_LENGTH_MS);
        if (different) {
            silence.trackChanged();
            abandonTracking();
            evidence++; failures = 0; state(AppState.UNKNOWN);
        }
        title = newTitle;
        if (durationMs > 0) length = durationMs;
    }

    /** A different track must never inherit an unsent trailing order or a late callback. */
    public void abandon() {
        silence.cancel("abandoned");
        abandonTracking();
    }

    private void abandonTracking() {
        generation++;
        gesture = false;
        down = 0;
        drop("abandoned");
        last = null;
        timerAt = Long.MAX_VALUE;
        timer++;
        clock("abandoned");
    }

    public void forget() {
        abandon();
        keysLogged = 0;
        failures = 0;
        state(AppState.UNKNOWN);
        title = null;
        unavailable = false;
        inFlight = null;
        length = nextOrderAt = retryAt = 0;
    }
}
