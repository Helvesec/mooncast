package tv.mooncast.receiver.airplay;

import java.util.Arrays;

/**
 * Relation between the sender's clock, which stamps video frames and audio, and this device's
 * {@link System#nanoTime()}. Both media are presented through this one mapping, which is what
 * keeps them together.
 *
 * <p>The relation is measured by timing exchanges with the sender. Until the first one
 * completes, and for a sender that answers none, it is estimated from arrivals: the packet
 * that crossed the network fastest in the last ten seconds gives the offset.
 */
public final class SenderClock {
    /** A measured offset further than this from the current one is a clock step, taken at once. */
    private static final long STEP_NS = 60_000_000L;
    private static final int WINDOW = 8;
    /**
     * How long an arrival counts. The two clocks drift apart, and an arrival kept for ever
     * would hold the estimate where a sender whose clock runs slow no longer is; within ten
     * seconds two crystals move apart by a millisecond at most.
     */
    private static final long ARRIVAL_WINDOW_NS = 10_000_000_000L;
    private static final int ARRIVAL_SLICES = 10;
    private static final long ARRIVAL_SLICE_NS = ARRIVAL_WINDOW_NS / ARRIVAL_SLICES;

    private final long[] sampleOffsetNs = new long[WINDOW];
    private final long[] sampleDelayNs = new long[WINDOW];
    private int samples;
    /** The fastest arrival of each slice of local time, and the slice each entry stands for. */
    private final long[] sliceOffsetNs = new long[ARRIVAL_SLICES];
    private final long[] sliceNumber = new long[ARRIVAL_SLICES];
    private boolean measured;
    private boolean estimated;
    /** Sender time minus local time. */
    private long offsetNs;

    public SenderClock() {
        Arrays.fill(sliceNumber, Long.MIN_VALUE);
    }

    /** One completed timing exchange: local send, sender receive, sender send, local receive. */
    public synchronized void onExchange(long localSendNs, long senderReceiveNs,
            long senderSendNs, long localReceiveNs) {
        long delay = (localReceiveNs - localSendNs) - (senderSendNs - senderReceiveNs);
        if (delay < 0) return;
        long offset = ((senderReceiveNs - localSendNs) + (senderSendNs - localReceiveNs)) / 2;
        // An exchange misplaces the offset by half its round trip at most. One that disagrees
        // with the current offset by more than a step on top of that shows that the sender's
        // clock itself jumped, and the earlier exchanges describe a clock that is gone.
        if (measured && Math.abs(offset - offsetNs) > STEP_NS + delay / 2) samples = 0;
        sampleOffsetNs[samples % WINDOW] = offset;
        sampleDelayNs[samples % WINDOW] = delay;
        samples++;
        int best = 0;
        int count = Math.min(samples, WINDOW);
        for (int i = 1; i < count; i++) {
            if (sampleDelayNs[i] < sampleDelayNs[best]) best = i;
        }
        long candidate = sampleOffsetNs[best];
        if (!measured || Math.abs(candidate - offsetNs) > STEP_NS) {
            offsetNs = candidate;
        } else {
            offsetNs += (candidate - offsetNs) / 4;
        }
        measured = true;
    }

    /** A media packet stamped {@code senderNs} arrived at {@code localNs}. */
    public synchronized void onArrival(long senderNs, long localNs) {
        if (measured) return;
        long candidate = senderNs - localNs;
        long slice = Math.floorDiv(localNs, ARRIVAL_SLICE_NS);
        int index = (int) Math.floorMod(slice, (long) ARRIVAL_SLICES);
        // The largest value belongs to the packet that spent the least time on the way.
        if (sliceNumber[index] != slice || candidate > sliceOffsetNs[index]) {
            sliceNumber[index] = slice;
            sliceOffsetNs[index] = candidate;
        }
        long best = candidate;
        for (int i = 0; i < ARRIVAL_SLICES; i++) {
            if (sliceNumber[i] > slice - ARRIVAL_SLICES && sliceOffsetNs[i] > best) {
                best = sliceOffsetNs[i];
            }
        }
        offsetNs = best;
        estimated = true;
    }

    /** True once at least one timing exchange with the sender has completed. */
    public synchronized boolean measured() { return measured; }

    public synchronized boolean known() { return measured || estimated; }

    public synchronized long offsetNs() { return offsetNs; }

    /**
     * How long a datagram and its answer usually take between this device and the sender,
     * the time the sender keeps the request left out: the median of the last exchanges, the
     * upper one of two. One slow exchange does not move it, nor does one quick exchange hide
     * a network that is slow. Negative as long as no exchange has completed.
     */
    public synchronized long roundTripNs() {
        int count = Math.min(samples, WINDOW);
        if (!measured || count == 0) return -1;
        long[] sorted = Arrays.copyOf(sampleDelayNs, count);
        Arrays.sort(sorted);
        return sorted[count / 2];
    }

    /** The {@link System#nanoTime()} that corresponds to {@code senderNs} on the sender. */
    public synchronized long toLocalNanoTime(long senderNs) {
        return senderNs - offsetNs;
    }
}
