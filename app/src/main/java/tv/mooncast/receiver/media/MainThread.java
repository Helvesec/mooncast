package tv.mooncast.receiver.media;

/**
 * The main thread, as the player of a video and its presenter use it: to run something
 * there, now or later, and to tell the time. The app gives the thread of its screens; a
 * test gives one it runs by hand, which is how what the presenter does with the player of
 * the platform is tested without a device.
 */
public interface MainThread {
    void post(Runnable task);

    void postDelayed(Runnable task, long delayMs);

    /** Drops every run of {@code task} that still waits. */
    void removeCallbacks(Runnable task);

    /** Milliseconds on a clock that never goes back. */
    long nowMs();
}
