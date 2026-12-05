package tv.mooncast.receiver.airplay;

/**
 * Where the receiver hands over what a sender asks it to show by itself: a video given by its
 * address, which the host fetches and plays, or a photo given whole. It is apart from
 * {@link MediaSink}, which is fed a stream the sender encodes: a host may mirror without ever
 * playing an address.
 *
 * <p>The receiver calls these methods one at a time, from the thread of the request that asks
 * for them, and the sender waits for the answer meanwhile: none may block for long. Loading
 * the video goes on after {@link #onPlay} returned, and the host tells how it fares through
 * the {@link PlaybackListener} it was given.
 *
 * <p>The screen and the sound are shared with the sessions of {@link MediaSink} by one rule:
 * whoever asked last has them, each for what it uses.
 * <ul>
 * <li>A video is seen and heard. It closes the session in progress that set up a stream,
 * of the screen or of sound, before {@link #onPlay}; and it is told {@link #onStop} before
 * {@link MediaSink#onSessionOpened} when a session opens, even one that only plays sound.
 * A session that set up no stream stays open beside the video it preceded: Safari opens
 * one before it hands a video over, and keeps it for as long as the video is its own.
 * <li>A photo is only seen. It closes a session that mirrors a screen, and leaves alone one
 * that only plays sound: the music goes on under the photo. It is told
 * {@link #onPhotoCleared} when a session sets up its screen stream, which is after
 * {@link MediaSink#onSessionOpened} and before {@link MediaSink#onVideoFormat}; a session
 * that never sets one up never clears it.
 * <li>The video or the photo of the very sender whose session mirrors is apart: it closes
 * nothing. A host that says so ({@link MediaSink#onSessionCovered}) keeps that session open
 * under it, and is told {@link MediaSink#onSessionUncovered} after {@link #onStop} or
 * {@link #onPhotoCleared}, or once the video ended or failed by itself.
 * </ul>
 *
 * <p>The session of a sender sets the volume of the video of that same sender
 * ({@link #onVolume}); the session of anybody else leaves it alone.
 *
 * <p>The sender of a video may choose among its tracks, such as its subtitles, in the player
 * of its device ({@link #onSelection}); a host that does nothing with it keeps its own choice.
 *
 * <p>A photo lasts as long as its sender is there: it is cleared when the sender closes the
 * last channel it turned around for events, or, for a sender that opened none, when the
 * connection the photo came on ends. A video plays on without its sender.
 */
public interface PlaybackSink {
    /**
     * Start playing a video. It replaces a video already playing, which is told nothing
     * more; a photo on screen was cleared just before.
     *
     * @param listener where to tell what becomes of this video, and of no other
     */
    void onPlay(PlaybackRequest request, PlaybackListener listener);

    /**
     * True for a host that plays a video whose address only its sender can read
     * ({@link PlaybackRequest#readBySender}): it never gives such an address to its player,
     * and asks the sender for what is there through the {@link SenderResources} it is
     * given with the video. False, which is what a host says that knows nothing of it:
     * the receiver then refuses such a video when it is asked for, as it always did.
     */
    default boolean playsThroughSender() { return false; }

    /**
     * Start playing a video, as {@link #onPlay(PlaybackRequest, PlaybackListener)}, with
     * the means to ask its sender for the resources only the sender can read. This is the
     * form the receiver calls; a host that does not override it gets the other, and never
     * a video its player could not fetch by itself.
     *
     * @param sender serves this video and no other: see {@link SenderResources}
     */
    default void onPlay(PlaybackRequest request, PlaybackListener listener,
            SenderResources sender) {
        if (request.readBySender()) {
            // Not reached while playsThroughSender() says no; a host that says yes and
            // forgot this method must not hand the address to its player.
            listener.onPlaybackStatus(PlaybackStatus.FAILED);
            return;
        }
        onPlay(request, listener);
    }

    /**
     * Move to a position, in seconds from the start of the video: a finite number, 0 or
     * more. It may lie past the end, which only the player knows.
     */
    void onSeek(double positionSeconds);

    /**
     * Set the speed: 0 pauses, 1 plays. A sender sends no other value in practice; the
     * receiver lets through none below 0 or above 2.
     */
    void onRate(double rate);

    /**
     * Silence the video, or give it its sound back, while it loads or plays. A sender says
     * in its play request whether the video starts silent ({@code muted}) and may say the
     * contrary a few milliseconds later: an iPhone hands over with {@code muted} a video
     * its page played without sound, and takes the silence off at once.
     */
    void onMuted(boolean muted);

    /**
     * The sender of the video set the volume of its session, with the volume keys of its
     * device: in decibels as {@link MediaSink#onVolume}, from -30 to 0, -144 for muted. An
     * iPhone sets the volume of the video it handed over in no other way (measured on
     * 16 November 2026). Told while the video loads or plays, never for the video of
     * another sender; and right after {@link #onPlay}, for a video that starts while its
     * sender has a session open on which it set a volume before, which it does not say
     * again. It goes with the volume of the play request, which it multiplies, and with
     * {@link #onMuted}, which silences the video whatever the volume. A host that knows
     * nothing of it plays every video at the volume of its play request.
     */
    default void onVolume(double decibels) {}

    /**
     * The sender described this video on its associated audio stream. The listener is the
     * one given in {@link #onPlay}. The metadata holds the current title and channel in
     * {@link TrackInfo#title} and {@link TrackInfo#artist}, with empty strings for missing
     * fields. A video replayed after its end can hear its description again after onPlay.
     */
    default void onVideoMetadata(PlaybackListener video, TrackInfo metadata) {}

    /**
     * The sender of the video chose among its tracks: {@code chosen} holds all it said for
     * this video, each group of tracks as it said it last, such as the subtitles in a
     * language or none of them. Told while the video loads or plays, after its
     * {@link #onPlay}; and right after {@link #onPlay} for a video played again after its
     * end, with what was chosen for it before. Never told twice in a row the same: an iPhone
     * says each choice two or three times. A host that does nothing with it keeps its own
     * choice of tracks.
     */
    default void onSelection(MediaSelection chosen) {}

    /** The sender closed its last reverse channel; neither a playlist stop nor a broken link. */
    default void onSenderSessionEnded(String session) {}

    /** Raw intent, even when repeated: an explicit sender choice overrides a local one. */
    default void onSelectionRequested(MediaSelection chosen) {}

    /**
     * The video is over for the sender, or the screen went to someone else: stop and free
     * the player. Not called for a video whose listener was told it ended or failed.
     */
    void onStop();

    /**
     * The same, the sender of the video taking it back itself: it removed it from its list,
     * stopped it, or closed its channel. A sender that hands over one video after another
     * takes each back 145 to 504 ms before it asks for the next (an iPhone, 20 November 2026),
     * which a host may wait for on the screen of the one taken back. A host that does not
     * tell the two apart is told {@link #onStop}.
     */
    default void onTakenBack() { onStop(); }

    /**
     * The sender of what plays put a video in its queue, which is never played here
     * ({@link MediaPlayback#queued}): a music app that goes back from the clip of its track to
     * its cover does it 31 to 43 ms after it took the clip back. Nothing more is to come on the
     * screen of that clip. A host that waits for nothing ignores it.
     */
    default void onQueued() {}

    /**
     * Where the video is now. A sender asks about once a second while it plays, and also a
     * few milliseconds after it asked for the video and after each move it asks for; the
     * answer must come at once, from what the player last reported. Safari runs a clock of
     * its own from the position it reads at those moments, so the position must be where
     * the video is going: its start position while it loads, the position of a move as
     * soon as it was asked for.
     */
    PlaybackState playbackState();

    /** Show a photo; it replaces the photo on screen. A video playing was stopped just before. */
    void onPhoto(Photo photo);

    /** One replacement request, so an asynchronous host can cancel both parts together. */
    default void onPhoto(Photo photo, boolean stopVideo) {
        if (stopVideo) onStop();
        onPhoto(photo);
    }

    /** Take the photo off the screen. */
    void onPhotoCleared();
}
