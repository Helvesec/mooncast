package tv.mooncast.receiver;

import java.util.ArrayList;
import java.util.List;

/**
 * Whether a screen of a session (the code, the mirror, a video, the music, the card of a
 * failure: any screen of the app but its home screen) is in front: in the process of the
 * app, not in a screen, so that a home screen the system builds again while one of them is
 * in front knows it from its first line (see {@link HomeCover}). The screens of sessions
 * turn and change their size by themselves; the system builds the home screen under them
 * again, and that one would otherwise never hear of the screen already in front of it.
 *
 * <p>A screen counts from the moment it is resumed to the moment it is paused: once it is
 * paused, the screen under it can be resumed. Used from the main thread only.
 */
final class SessionFront {
    /** The screens of sessions resumed and not paused. */
    private int resumed;
    /** Told each time a screen of a session comes in front. */
    private final List<Runnable> watchers = new ArrayList<>();

    /** A screen of a session was resumed. */
    void onResumed() {
        resumed++;
        for (Runnable watcher : new ArrayList<>(watchers)) watcher.run();
    }

    /** A screen of a session was paused. */
    void onPaused() {
        if (resumed > 0) resumed--;
    }

    boolean inFront() {
        return resumed > 0;
    }

    /** {@code covered} is told each time a screen of a session comes in front, from now on. */
    void watch(Runnable covered) {
        watchers.add(covered);
    }

    void stopWatching(Runnable covered) {
        watchers.remove(covered);
    }
}
