package tv.mooncast.receiver.media;

/** What follows a video that ended or failed by itself: told by its {@link VideoShow}. */
interface VideoStage {
    /**
     * The video is over and its player released; {@code failure} says why, or null.
     *
     * @param unseen it followed on the screen kept for it, and drew no picture there
     * @param drawn the player drew a picture before ending
     */
    void onVideoOver(FailureCause failure, boolean unseen, boolean drawn);
}
