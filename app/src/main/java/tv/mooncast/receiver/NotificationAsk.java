package tv.mooncast.receiver;

/**
 * Whether the home screen asks the viewer to let the app show notifications. The receiver
 * runs under a notification that says what it is at, and tells by another of a screen that
 * could not be shown; from Android 13 the system shows none of an app its user has not
 * allowed to: the receiver runs all the same, with nothing to tell that it does.
 *
 * <p>The viewer is asked by a card of the home screen first (design, state 40), whose
 * "Continuer" opens the dialog of the system. A refusal in that dialog stops nothing and is
 * not asked about again. Nothing is kept by the app to know it; the system says of a
 * permission whether its user refused it, for as long as the app may still ask. A viewer
 * who answered the card "Plus tard", or left the dialog without answering, refused nothing,
 * and is asked when the app is next opened. A screen the system builds again keeps what it
 * was at: the app was not opened.
 */
final class NotificationAsk {
    /** Android 13, the first whose user is asked; before it the permission does not exist. */
    static final int FIRST_ASKED_SDK = 33;
    /** Kept as a string so this class remains loadable on systems from before Android 13. */
    static final String PERMISSION = "android.permission.POST_NOTIFICATIONS";

    private NotificationAsk() {}

    /**
     * @param sdk the version of the system, as its API level
     * @param granted whether the app may show notifications
     * @param refused whether the system says that the viewer refused it
     */
    static boolean asks(int sdk, boolean granted, boolean refused) {
        return sdk >= FIRST_ASKED_SDK && !granted && !refused;
    }

    /** What the log says of the answer {@code granted}, null when the dialog gave none. */
    static String answer(Boolean granted) {
        if (granted == null) return "The viewer left the question of notifications unanswered";
        return granted ? "The viewer allowed notifications: the receiver shows its own"
                : "The viewer refused notifications: the receiver runs without showing one,"
                + " and does not ask again";
    }
}
