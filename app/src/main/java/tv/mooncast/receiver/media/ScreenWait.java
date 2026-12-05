package tv.mooncast.receiver.media;

/**
 * The wait of what a sender handed over for a screen that is not up, and its limit. The
 * system drops the request to open a screen from the background without a word when the app
 * may not display over others: what was handed over then counts as shown for as long as
 * nothing ends it, with nobody to see it.
 *
 * <p>The wait runs from the first thing that found no screen. What follows it shares that
 * wait instead of starting another: a slide every few seconds would otherwise keep going a
 * show nobody sees.
 *
 * <p>Used from the main thread only.
 */
final class ScreenWait {
    private final MainThread main;
    private final long limitMs;
    private final Runnable expired;
    private final Runnable due = this::onDue;
    private boolean waiting;

    /** @param expired run on the main thread when a wait lasted {@code limitMs} */
    ScreenWait(MainThread main, long limitMs, Runnable expired) {
        this.main = main;
        this.limitMs = limitMs;
        this.expired = expired;
    }

    /** Something found no screen up: it waits for one, from now unless a wait already runs. */
    void begin() {
        if (waiting) return;
        waiting = true;
        main.postDelayed(due, limitMs);
    }

    /** The screen came, or nothing waits for one any more. */
    void end() {
        if (!waiting) return;
        waiting = false;
        main.removeCallbacks(due);
    }

    private void onDue() {
        waiting = false;
        expired.run();
    }
}
