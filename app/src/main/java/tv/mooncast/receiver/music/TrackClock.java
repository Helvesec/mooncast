package tv.mooncast.receiver.music;

import java.util.function.Supplier;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.playback.AudioPosition;

/** The track's position follows samples the output played, never the arrivals of packets. */
final class TrackClock {
    private static final long RETRY_NS = 15_000_000L;
    private static final long RETRY_WINDOW_NS = 300_000_000L;
    private final Supplier<AudioPosition.Snapshot> output;
    private TrackProgress progress;
    private TrackProgress appliedReport;
    private TrackProgress pending;
    /** Newest facts on the pending relation; its first playable anchor stays in pending. */
    private TrackProgress pendingFacts;
    private AudioPosition.Snapshot lastHeard;
    private long retryUntilNs = Long.MIN_VALUE;
    private long baseMs;
    private long samplesRun;
    private long ranNs;
    private long lastTickNs;
    private boolean following;
    private boolean senderPaused;
    private boolean awaitingResumption;
    private long resumingNs;
    private boolean stateBeforeOpening;

    TrackClock(Supplier<AudioPosition.Snapshot> output) { this.output = output; }

    void told(TrackProgress told, long nowNs) {
        boolean first = progress == null;
        int previousRate = first ? 0 : progress.sampleRate;
        // A new report after play replaces the paused relation before consulting output.
        // Its RTP clock may have run throughout the pause while the output stood still.
        boolean resumedReport = awaitingResumption && !senderPaused
                && told.atNanoTime >= resumingNs;
        if (previousRate > 0 && !resumedReport) follow(output.get());
        if (resumedReport) {
            pending = null;
            following = false;
            awaitingResumption = false;
        }
        long previous = positionMs();
        progress = told;
        lastTickNs = nowNs;
        if (first) {
            baseMs = told.positionMs;
            appliedReport = told;
        }
        if (told.sampleRate == 0) {
            appliedReport = told;
            baseMs = told.positionMs;
            ranNs = 0;
            samplesRun = 0;
            pending = null;
            pendingFacts = null;
            following = false;
        } else {
            if (previousRate != told.sampleRate) {
                if (!first) baseMs = previous;
                samplesRun = 0;
                ranNs = 0;
                following = false;
            }
            // Repeated reports of the same future relation must not move its first anchor
            // out of reach. A seek replaces it, but takes effect only when that sound plays.
            if (!coherent(pending, told)) {
                pending = told;
                retryUntilNs = Long.MIN_VALUE;
            }
            pendingFacts = told;
            follow(output.get());
        }
    }

    private static boolean coherent(TrackProgress anchor, TrackProgress told) {
        if (anchor == null || anchor.sampleRate != told.sampleRate
                || anchor.streamTimestamp < 0 || told.streamTimestamp < 0) return false;
        long samples = (int) (told.streamTimestamp - anchor.streamTimestamp);
        long expected = anchor.positionMs + samples * 1000 / told.sampleRate;
        // Each progress position is rounded down to whole milliseconds by the parser.
        return Math.abs(expected - told.positionMs) <= 1;
    }

    /** A new output forgets the old pause, but keeps a state sent for this opening. */
    void soundOpened() {
        if (!stateBeforeOpening) senderPaused = false;
        stateBeforeOpening = false;
        awaitingResumption = false;
        lastHeard = null;
        following = false;
    }

    void soundClosed() {
        stateBeforeOpening = false;
        pending = null;
        pendingFacts = null;
        lastHeard = null;
        following = false;
    }

    void state(TrackPlaybackState state, long nowNs, boolean soundOpen) {
        if (!soundOpen) stateBeforeOpening = true;
        if (progress == null || progress.sampleRate > 0) tick(nowNs, soundOpen);
        if (senderPaused && state == TrackPlaybackState.PLAYING) {
            awaitingResumption = true;
            resumingNs = nowNs;
        }
        senderPaused = state != TrackPlaybackState.PLAYING;
        if (senderPaused) {
            pending = null;
            pendingFacts = null;
            following = false;
        }
    }

    void tick(long nowNs, boolean playing) {
        if (progress != null && progress.sampleRate > 0) {
            follow(output.get());
        } else if (playing && progress != null) {
            // A clip's own player reports milliseconds, without a stream sample clock.
            ranNs += Math.max(0, nowNs - lastTickNs);
        }
        lastTickNs = nowNs;
    }

    private void follow(AudioPosition.Snapshot heard) {
        AudioPosition.Snapshot before = lastHeard;
        lastHeard = heard;
        boolean continuous = before != null && heard != null
                && before.generation == heard.generation
                && before.sampleRate == heard.sampleRate
                && heard.atNanoTime >= before.atNanoTime
                && heard.samplePosition >= before.samplePosition;
        if (!continuous) following = false;
        if (heard == null || senderPaused || heard.sampleRate != progress.sampleRate) return;
        if (awaitingResumption) {
            if (before != null && before.generation == heard.generation
                    && before.samplePosition == heard.samplePosition) return;
            awaitingResumption = false;
        }
        if (pending != null) {
            long distance = pending.streamTimestamp < 0 ? 0
                    : (int) (heard.samplePosition - pending.streamTimestamp);
            if (distance < 0) {
                if (following) samplesRun += heard.samplePosition - before.samplePosition;
                return;
            }
            appliedReport = pendingFacts;
            baseMs = pending.positionMs;
            samplesRun = distance;
            ranNs = 0;
            pending = null;
            pendingFacts = null;
            following = true;
            return;
        }
        if (continuous) {
            // A backwards jump needs the sender's next progress to name its place in the track.
            samplesRun += heard.samplePosition - before.samplePosition;
            following = true;
        }
    }

    /** Check the predicted anchor, then allow a bounded delay for AudioTrack snapshots. */
    long deadlineNs(long nowNs) {
        if (pending == null || senderPaused || pending.sampleRate <= 0
                || awaitingResumption) {
            retryUntilNs = Long.MIN_VALUE;
            return Long.MAX_VALUE;
        }
        AudioPosition.Snapshot heard = output.get();
        if (heard != null && heard.sampleRate == pending.sampleRate) {
            long samples = (int) (pending.streamTimestamp - heard.samplePosition);
            long at = heard.atNanoTime + (samples * 1_000_000_000L + heard.sampleRate - 1)
                    / heard.sampleRate;
            if (at > nowNs) {
                retryUntilNs = at + RETRY_WINDOW_NS;
                return at;
            }
        }
        // Identical snapshots can span several checks, or precede the output's restart.
        // They never advance the position; polling ends even if no new snapshot comes.
        if (retryUntilNs == Long.MIN_VALUE) retryUntilNs = nowNs + RETRY_WINDOW_NS;
        return nowNs < retryUntilNs ? Math.min(nowNs + RETRY_NS, retryUntilNs)
                : Long.MAX_VALUE;
    }

    long positionMs() {
        if (progress == null) return -1;
        long position = baseMs + ranNs / 1_000_000L
                + (progress.sampleRate > 0 ? samplesRun * 1000 / progress.sampleRate : 0);
        position = Math.max(0, position);
        long duration = durationMs();
        return duration > 0 ? Math.min(position, duration) : position;
    }

    TrackProgress report() { return appliedReport; }

    TrackProgress pendingReport() { return pendingFacts; }

    long durationMs() { return appliedReport == null ? 0 : appliedReport.durationMs; }

    void forget() {
        progress = null;
        appliedReport = null;
        pending = null;
        pendingFacts = null;
        lastHeard = null;
        retryUntilNs = Long.MIN_VALUE;
        following = false;
        senderPaused = false;
        awaitingResumption = false;
        stateBeforeOpening = false;
        resumingNs = 0;
        baseMs = 0;
        samplesRun = 0;
        ranNs = 0;
    }
}
