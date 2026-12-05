package tv.mooncast.receiver.airplay;

import java.util.function.BooleanSupplier;

/**
 * Times the sound of a stream whose frames come without any synchronisation packet, by their
 * arrival ({@link ArrivalLine}): a telephone was seen to send music for minutes without one, and
 * nothing else says when a sample is due. The sound is heard as long after it arrives as that of
 * the sender's timed streams is ({@link SoundLead}).
 *
 * <p>A sender that synchronises keeps the word: nothing is timed here while a packet times the
 * stream, nor before one could still come. The frames of a run wait for it as they always did.
 * A Mac that plays its music sends its first packet a second after its first frame (bench, 125
 * frames of 352 samples), so a stream is left {@link #WAIT_NS}, and the first frame still goes
 * out half a second before it is due: a shorter wait would time that Mac's start here, then
 * correct it. A lead that leaves less time than that is waited for less, {@link #LEAST_WAIT_NS}
 * at least. A stream that had a packet has a sender that synchronises: after a FLUSH its next
 * one may come two seconds later, {@link #AFTER_SYNC_WAIT_NS}, which is how long its frames are
 * kept for it at most; past that they are lost if nothing times them.
 *
 * <p>Never with pictures. The sound of a mirrored screen must stay with them, and only the
 * sender's stamps say how: the delay of the network, which the arrivals hold, is not the same
 * for both, and the lead of music is ten times that of a screen. No sound is timed here while the
 * pictures of the session are open, nor ever when it is encoded as that of a screen is, whose
 * stream may open before the pictures do. A line that times music when pictures open is dropped.
 *
 * <p>Deadlines are given on the sender's clock like those of any frame, so the player treats
 * them alike; they can be given only once that clock is known.
 *
 * <p>Not thread-safe: its stream keeps it under its own lock.
 */
final class ArrivalTiming {
    static final long WAIT_NS = 1_250_000_000L;
    static final long LEAST_WAIT_NS = 250_000_000L;
    static final long AFTER_SYNC_WAIT_NS = 2_000_000_000L;
    /** How long before its first frame is due a run stops waiting for a packet, at the latest. */
    private static final long START_MARGIN_NS = 500_000_000L;
    /** A run that waits for a packet and got no frame for this long begins again. */
    private static final long STOPPED_NS = 200_000_000L;

    private final AudioFormat format;
    private final SenderClock clock;
    private final SoundLead lead;
    private final long offeredLeadNs;
    private final BooleanSupplier pictures;
    private final ReceiverLog log;
    private boolean everSynced;
    private boolean told;
    /** The line of the run, or null: no frame yet, a packet times it, or pictures are open. */
    private ArrivalLine line;
    private long lineLeadNs;
    private long lineWaitNs;
    private long lastArrivalNs;
    /** The lead the frames of a run timed by the sender show, and over how many samples. */
    private final EarliestArrivals shown = new EarliestArrivals();
    private long shownSamples;

    /**
     * @param offeredLeadNs the lead of a sender none of whose streams showed one yet
     * @param pictures whether the pictures of the session are open now
     */
    ArrivalTiming(AudioFormat format, SenderClock clock, SoundLead lead, long offeredLeadNs,
            BooleanSupplier pictures, ReceiverLog log) {
        this.format = format;
        this.clock = clock;
        this.lead = lead;
        this.offeredLeadNs = offeredLeadNs;
        this.pictures = pictures;
        this.log = log;
    }

    /** The newest frame of a run that no packet times arrived. */
    void arrived(long position, long arrival) {
        if (!allowed()) return;
        // After a FLUSH that names no point, frames of before it may come, then a pause: the
        // time left for a packet counts from the frames that packet is for.
        if (everSynced && line != null && !line.drawn()
                && arrival - lastArrivalNs > STOPPED_NS) line = null;
        lastArrivalNs = arrival;
        if (line == null) {
            lineLeadNs = lead.ns(offeredLeadNs);
            lineWaitNs = everSynced ? AFTER_SYNC_WAIT_NS
                    : Math.max(LEAST_WAIT_NS, Math.min(WAIT_NS, lineLeadNs - START_MARGIN_NS));
            line = new ArrivalLine(format.sampleRate, lineLeadNs, lineWaitNs);
        }
        line.arrived(position, arrival);
    }

    /** The same of a run that a packet times: the frame is due at {@code dueNs}, local time. */
    void arrivedTimed(long dueNs, long arrival) {
        if (!allowed()) return;
        long least = shown.take(arrival - dueNs, arrival);
        shownSamples += format.samplesPerFrame;
        if (shownSamples >= format.sampleRate) lead.shown(-least);
    }

    /** Whether the frames of a run that no packet times go out timed by their arrival. */
    boolean times(long now) {
        if (!allowed() || line == null || !clock.known() || !line.holds(now)) return false;
        if (!told) {
            told = true;
            log.info("Audio stream: no synchronisation came in " + lineWaitNs / 1_000_000L
                    + " ms; the sound is timed by its arrival, " + lineLeadNs / 1_000_000L
                    + " ms after it");
        }
        return true;
    }

    /**
     * The same when no frame comes: those of a stream that had a packet wait for the next one
     * as long as nothing follows them, for a frame of before a pause would be heard in it.
     */
    boolean timesWithoutMore(long now) {
        return !everSynced && times(now);
    }

    /** When the sample at {@code position} is due on the sender's clock, or the least long. */
    long senderNs(long position) {
        return drawn() ? line.dueNs(position) + clock.offsetNs() : Long.MIN_VALUE;
    }

    /** The same in local time, or {@link ResendSchedule#DUE_UNKNOWN}. */
    long dueNs(long position) {
        return drawn() ? line.dueNs(position) : ResendSchedule.DUE_UNKNOWN;
    }

    private boolean drawn() {
        return allowed() && line != null && line.drawn() && clock.known();
    }

    void runEnded() {
        line = null;
        shown.clear();
        shownSamples = 0;
    }

    /** A packet times the stream from now on. */
    void synced() {
        everSynced = true;
        line = null;
    }

    private boolean allowed() {
        if (format.codec != AudioFormat.Codec.AAC_ELD && !pictures.getAsBoolean()) return true;
        runEnded();
        return false;
    }
}
