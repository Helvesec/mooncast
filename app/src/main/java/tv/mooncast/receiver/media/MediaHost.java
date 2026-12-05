package tv.mooncast.receiver.media;

import tv.mooncast.receiver.airplay.PlaybackRequest;

/**
 * What the presenter of the videos and the photos asks of the service that owns it
 * ({@link MediaPresenter.Host}), on the main thread. Taken out of {@link MediaPresenter},
 * which reached the limit of 600 lines.
 */
public interface MediaHost {
    /** Opens the media screen, which then attaches itself. */
    void openMediaScreen();

    /** The viewer left the screen: the receiver core must end what was shown. */
    void onViewerLeft();

    /** Another app took playback, or the viewer left with Back: end media and session. */
    default void onPlaybackTaken() { onViewerLeft(); }

    /** Whether a sender session is still waiting under the media being released. */
    default boolean hasSenderSession() { return false; }

    /**
     * A photo was given up because no screen came for it. The receiver core must end
     * it, which tells its sender: as when its viewer leaves, unless a host tells the
     * two apart.
     */
    default void onPhotoUnseen() { onViewerLeft(); }

    /**
     * A video or a photo starts being shown, or on its way to the screen, or nothing
     * of the kind is left: what {@link MediaPresenter#showing} answers changed.
     */
    default void onShowing(boolean showing) {}

    /**
     * The first picture of a video, or a photo, is on the screen that is up, again on one that
     * came since; {@code device} handed it over ({@link PlaybackRequest#senderDevice}), or null.
     */
    default void onMediaSeen(String device) {}

    /**
     * The device took the screen from what is shown, which stays
     * ({@link MediaPresenter#onScreenTaken}), or gave that screen back.
     */
    default void onScreenTakenByDevice(boolean taken) {}

    /**
     * A video failed for {@code cause}: its screen is closed already, and a card says
     * why over what that screen covered. Its sender was told.
     */
    default void sayFailure(FailureCause cause) {}

    /** Something else is shown, or stopped: the card of the last failure goes. */
    default void endFailure() {}

    /**
     * Lays the card of a sound without pictures over what is in front, in place of its
     * screen: a window that takes no focus. It is told what to say, then taken away
     * ({@link SoundCard}).
     *
     * @return the card, or null when none can be laid: the app may not display over
     *         other apps, and the screen of the sound says it instead
     */
    default SoundCard laySoundCard() { return null; }

    /** An address sound takes the bubble, or gives it back to the music session. */
    default void onSoundCardShowing(boolean showing) {}

    /** Whether a card may be laid over the other apps now: {@link #laySoundCard}. */
    default boolean mayLaySoundCards() { return false; }

    /**
     * The video numbered {@code video} ({@link MediaPresenter#playing}) follows the volume its sender
     * just set on its session, or the one it set before, said again as the video starts.
     */
    default void onVideoVolume(int video) {}

    /**
     * The video of the sender over its music plays on for its sound, without a screen,
     * its viewer gone elsewhere; or it is seen again, or gives way to what replaces it
     * ({@link VideoShow#playOnUnseen}). Not told when it just ends.
     */
    default void onClipUnseen(boolean unseen) {}

    /** A new video begins, possibly following the last one on its kept screen. */
    default void onVideoStarted(boolean follows) {}

    /**
     * Where that video is, and how long it is, 0 or less when unknown: told before it
     * is heard alone, then about four times a second.
     */
    default void onUnseenProgress(long positionMs, long durationMs) {}

    /**
     * That video ended as the device goes to sleep, its sender told ({@link #onViewerLeft}):
     * the session under it is to end as well, and nothing is to wake the device.
     */
    default void onClipEndedAsleep() {}

    /** Whether Android says the device is awake right now: {@link DeviceSleep#onHeardAlone}. */
    default boolean deviceAwake() { return true; }

}
