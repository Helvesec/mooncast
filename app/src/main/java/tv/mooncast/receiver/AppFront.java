package tv.mooncast.receiver;

/**
 * Whether the app is in front: at least one of its screens is shown, the home screen or
 * one a sender brought up. A screen counts from the moment the system starts it to the
 * moment it stops it, so one that is only covered by a dialog of the system still counts,
 * and one that is left, or whose display went off, no longer does.
 *
 * <p>The system starts the screen that comes before it stops the one that goes: passing
 * from one screen of the app to another never reads as the app being left. A screen the
 * system takes down to build it again, because the display turned or changed its size, is
 * stopped before the one that replaces it is started; it goes on counting until the
 * system has had its time to start that one, so that the app is not said to have been
 * left, and to be back an instant later, when nobody left it.
 *
 * <p>Used from the main thread only.
 */
final class AppFront {
    /** The screens started and not stopped. */
    private int shown;
    /** The screens stopped to be built again that still count: see {@link #onRebuilt}. */
    private int rebuilding;
    /** Told when the app comes in front and when it no longer is. */
    private Runnable watcher;

    /** A screen of the app was started. */
    void onStarted() {
        boolean was = inFront();
        shown++;
        if (!was) tell();
    }

    /** A screen of the app was stopped: it was left, or its display went off. */
    void onStopped() {
        if (shown == 0) return;
        shown--;
        if (!inFront()) tell();
    }

    /**
     * A screen of the app was stopped for the system to build it again at once. It counts
     * until {@link #onRebuilt}, which whoever tells this owes once for each such stop.
     */
    void onStoppedToBeRebuilt() {
        if (shown == 0) return;
        shown--;
        rebuilding++;
    }

    /**
     * The system has had its time to start the screen that replaces one it took down:
     * that one counts for itself by now, and if it was never started the app was left.
     */
    void onRebuilt() {
        if (rebuilding == 0) return;
        rebuilding--;
        if (!inFront()) tell();
    }

    boolean inFront() {
        return shown + rebuilding > 0;
    }

    /** Sets the one watcher, which is told of every change from then on. */
    void watch(Runnable changed) {
        watcher = changed;
    }

    void stopWatching(Runnable changed) {
        if (watcher == changed) watcher = null;
    }

    private void tell() {
        if (watcher != null) watcher.run();
    }
}
