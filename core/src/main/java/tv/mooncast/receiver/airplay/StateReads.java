package tv.mooncast.receiver.airplay;

import java.util.Locale;

/**
 * Which of the readings of a video's state are worth a line of the log. A sender reads the
 * state about once a second for as long as its video plays, and a line for each would bury
 * the others; no line at all hid, in a trial with an iPhone, whether it read the state or
 * not, and with that what it knew of the position and of the end.
 *
 * <p>A reading gets a line when it is the first one of its connection, the first one after
 * another request of that connection (a sender reads right after it asked for a video or
 * for a move, and keeps what it reads then), or when it tells something else than the one
 * before: no video, a video that loads, one that is ready, another speed. Each line counts
 * the readings and gives the time since the one before, so the pace shows without the rest;
 * and, with the position, how far a ready video says it is loaded.
 *
 * <p>Not thread-safe: the requests of one connection come one at a time.
 */
final class StateReads {
    private String told;
    private boolean afterRequest = true;
    private long count;
    private long lastNs;

    /** The connection carried a request that is not a reading. */
    void otherRequest() {
        afterRequest = true;
    }

    /**
     * Counts a reading.
     *
     * @param state what the reading is answered, or null when the session has no video
     * @return what to log of it, or null when it tells what the reading before told
     */
    String line(PlaybackState state, long nowNs) {
        String tells = tells(state);
        long sinceMs = count == 0 ? -1 : (nowNs - lastNs) / 1_000_000L;
        count++;
        lastNs = nowNs;
        if (!afterRequest && tells.equals(told)) return null;
        afterRequest = false;
        told = tells;
        return tells + where(state) + " (reading " + count
                + (sinceMs < 0 ? "" : ", " + sinceMs + " ms after the one before") + ")";
    }

    /** The position a reading gives and, of a video that is ready, how far it is loaded. */
    private static String where(PlaybackState state) {
        if (state == null) return "";
        String at = String.format(Locale.ROOT, ", at %.3f s", state.positionSeconds);
        if (!state.readyToPlay) return at;
        double loaded = 0;
        for (TimeRange range : state.loadedRanges) {
            loaded = Math.max(loaded, range.startSeconds + range.durationSeconds);
        }
        return at + String.format(Locale.ROOT, " of %.3f, loaded to %.3f s",
                state.durationSeconds, loaded);
    }

    /** What a reading tells apart from the position, which changes with every one. */
    private static String tells(PlaybackState state) {
        if (state == null) return "no video";
        if (!state.readyToPlay) {
            return state.durationSeconds == 0 ? "loading" : "not ready, rate " + state.rate;
        }
        return "ready, rate " + state.rate + (state.bufferEmpty ? ", buffer empty" : "");
    }
}
