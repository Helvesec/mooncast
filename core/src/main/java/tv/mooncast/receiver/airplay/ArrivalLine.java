package tv.mooncast.receiver.airplay;

/**
 * When the samples of a run are due by the arrival of its frames alone: a frame is due a fixed
 * lead after it arrives, along a line that a steady count of samples draws through the earliest
 * arrivals ({@link EarliestArrivals}). It reads no clock: each call is given its instant.
 *
 * <p>The line is drawn once frames have come for a while. It then follows the drift between the
 * two clocks, and nothing faster: by {@link #MOST_PPM} at most, which an output makes up by its
 * speed unheard, so that the jitter of the network bends nothing.
 *
 * <p>Frames may come so far off the line that it no longer tells when they can be played: after
 * a pause the sender did not announce, or when the network held them back. Which of the two
 * the next ones tell. A network that stood still gives back what it kept, and the last of it
 * is on the line again: the line held. A sender that stopped goes on off the line, and after
 * {@link #DOUBT_NS} the line is drawn anew where it is now. Until one or the other, the line
 * times nothing.
 *
 * <p>Not thread-safe: its stream keeps it under its own lock.
 */
final class ArrivalLine {
    /** Five times what the clocks of two devices drift apart, a tenth of what is ever heard. */
    static final long MOST_PPM = 500;
    /** How long frames come off the line before it is drawn anew. */
    static final long DOUBT_NS = 500_000_000L;
    /**
     * How long before it is due a frame must still go out, at least, when the line is drawn
     * anew or when it held: the margin a frame that was lost is given up at.
     */
    private static final long PLAY_MARGIN_NS = ResendSchedule.PLAY_MARGIN_NS;
    /** Off the line by less than this is the jitter of a network, whatever the lead. */
    private static final long LEAST_OFF_NS = 250_000_000L;
    /** How far ahead a frame may be due: a player keeps four seconds of sound, not more. */
    private static final long MOST_AHEAD_NS = 3_250_000_000L;
    /** An interval between two frames longer than this lets the line move no further. */
    private static final long LONGEST_STEP_NS = 1_000_000_000L;

    private final int sampleRate;
    private final long leadNs;
    private final long waitNs;
    private final long mostLateNs;
    private final long mostEarlyNs;
    private final EarliestArrivals earliest = new EarliestArrivals();
    private boolean begun;
    /** The sample positions are counted from here, and the first frame of it arrived then. */
    private long origin;
    private long firstArrivalNs;
    /** The smallest value of the arrivals so far, until the line is drawn. */
    private long earliestNs;
    private boolean drawn;
    /** When the sample at {@link #origin} arrives by the line. */
    private long lineNs;
    private long followedNs;
    private boolean doubted;
    private long doubtedSinceNs;
    private long doubtedNs;

    /**
     * @param leadNs how long after it arrives a frame is due
     * @param waitNs how long after the first frame the line is drawn
     */
    ArrivalLine(int sampleRate, long leadNs, long waitNs) {
        this.sampleRate = sampleRate;
        this.leadNs = leadNs;
        this.waitNs = waitNs;
        mostLateNs = Math.max(LEAST_OFF_NS, leadNs - PLAY_MARGIN_NS - DOUBT_NS);
        mostEarlyNs = Math.max(LEAST_OFF_NS, MOST_AHEAD_NS - leadNs);
    }

    /** The newest frame of the run arrived. */
    void arrived(long position, long arrival) {
        if (!begun) {
            begun = true;
            origin = position;
            firstArrivalNs = arrival;
        }
        long value = arrival - samplesNs(position);
        if (!drawn) {
            earliestNs = earliest.take(value, arrival);
            return;
        }
        long off = value - lineNs;
        if (off > mostLateNs || off < -mostEarlyNs) {
            doubtedNs = doubted ? Math.min(doubtedNs, value) : value;
            if (!doubted) doubtedSinceNs = arrival;
            doubted = true;
            return;
        }
        doubted = false;
        long most = Math.min(Math.max(0, arrival - followedNs), LONGEST_STEP_NS)
                * MOST_PPM / 1_000_000L;
        followedNs = arrival;
        long toward = earliest.take(value, arrival) - lineNs;
        lineNs += Math.max(-most, Math.min(most, toward));
    }

    /** Whether the frames that came may go out by the line at {@code now}; it may be drawn now. */
    boolean holds(long now) {
        if (!begun) return false;
        if (!drawn) {
            if (now - firstArrivalNs < waitNs) return false;
            drawn = true;
            lineNs = earliestNs;
            followedNs = now;
        } else if (doubted) {
            if (now - doubtedSinceNs < DOUBT_NS) return false;
            doubted = false;
            lineNs = doubtedNs;
            followedNs = now;
            earliest.clear();
        }
        return true;
    }

    /** Whether a line was drawn, which may be in doubt by now. */
    boolean drawn() { return drawn; }

    /** The local instant the sample at {@code position} is due at by the line drawn last. */
    long dueNs(long position) {
        return lineNs + samplesNs(position) + leadNs;
    }

    /** How long after {@link #origin} a sample comes; that of days does not overflow. */
    private long samplesNs(long position) {
        long samples = position - origin;
        return samples / sampleRate * 1_000_000_000L
                + samples % sampleRate * 1_000_000_000L / sampleRate;
    }
}
