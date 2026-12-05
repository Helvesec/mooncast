package tv.mooncast.receiver.music;

import java.util.function.Supplier;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.playback.SeekOutputGain;

/** Main-thread lifetime of one held seek's local attenuation; never a sender command. */
final class MusicSeekSilence {
    static final long RELEASE_LIMIT_MS = 4_000;
    private final BarAim.Host host;
    private final Supplier<SeekOutputGain> output;
    private Object gesture;
    private Object latest;
    private SeekOutputGain.Anchor anchor;
    private SeekOutputGain.Anchor reopenedAnchor;
    private Object previous;
    private SeekOutputGain.Anchor previousAnchor;
    private SeekOutputGain.Anchor previousReopenedAnchor;
    private SeekOutputGain gain;
    private boolean choosing;
    private boolean awaitingOrder;
    private boolean suppressed;
    private boolean latestExpired;
    private long began;
    private long releaseAt = Long.MAX_VALUE;
    private long anchorAheadMs = Long.MIN_VALUE;

    MusicSeekSilence(BarAim.Host host, Supplier<SeekOutputGain> output) {
        this.host = host;
        this.output = output;
    }

    void started() {
        if (gesture != null) {
            String completed = gain.completed(gesture, host.nowMs());
            if (completed != null) cancel(completed);
            else {
                // The new selection takes over the cut and invalidates the old output anchor.
                choosing = true;
                releaseAt = Long.MAX_VALUE;
                gain.mute(gesture);
            }
        }
        suppressed = false;
        latest = previous = null;
        previousAnchor = previousReopenedAnchor = null;
        awaitingOrder = false;
        latestExpired = false;
        anchor = reopenedAnchor = null;
        anchorAheadMs = Long.MIN_VALUE;
    }

    void pressed() {
        if (gesture != null && releaseAt != Long.MAX_VALUE) {
            releaseAt = Long.MAX_VALUE;
            gain.deadline(gesture, Long.MAX_VALUE);
        }
    }

    void repeated(boolean eligible) {
        pressed();
        if (!eligible || suppressed || gesture != null) return;
        gain = output.get();
        if (gain == null) return;
        gesture = new Object();
        choosing = true;
        awaitingOrder = false;
        releaseAt = Long.MAX_VALUE;
        began = host.nowMs();
        gain.mute(gesture);
        host.log("Music seek silence begin reason=hold");
        poll(gesture);
    }

    void order(Object order) {
        previous = latest;
        previousAnchor = anchor;
        previousReopenedAnchor = reopenedAnchor;
        latest = order;
        latestExpired = false;
        anchor = reopenedAnchor = null;
        awaitingOrder = false;
    }

    /** BUSY restores the predecessor, but it is not final until the queued retry is dropped. */
    void restored(BarAimOrder order) {
        latest = order;
        latestExpired = order != null && order.expired;
        anchor = order == previous ? previousAnchor : null;
        reopenedAnchor = order == previous ? previousReopenedAnchor : null;
        awaitingOrder = true;
    }

    void released() {
        if (gesture != null && releaseAt == Long.MAX_VALUE) {
            releaseAt = host.nowMs();
            gain.deadline(gesture, releaseAt + RELEASE_LIMIT_MS);
        }
    }

    void finished(boolean pending) {
        if (gesture == null) return;
        choosing = false;
        awaitingOrder = pending;
        released();
        if (!pending && latestExpired) cancel("expired");
        else arm();
    }

    void confirmed(BarAimOrder order, Object progress) {
        SeekOutputGain control = output.get();
        SeekOutputGain.Anchor captured;
        if (progress instanceof SeekOutputGain.Anchor snapshot) captured = snapshot;
        else if (progress instanceof TrackProgress report && control != null)
            captured = control.capture(report);
        else return;
        if (captured == null) return;
        SeekOutputGain.Anchor chosen = captured.forTarget(order.command.positionMs());
        if (latest == order) {
            anchor = chosen;
            reopenedAnchor = null;
            arm();
        } else if (previous == order) {
            previousAnchor = chosen;
        }
    }

    private void arm() {
        if (gesture == null || choosing || awaitingOrder) return;
        if (anchor != null) anchorAheadMs = gain.arm(gesture, anchor);
        else if (reopenedAnchor != null) gain.rearmAfterStreamOpened(gesture, reopenedAnchor);
    }

    /** A next track's metadata can arrive before the already selected sound is heard. */
    void trackChanged() {
        if (gesture == null || choosing || awaitingOrder || anchor == null && !gain.anchored(gesture))
            cancel("abandoned");
    }

    void streamOpened() {
        // A confirmed START may still become final if releasing sends no END.
        if (gesture != null && !awaitingOrder && anchor != null) reopenedAnchor = anchor;
        else if (awaitingOrder) reopenedAnchor = null;
        anchor = previousAnchor = previousReopenedAnchor = null;
        arm();
    }

    void expired(Object order) {
        if (latest != order) return;
        latestExpired = true;
        if (gesture != null && !choosing && !awaitingOrder) cancel("expired");
    }

    void cancel(String reason) {
        suppressed = true;
        if (gesture == null) return;
        gain.release(gesture);
        gesture = null;
        host.log("Music seek silence end reason=" + reason
                + " duration_ms=" + Math.max(0, host.nowMs() - began)
                + (anchorAheadMs == Long.MIN_VALUE ? "" : " anchor_ahead_ms=" + anchorAheadMs)
                + " release_elapsed_ms=" + (releaseAt == Long.MAX_VALUE ? -1
                    : Math.max(0, host.nowMs() - releaseAt)));
    }

    private void poll(Object own) {
        host.later(() -> {
            if (own != gesture) return;
            String completed = gain.completed(own, host.nowMs());
            if (completed != null) cancel(completed);
            else if (releaseAt != Long.MAX_VALUE
                    && host.nowMs() - releaseAt >= RELEASE_LIMIT_MS) cancel("release_timeout");
            else poll(own);
        }, 10);
    }
}
