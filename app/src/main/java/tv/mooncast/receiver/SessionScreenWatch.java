package tv.mooncast.receiver;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;

/**
 * Tells a {@link SessionFront} of every screen of a session the system resumes and pauses:
 * the code, the mirror, a video or the music, every screen of the app but the home screen.
 * The screens of the system the home screen opens itself (the settings, the dialog of the
 * notifications) are not of the app and are not told of; nor is the home screen, whichever
 * of its instances the system built.
 */
final class SessionScreenWatch implements Application.ActivityLifecycleCallbacks {
    private final SessionFront front;
    private final Class<? extends Activity> home;

    SessionScreenWatch(SessionFront front, Class<? extends Activity> home) {
        this.front = front;
        this.home = home;
    }

    @Override public void onActivityResumed(Activity screen) {
        if (!home.isInstance(screen)) front.onResumed();
    }

    @Override public void onActivityPaused(Activity screen) {
        if (!home.isInstance(screen)) front.onPaused();
    }

    @Override public void onActivityCreated(Activity screen, Bundle savedState) {}

    @Override public void onActivityStarted(Activity screen) {}

    @Override public void onActivityStopped(Activity screen) {}

    @Override public void onActivitySaveInstanceState(Activity screen, Bundle state) {}

    @Override public void onActivityDestroyed(Activity screen) {}
}
