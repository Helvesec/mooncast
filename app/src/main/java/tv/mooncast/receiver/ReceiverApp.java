package tv.mooncast.receiver;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import androidx.annotation.OptIn;
import androidx.media3.common.util.Log;
import androidx.media3.common.util.UnstableApi;

/**
 * The process of the app, whatever the system started it for: the service, a screen or
 * the broadcast that starts the receiver. Process-wide screen observers are in place before
 * a screen starts; the temporary launcher placement is shared by both kinds of bubble.
 */
public final class ReceiverApp extends Application {
    /** Whether a screen of the app is in front, from the first one the system starts. */
    private final AppFront front = new AppFront();
    /** Window focus is observed before any screen can start the receiver service. */
    private final PlaybackWindows playbackWindows = new PlaybackWindows();
    /** Whether a screen of a session is in front, which a home screen built again reads. */
    private final SessionFront sessionScreens = new SessionFront();
    /** Whether the service of the card's remote, once on, brings the home screen back. */
    private final RemoteReturn remoteReturn = new RemoteReturn();

    private BubblePlacementHub bubblePlacement;

    @OptIn(markerClass = UnstableApi.class)
    @Override public void onCreate() {
        super.onCreate();
        // Media3 logs exception messages before its listener can report a filtered failure.
        Log.setLogLevel(Log.LOG_LEVEL_OFF);
        CrashJournal.install(new LogcatLog());
        registerActivityLifecycleCallbacks(playbackWindows);
        registerActivityLifecycleCallbacks(
                new FrontWatch(front, new Handler(Looper.getMainLooper())::post));
        registerActivityLifecycleCallbacks(
                new SessionScreenWatch(sessionScreens, MainActivity.class));
    }

    /** Constructed on the main thread only, when a card or the bound endpoint first needs it. */
    BubblePlacementHub bubblePlacement() {
        if (bubblePlacement == null) {
            Handler main = new Handler(Looper.getMainLooper());
            bubblePlacement = new BubblePlacementHub(new CurrentHome(this), getPackageName(),
                    new tv.mooncast.receiver.bubble.BubblePlacementRequests.Queue() {
                        @Override public void postDelayed(Runnable task, long delayMs) {
                            main.postDelayed(task, delayMs);
                        }
                        @Override public void remove(Runnable task) { main.removeCallbacks(task); }
                    }, android.os.SystemClock::uptimeMillis);
        }
        return bubblePlacement;
    }

    PlaybackWindows.Front playbackWindows() { return playbackWindows.front(); }

    AppFront front() {
        return front;
    }

    SessionFront sessionScreens() {
        return sessionScreens;
    }

    RemoteReturn remoteReturn() {
        return remoteReturn;
    }
}
