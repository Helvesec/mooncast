package tv.mooncast.receiver.playback;

import java.util.Locale;

/** A lifetime shared by the immutable decision snapshot and its possibly late worker. */
final class MusicJoinTiming {
    volatile boolean requested;
    volatile boolean missedDeadline;
    volatile long firstTailWriteNs;
    volatile long readyNs;
    volatile long startedNs;
    volatile boolean stopped;

    String summary() {
        if (!requested || stopped && startedNs == 0) return "estimate not started";
        if (stopped && readyNs == 0) return "estimate failed before readiness";
        long ready = readyNs, written = firstTailWriteNs;
        if (written == 0) return ready == 0 ? "estimate pending before first held-tail write"
                : "estimate ready before first held-tail write";
        if (ready != 0) return String.format(Locale.ROOT,
                "estimate ready %+.3f ms after first held-tail write", (ready - written) / 1e6);
        return String.format(Locale.ROOT,
                "estimate not ready; at least +%.3f ms after first held-tail write",
                Math.max(0, System.nanoTime() - written) / 1e6);
    }
}
