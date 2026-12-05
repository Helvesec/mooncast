package tv.mooncast.receiver.music;

/** The screen, while it is up; or the card, while it is laid. */
public interface MusicScreen {
    /** What is shown changed: the track, its cover, the sender, the silence. */
    void onTrackChanged();

    /** The screen has nothing to show any more and closes; the card is taken away. */
    void onMusicEnded();

    /**
     * Another card of the app is up over the screen, the pairing code or the words of a
     * failure, or none is any more: the screen keeps its presentation current under the
     * covering card. Told when it changes, and to a screen that attaches under such a card.
     * The card laid over the other apps is lifted instead, and never told.
     */
    default void onOtherCard(boolean up) {}

    /** A leave hint survives Android rebuilding this screen behind a covering window. */
    default void onPendingLeaveHint() {}

    /**
     * Nothing covers the screen, not even a card of the app through which it is still
     * seen, as opposed to under one: resumed, for a screen of Android.
     */
    default boolean uncovered() { return false; }
}
