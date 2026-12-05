package tv.mooncast.receiver.music;

/**
 * Whether the music of a session, due in its card, comes on its screen instead, over the
 * home screen of the app: that screen is in front, where no card is laid. The card alone
 * was asked for there, and the music played with nothing to show it, when the home screen
 * came in front by another way than Back: opened between two sounds, or under the video of
 * the sender, or brought over the screen of the music by a touch on the notification of
 * the service. Nothing covers the session
 * either: the video or the photo of its sender keeps the screen until it gives it back.
 * And whether it comes as the viewer opens the app ({@link #screenAsOpened}).
 *
 * <p>A viewer who left the screen of the music has neither that screen up nor one on its
 * way: {@link NowPlaying} lets go of the one and asks for the other only as it forgets
 * that the viewer left. Knows nothing of Android.
 */
final class OverHome {
    private OverHome() {}

    /**
     * @param left the viewer left the screen of the music in this session
     * @param homeInFront the home screen of the app is in front
     * @param lent the screen of the session is lent to the video or the photo of its sender
     * @param mediaHoldsScreen a video or a photo holds the screen
     */
    static boolean screenInsteadOfCard(boolean left, boolean homeInFront, boolean lent,
            boolean mediaHoldsScreen) {
        return left && homeInFront && !lent && !mediaHoldsScreen;
    }

    /**
     * Whether the screen of the music comes in front as the viewer opens the app, from the
     * launcher or its notification. It does while the session plays or keeps an identified
     * paused track in its card, or with nothing on screen for want of the permission. So does
     * the screen that was asked for and never came: Android may prevent a background request
     * without that permission, but the app in front may bring it. An already attached screen
     * is brought in front again, so the app's home card does not cover its large music card.
     * Nothing else may hold the screen.
     *
     * <p>The app's home screen suppresses the music card until it is left again
     * ({@link NowPlaying#onHomeLeft}), and a silence only the card said is heard again.
     * Opened under the sender's video, the app is left no longer: music follows that video.
     *
     * @param wanted the session plays music or keeps an identified paused track, without pictures
     * @param lent the screen of the session is lent to the video or the photo of its sender
     * @param mediaHoldsScreen a video or a photo holds the screen
     * @param left the viewer left the screen of the music in this session
     * @param asked the screen was asked for, and has not attached yet
     * @param up the screen is up
     * @return true when the home screen gives way to the music
     */
    static boolean screenAsOpened(boolean wanted, boolean lent, boolean mediaHoldsScreen,
            boolean left, boolean asked, boolean up) {
        return wanted && !lent && !mediaHoldsScreen && (left || asked || up);
    }
}
