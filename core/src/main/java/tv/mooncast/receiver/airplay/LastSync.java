package tv.mooncast.receiver.airplay;

/**
 * What the last synchronisation packet of an audio stream said: which sample is due at which
 * instant of the sender's clock, which sample the sender was about to send as the packet left,
 * and when the packet came. Not thread-safe: its stream keeps it under its own lock.
 *
 * <p>A FLUSH does not make the packet wrong by itself. An iPhone opens a stream with a packet,
 * a FLUSH some 20 ms later, and its next packet one or two seconds after the first; the frames
 * after the FLUSH are due 1.77 s after it, by the packet before it, which the following packets
 * all confirm. Waiting for the next packet loses the start of the sound when it comes later than
 * that. Whether the packet still holds is told by the first frame after the FLUSH: when the
 * sender went on counting its samples with time, that frame lies where the packet said the
 * sender would be by then, within {@link #STILL_HOLDS_MS}, and the packet times it. A sender that
 * paused stopped counting: it goes on behind that place by the whole pause, and the same sample
 * is due later by as much. One that moved elsewhere in the sound goes on far from it. Their
 * frames wait for a packet of their own.
 *
 * <p>What this cannot tell is a short stop. The first frame of a sender that goes on lies ahead
 * of where the packet said it would be, by the lead it sends with: 24 to 48 ms at the openings
 * of an iPhone on 18 November, up to a whole burst for a sender that sends in bursts. A stop
 * puts it behind by its length, so one up to {@link #STILL_HOLDS_MS} plus that lead is taken
 * for none: some 150 ms for that iPhone, 220 ms for bursts of 16 frames. No hand pauses that
 * briefly, but a move in the sound or a change of track that the phone makes by itself may:
 * its frames are then timed by the old packet, that much too early, until the next one comes,
 * and the output puts them back in place. With pictures, or on an output that keeps one speed,
 * it does so with a silence. Music alone on an output whose speed changes is placed again only
 * beyond 400 ms ({@code AudioSyncPolicy} of the app): its speed makes the error up, without a
 * silence, the sound ahead by the length of the stop meanwhile, some 30 s at 0.5 % for 150 ms.
 *
 * <p>Only a frame the sender sent after the FLUSH can tell. One it sent before, which reaches
 * the receiver after the FLUSH, still in flight or sent again, lies where the sender was before
 * a pause: it would confirm the packet for the frames of after the pause. The FLUSH names the
 * sample the sound that follows begins at ({@link FlushPoint}); what comes before it is let go,
 * and a FLUSH that names none confirms nothing: its frames wait for the next packet.
 */
final class LastSync {
    /**
     * How far, either way, the first frame after a FLUSH may lie for the packet to hold. A stop
     * passes for none up to this plus the lead of the sender's first frame, not this alone.
     */
    static final long STILL_HOLDS_MS = 100;

    private final int sampleRate;
    /** The 32-bit timestamp the packet named, and the instant of the sender's clock it is due. */
    private long timestamp;
    private long senderNs;
    /** The 32-bit timestamp of the sample the sender said it would send next. */
    private long nextSent;
    private long arrivalNs;
    /** A FLUSH came while the packet timed the stream, and no frame since to confirm it. */
    private boolean toConfirm;
    /** Where the last FLUSH said the sound begins, until a frame there or past it; or null. */
    private FlushPoint flushPoint;
    /** Frames let go since the last FLUSH for coming before its point. */
    private int letGo;

    LastSync(int sampleRate) {
        this.sampleRate = sampleRate;
    }

    void take(long timestamp, long senderNs, long nextSent, long arrivalNs) {
        this.timestamp = timestamp;
        this.senderNs = senderNs;
        this.nextSent = nextSent;
        this.arrivalNs = arrivalNs;
        toConfirm = false;
        flushPoint = null;
    }

    /**
     * A FLUSH came, naming where the sound that follows begins, or null when it named nothing.
     * {@code timing} is whether the packet timed the stream until then: the one that came
     * before a FLUSH already waits for its first frame, after another FLUSH, too.
     */
    void flushed(boolean timing, FlushPoint point) {
        toConfirm = point != null && (toConfirm || timing);
        flushPoint = point;
        letGo = 0;
    }

    /**
     * Whether the frame at {@code timestamp} is one the last FLUSH asked to discard: it comes
     * before the point the FLUSH named. That ends with the first frame at the point or past
     * it, and with the next packet or FLUSH: a sender that names a wrong point loses no more
     * than its sound until then.
     */
    boolean discards(long timestamp) {
        if (flushPoint == null) return false;
        if (flushPoint.isAfter(timestamp)) {
            letGo++;
            return true;
        }
        flushPoint = null;
        return false;
    }

    /** The frames that follow are another stream's: the packet says nothing of them. */
    void disown() {
        toConfirm = false;
    }

    /** Whether the next frame is the first after a FLUSH, which tells if the packet holds. */
    boolean awaitsFrame() {
        return toConfirm;
    }

    /**
     * How many milliseconds the first frame after a FLUSH, at {@code position} and come at
     * {@code arrival}, lies ahead of where the sender would be by then had it gone on counting
     * its samples with time since the packet; negative behind. That frame has then been seen.
     */
    long firstFrameOffMs(long position, long arrival) {
        toConfirm = false;
        long off = (int) (position - (nextSent + samplesSince(arrival)));
        return off * 1_000L / sampleRate;
    }

    /**
     * Whether the first frame after a FLUSH, at {@code position} and come at {@code arrival},
     * confirms the packet, which the log is told with how far off the frame lies.
     */
    boolean confirmedBy(long position, long arrival, ReceiverLog log) {
        long offMs = firstFrameOffMs(position, arrival);
        boolean holds = stillHolds(offMs);
        log.info("Audio after a flush: the first frame is " + offMs + " ms off where the last"
                + " sync left the sender; "
                + (holds ? "that sync still holds" : "awaiting the next")
                + (letGo > 0 ? " (" + letGo + " frames before the FLUSH point let go)" : ""));
        return holds;
    }

    static boolean stillHolds(long offMs) {
        return Math.abs(offMs) <= STILL_HOLDS_MS;
    }

    /** The instant of the sender's clock at which the sample the packet named is due. */
    long dueSenderNs() {
        return senderNs;
    }

    /**
     * The timestamp the sender has reached by {@code arrival}, a {@link System#nanoTime()}
     * instant, if it went on counting its samples with time since the packet.
     */
    long timestampBy(long arrival) {
        return timestamp + samplesSince(arrival);
    }

    /**
     * The instant of the sender's clock at which the sample at {@code position} is due. The
     * sample the packet named is seconds away from the frames around it, on either side: their
     * distance is the difference of the timestamps read as a signed 32-bit number, whichever of
     * the two is past the wrap and whether or not a frame came before the packet.
     */
    long senderNs(long position) {
        long ahead = (int) (position - timestamp);
        return senderNs + ahead * 1_000_000_000L / sampleRate;
    }

    private long samplesSince(long arrival) {
        return (arrival - arrivalNs) / 1_000_000L * sampleRate / 1_000L;
    }
}
