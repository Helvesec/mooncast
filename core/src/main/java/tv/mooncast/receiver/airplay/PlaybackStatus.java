package tv.mooncast.receiver.airplay;

/** What a video played from its address is doing, as its sender is told. */
public enum PlaybackStatus {
    /** Fetching: nothing moves on screen yet, or playback stalled for lack of data. */
    LOADING,
    PLAYING,
    PAUSED,
    /**
     * The video reached its end. It is over: the receiver sends no {@code onStop} for it.
     * Should its sender ask to play it again, the host is given it anew with
     * {@link PlaybackSink#onPlay}.
     */
    ENDED,
    /** The video cannot be played or broke. It is over, as after {@link #ENDED}. */
    FAILED;

    /** True for a status after which the video no longer exists for the receiver. */
    public boolean isFinal() { return this == ENDED || this == FAILED; }
}
