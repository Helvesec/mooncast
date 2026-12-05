package tv.mooncast.receiver.airplay;

/** One H.264 access unit in Annex B form. */
public final class VideoFrame {
    public final byte[] annexB;
    public final boolean keyFrame;
    /** Capture time on the sender's clock, in nanoseconds. */
    public final long senderTimeNs;
    /** {@link System#nanoTime()} when the frame was read from the network. */
    public final long arrivalNanoTime;

    VideoFrame(byte[] annexB, boolean keyFrame, long senderTimeNs, long arrivalNanoTime) {
        this.annexB = annexB;
        this.keyFrame = keyFrame;
        this.senderTimeNs = senderTimeNs;
        this.arrivalNanoTime = arrivalNanoTime;
    }
}
