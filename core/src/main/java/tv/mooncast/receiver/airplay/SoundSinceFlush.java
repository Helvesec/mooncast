package tv.mooncast.receiver.airplay;

/**
 * The sound an audio stream took since it opened, or since the last FLUSH its listener was told
 * of, as its first and its last frame tell it: whether a FLUSH asks to discard any of it.
 *
 * <p>The FLUSH comes on the control connection and the frames as datagrams: nothing keeps them
 * in the order they were sent. An iPhone's first frame follows its FLUSH by 1 to 6 ms, and on 19
 * November, at 09:27:19, one FLUSH was handled 2.4 s after its stream opened, behind a cover
 * sent on the same connection. A sender that sends by bursts may also see its first burst come
 * ahead of a FLUSH that names the first frame of it, as the test sender of the bench did by its
 * own race until 20 November. When all the sound since then lies at the point the FLUSH names
 * or past it, the FLUSH asks to discard none of it, and forgetting it would lose the start of
 * the sound.
 *
 * <p>The first frame tells for all only while the frames since are one run: a run that ends
 * otherwise than by a FLUSH leaves it nothing to say until the next FLUSH. And only a FLUSH that
 * names a sequence number can tell: a sender may go back in its samples after a pause, under new
 * numbers. That number is compared on 16 bits, which tells which side of the point a frame lies
 * only within 32 767 frames of it: the last frame taken must lie within as many samples of the
 * point as the first, which keeps all the frames since well inside that. A sender that would go
 * on after its FLUSH under the same numbers and the same timestamps with other sound would keep
 * the sound of before; no iPhone does.
 *
 * <p>Not thread-safe, but for {@link #listenerToldAtOnce()}: its stream keeps it under its own
 * lock.
 */
final class SoundSinceFlush {
    /** How far before the first frame a point may lie: as far as a stream's frames ever do. */
    private final long farSamples;
    private boolean taken;
    private int firstSequence;
    private long firstTimestamp;
    private long lastTimestamp;
    /** A run ended since the first frame, otherwise than by a FLUSH. */
    private boolean runEnded;
    /** The listener was told of a FLUSH without waiting for the stream. */
    private volatile boolean listenerTold;

    SoundSinceFlush(long farSamples) {
        this.farSamples = farSamples;
    }

    /** A frame was taken into the stream: its 16-bit sequence number and 32-bit timestamp. */
    void taken(int sequence16, long timestamp) {
        lastTimestamp = timestamp;
        if (taken) return;
        taken = true;
        firstSequence = sequence16;
        firstTimestamp = timestamp;
    }

    /** The run ended otherwise than by a FLUSH. */
    void runEnded() {
        if (taken) runEnded = true;
    }

    /**
     * The listener was told of a FLUSH at once, without the stream: the FLUSH is then one that
     * discards, whatever came. Called without the stream's lock.
     */
    void listenerToldAtOnce() {
        listenerTold = true;
    }

    /**
     * Whether a FLUSH at {@code point} leaves all the sound taken since then as it is, which
     * the log is told: the point names a sequence number, the first frame is at it or past it,
     * by its number and by its timestamp, and the first and the last frame are no further past
     * it than a stream's frames ever are. When not, the FLUSH discards, and the sound counts
     * anew from the next frame taken.
     */
    boolean keepsAll(FlushPoint point, ReceiverLog log) {
        boolean keeps = !listenerTold && taken && !runEnded && point != null
                && point.isAtOrBeforeFrame(firstSequence) && isNearPast(point, firstTimestamp)
                && isNearPast(point, lastTimestamp);
        listenerTold = false;
        if (keeps) {
            log.info("FLUSH discards nothing: all the sound taken since the stream opened, or"
                    + " since the FLUSH before, begins at its point or past it");
            return true;
        }
        taken = false;
        runEnded = false;
        return false;
    }

    /** Whether {@code timestamp} lies at {@code point} or past it, {@link #farSamples} at most. */
    private boolean isNearPast(FlushPoint point, long timestamp) {
        return !point.isAfter(timestamp) && (int) (timestamp - point.timestamp) <= farSamples;
    }
}
