package tv.mooncast.receiver.media;

/**
 * Where a sound without pictures handed over by its address shows: in its card, laid over
 * what is in front, or on its own screen, the scene of MoonCast with the card in its middle
 * (the full-screen card rule of 17 November). The card needs the permission to display over
 * other apps; and it is never laid over the home screen of the app, whose words it would
 * cover, nor over the screen of the music, the other scene of MoonCast with a card in its
 * middle: it lay on that card. A telephone, where the receiver lives only while the app is
 * open, has its home screen in front, and so the screen uses the app scene. Without the
 * permission and with the app behind, the screen is asked for all the same: Android may
 * refuse it, and the sound is then given up as a video is, its sender told.
 *
 * <p>Knows nothing of Android.
 */
public enum SoundPlace {
    CARD, SCREEN;

    /**
     * @param mayLayCards the app may display over other apps
     * @param appHomeInFront the home screen of the app is in front
     * @param musicInFront the screen of the music of a session is in front
     */
    public static SoundPlace of(boolean mayLayCards, boolean appHomeInFront,
            boolean musicInFront) {
        return mayLayCards && !appHomeInFront && !musicInFront ? CARD : SCREEN;
    }
}
