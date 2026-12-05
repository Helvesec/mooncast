package tv.mooncast.receiver.airplay;

/**
 * How a host reports on the video it was given in {@link PlaybackSink#onPlay}; the receiver
 * passes each change on to the sender, which shows it in its own controls.
 *
 * <p>Any thread may call it, at any time, also from inside {@code onPlay}: the call returns
 * at once and takes no lock that a {@link PlaybackSink} method is called under. Calls about
 * a video that is no longer the current one are ignored, so a player that reports late does
 * no harm.
 */
public interface PlaybackListener {
    void onPlaybackStatus(PlaybackStatus status);
}
