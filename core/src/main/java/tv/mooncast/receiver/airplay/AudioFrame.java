package tv.mooncast.receiver.airplay;

/** One encoded audio frame, or the place of one that was lost on the way. */
public final class AudioFrame {
    /** Decrypted frame, or null when the frame was lost and its duration must be filled. */
    public final byte[] payload;
    /** Position of the first sample of the frame, counted in samples since an arbitrary origin. */
    public final long samplePosition;
    /** Time on the sender's clock at which the first sample is due; {@link Long#MIN_VALUE} if not known yet. */
    public final long senderTimeNs;
    public final long arrivalNanoTime;

    AudioFrame(byte[] payload, long samplePosition, long senderTimeNs, long arrivalNanoTime) {
        this.payload = payload;
        this.samplePosition = samplePosition;
        this.senderTimeNs = senderTimeNs;
        this.arrivalNanoTime = arrivalNanoTime;
    }

    public boolean lost() { return payload == null; }
}
