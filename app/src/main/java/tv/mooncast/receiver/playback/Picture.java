package tv.mooncast.receiver.playback;

/** A picture on its way through the decoder of {@link VideoRenderer}. */
final class Picture {
    final long timeUs;
    final long senderTimeNs;
    /** When the decoder was given it, and how long it had waited for that. */
    final long givenNs;
    final long waitedNs;
    int outputIndex;
    long deadlineNs;

    Picture(long timeUs, long senderTimeNs, long givenNs, long waitedNs) {
        this.timeUs = timeUs;
        this.senderTimeNs = senderTimeNs;
        this.givenNs = givenNs;
        this.waitedNs = waitedNs;
    }
}
