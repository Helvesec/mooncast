package tv.mooncast.receiver.airplay;

import java.util.Arrays;

/**
 * The smallest of the values told in the last ten seconds, each the instant a frame arrived
 * less the instant it would have by a steady count of its samples: that of the frame which spent
 * the least time on the way. The network only ever delays a frame, so the earliest tells what
 * the sender does, where an average would tell what the network does. A value counts for ten
 * seconds because the two clocks drift apart: by a millisecond in that time at 100 ppm.
 *
 * <p>Not thread-safe: it is kept under the lock of its stream.
 */
final class EarliestArrivals {
    private static final int SLICES = 10;
    private static final long SLICE_NS = 1_000_000_000L;

    /** The smallest value of each second of local time, and the second each entry stands for. */
    private final long[] smallest = new long[SLICES];
    private final long[] slice = new long[SLICES];

    EarliestArrivals() {
        clear();
    }

    void clear() {
        Arrays.fill(slice, Long.MIN_VALUE);
    }

    /** Takes the value of a frame that arrived at {@code arrival}; returns the smallest now. */
    long take(long value, long arrival) {
        long at = Math.floorDiv(arrival, SLICE_NS);
        int index = (int) Math.floorMod(at, (long) SLICES);
        if (slice[index] != at || value < smallest[index]) {
            slice[index] = at;
            smallest[index] = value;
        }
        long least = value;
        for (int i = 0; i < SLICES; i++) {
            if (slice[i] > at - SLICES && smallest[i] < least) least = smallest[i];
        }
        return least;
    }
}
