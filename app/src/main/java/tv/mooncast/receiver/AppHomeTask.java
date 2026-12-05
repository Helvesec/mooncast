package tv.mooncast.receiver;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;

/**
 * The home screen of the app, in a task of its own. Back on a screen of a session closes it
 * before the session ends, whether it lies under that screen or not ({@link SessionExit}), and
 * what was in front before MoonCast comes back. No launcher is asked for: on a
 * Philips television, where no app of the home screen is chosen, Android answered each
 * MAIN/HOME with its screen to choose one (20 November 2026).
 */
final class AppHomeTask {
    private AppHomeTask() {}

    /** Closes the home screen of the app, with its task; false when it is not open. */
    static boolean close(Context context) {
        for (ActivityManager.AppTask task
                : context.getSystemService(ActivityManager.class).getAppTasks()) {
            ComponentName base;
            try {
                base = task.getTaskInfo().baseActivity;
            } catch (IllegalArgumentException gone) {
                continue;
            }
            if (base != null && MainActivity.class.getName().equals(base.getClassName())) {
                task.finishAndRemoveTask();
                return true;
            }
        }
        return false;
    }
}
