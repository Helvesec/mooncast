package tv.mooncast.receiver;

import android.app.Activity;

/**
 * Back on a screen of a session: the music, a video or a photo, the mirrored screen. It leaves
 * MoonCast for good, where Home leaves the music in its card: what plays stops, the session of
 * its sender ends, and what was in front before MoonCast comes back. No launcher is asked for
 * ({@link AppHomeTask}).
 *
 * <p>The home screen of the app closes first. It lies under, in a task of its own, and the
 * screens of the session close as it ends: Android would bring it in front meanwhile.
 */
final class SessionExit {
    private SessionExit() {}

    static void withBack(Activity screen, ReceiverService service) {
        boolean homeClosed = AppHomeTask.close(screen);
        new LogcatLog().info("Back on a screen of a session: MoonCast is left, what plays ends"
                + (homeClosed ? ", the home screen of the app closed" : ""));
        service.onLeftWithBack();
        if (!screen.isFinishing()) screen.finish();
    }
}
