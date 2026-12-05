package tv.mooncast.receiver.music;

/** A sender's video or photo keeps the music underneath it until its screen is returned. */
public interface MusicScreenHolder {
    /**
     * True while the picture holds the screen. Its failure card holds nothing: the picture's
     * own screen has already closed, so the music may return underneath that card.
     */
    boolean holdsScreen();

    /** Whether the covering app may bring back music whose stream has already closed. */
    default boolean returnsClosedMusic() { return true; }

    /** The video's absolute return deadline; null for a photo or before the video ends. */
    default ScreenReturnWindow returnWindow() { return null; }

    /** A music app's video ended naturally; its seen screen may wait for the next song. */
    default boolean awaitsSong() { return false; }
}
