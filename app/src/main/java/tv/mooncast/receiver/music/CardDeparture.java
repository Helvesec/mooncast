package tv.mooncast.receiver.music;

/**
 * Whether the viewer, leaving for elsewhere a card of the app, the code or the words of a
 * failure, left the screen of the music with it, for {@link NowPlaying#onCardLeftForElsewhere}.
 *
 * <p>A screen of the music under the card hears nothing of it: the viewer left it with the
 * card, and it goes, its card coming once the other card is gone. It stayed hidden, and the
 * music had neither screen nor card to the end of the session. A screen of
 * the music that came in front of the card was not left: Android opens it as the move of a
 * viewer, so the card it covers hears that its viewer went elsewhere. Taken for left, it
 * closed at once, and the music went to its card over the launcher for the rest of the
 * session.
 *
 * <p>Knows nothing of Android.
 */
final class CardDeparture {
    private CardDeparture() {}

    /**
     * @param screenUp a screen of the music is up, attached
     * @param screenUncovered nothing covers that screen, as opposed to under the card
     */
    static boolean leftTheScreen(boolean screenUp, boolean screenUncovered) {
        return screenUp && !screenUncovered;
    }
}
