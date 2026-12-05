package tv.mooncast.receiver.playback;

import java.util.Locale;

/** A preallocated observation snapshot; only the diagnostic consumer formats its values. */
final class MusicJoinDetails {
    String description;
    MusicJoinGain.Result result;
    boolean applied;
    int rate;
    int tailFrames;
    int prefixFrames;
    MusicJoinTiming timing;
    String advanceFailure;

    MusicJoinDetails() { reset(); }

    void reset() {
        description = MusicJoinLog.TAIL_NOT_REACHED;
        result = null;
        applied = false;
        rate = tailFrames = prefixFrames = 0;
        timing = null;
        advanceFailure = null;
    }

    void copyFrom(MusicJoinDetails source) {
        description = source.description;
        result = source.result;
        applied = source.applied;
        rate = source.rate;
        tailFrames = source.tailFrames;
        prefixFrames = source.prefixFrames;
        timing = source.timing;
        advanceFailure = source.advanceFailure;
    }

    String summary() {
        String decision = applied && result != null ? result.summary()
                : description + (result == null ? "" : result.measurements());
        if (applied && result != null) {
            decision += result.measurements() + "; new plateau start "
                    + MusicJoinMetrics.decimal(result.plateauStartMs) + " ms; original new 20 ms ["
                    + MusicJoinMetrics.levels(result.originalFreshLevels) + "] dBFS";
        }
        if (rate == 0) return decision;
        return decision + (advanceFailure == null ? "" : "; advance unavailable: " + advanceFailure)
                + "; tail P + A "
                + (tailFrames < 0 && advanceFailure != null
                        ? "unavailable" : milliseconds(tailFrames) + " ms")
                + "; prefix ready " + milliseconds(prefixFrames) + " ms; "
                + (timing == null ? "estimate not started" : timing.summary());
    }

    private String milliseconds(int frames) {
        return String.format(Locale.ROOT, "%.1f", frames * 1000.0 / rate);
    }
}
