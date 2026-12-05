package tv.mooncast.receiver;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import java.util.concurrent.Executor;

/**
 * Tells an {@link AppFront} of every screen of the app the system starts and stops.
 *
 * <p>A screen the system stops to build it again, because the display turned or changed
 * its size, is told apart from one that was left. The system starts the one that replaces
 * it in the same turn of the main thread; what is handed to {@code later} runs after that
 * turn, and is when the screen that was taken down stops counting.
 */
final class FrontWatch implements Application.ActivityLifecycleCallbacks {
    private final AppFront front;
    private final Executor later;

    /** @param later runs a task on the main thread, once what that thread is at is done */
    FrontWatch(AppFront front, Executor later) {
        this.front = front;
        this.later = later;
    }

    @Override public void onActivityStarted(Activity screen) {
        front.onStarted();
    }

    @Override public void onActivityStopped(Activity screen) {
        if (screen.isChangingConfigurations()) {
            front.onStoppedToBeRebuilt();
            later.execute(front::onRebuilt);
        } else {
            front.onStopped();
        }
    }

    @Override public void onActivityCreated(Activity screen, Bundle savedState) {}

    @Override public void onActivityResumed(Activity screen) {}

    @Override public void onActivityPaused(Activity screen) {}

    @Override public void onActivitySaveInstanceState(Activity screen, Bundle state) {}

    @Override public void onActivityDestroyed(Activity screen) {}
}
