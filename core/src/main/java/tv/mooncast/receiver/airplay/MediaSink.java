package tv.mooncast.receiver.airplay;

/**
 * Where a session delivers what it receives. One sink serves one screen and one audio output;
 * the receiver gives it to a single session at a time.
 *
 * <p>Video frames arrive in decoding order from one thread and must all be decoded: a frame
 * left out breaks every later frame until the next key frame, and a sender is never asked for
 * one. {@link #onVideoFrame} may therefore block when the decoder is busy; the delay travels
 * back to the sender, which then adapts what it encodes. Audio frames arrive in sequence order
 * from another thread and must not block.
 */
public interface MediaSink {
    void onSessionOpened(SessionInfo session);

    /** The screen stream opened, before its first codec configuration or picture. */
    default void onVideoOpened() {}

    void onVideoFormat(VideoFormat format);

    void onVideoFrame(VideoFrame frame) throws InterruptedException;

    void onVideoClosed();

    void onAudioFormat(AudioFormat format);

    void onAudioFrame(AudioFrame frame);

    /** The sender discarded what it had sent; queued audio must not be played. */
    void onAudioFlush();

    void onAudioClosed();

    /** Volume set by the sender in decibels, from -30 to 0; -144 means muted. */
    void onVolume(double decibels);

    /**
     * The sender described the track it plays: this takes the place of what it said of the
     * track before. Told between the opening of the session and its end, like what
     * follows, from the thread of the sender's requests; a host that shows nothing of the
     * track leaves these three alone.
     */
    default void onTrackInfo(TrackInfo track) {}

    /**
     * The cover of the track: the bytes of an image file, at most
     * {@link TrackInfo#MAX_ARTWORK_BYTES}, of which only the first say that it is a JPEG or
     * a PNG; null when the sender says the track has none. The file is the sender's own
     * and nothing in it was checked: a host decodes it as it would a file from anywhere,
     * within bounds of its own.
     */
    default void onTrackArtwork(byte[] image) {}

    /** How far into its track the sender says it is, and how long the track is. */
    default void onTrackProgress(TrackProgress progress) {}

    /** An explicit player state; applies to music, not the sound of a mirrored screen. */
    default void onTrackPlaybackState(TrackPlaybackState state) {}

    /**
     * The sender of {@code session} hands over a video or a photo, on other connections,
     * while its session shows the screen or plays sound. What it hands over takes the
     * screen, and with {@code withSound} the audio output as well; the session stays open
     * under it, and gets both back when that is over ({@link #onSessionUncovered}).
     *
     * <p>The streams of the session go on arriving here meanwhile, all of them. Its
     * pictures must still be decoded: a sender sends a key frame when its stream starts
     * and hardly ever again, so that a host which left pictures out would have none to
     * show when the screen comes back. None is shown, and with {@code withSound} none of
     * its sound is heard, and neither may slow the sender down nor be kept for later.
     *
     * <p>Told before the video or the photo reaches the {@link PlaybackSink}, and again,
     * for a session that is under already, when what covers it changes: a video after a
     * photo takes the sound as well, a photo after a video gives it back. It may come
     * after {@link #onSessionClosed} for a session that closed by itself at that moment;
     * a host that no longer holds {@code session} answers false.
     *
     * <p>{@code cover} numbers each time the session is covered, in the order the receiver
     * covers it: see {@link #onSessionUncovered}.
     *
     * @return true when the host keeps the session under what covers it. False, which is
     *         what a host says that knows nothing of it: the session is then closed first,
     *         as it is for the video or the photo of any other sender.
     */
    default boolean onSessionCovered(SessionInfo session, boolean withSound, long cover) {
        return false;
    }

    /**
     * What covered {@code session} is over, whatever ended it: the screen and the sound
     * are the session's again, and its next picture is shown. Told after the
     * {@link PlaybackSink} heard of the end, from the thread that ended it; never for a
     * session that closed while it was under, which only hears {@link #onSessionClosed}.
     * As {@link #onSessionCovered}, it may come just after the session closed by itself.
     *
     * <p>{@code cover} is the number of the cover that ended. The thread that ended it may
     * be overtaken: a video played again, or the next one, covers the session anew and
     * this host hears of it before it hears of the end of the previous. An end whose
     * number is not that of the last cover heard gives nothing back.
     */
    default void onSessionUncovered(SessionInfo session, long cover) {}

    void onSessionClosed(SessionInfo session);
}
