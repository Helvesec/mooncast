package tv.mooncast.receiver;

/**
 * Looks again at something, every second, for as long as a screen is in front. The home
 * screen says whether the app may display over other apps, and that permission can be given
 * from outside the television, by the very command the screen shows: nothing then brings the
 * screen back in front, which is the only moment it would otherwise read the permission
 * again, and it would go on saying that the permission is missing.
 *
 * <p>Used from one thread, the one {@link Timer} runs its tasks on.
 */
final class WhileInFront {
    /** Runs a task later, on the thread this is used from. */
    interface Timer {
        void after(long delayMs, Runnable task);

        void cancel(Runnable task);
    }

    /** How long between two looks. */
    static final long PERIOD_MS = 1_000;

    private final Timer timer;
    private final Runnable look;
    private final Runnable again = this::lookAgain;
    private boolean inFront;

    /** @param look what reads the thing again and shows it */
    WhileInFront(Timer timer, Runnable look) {
        this.timer = timer;
        this.look = look;
    }

    /** The screen came in front: looks at once, then every {@link #PERIOD_MS}. */
    void inFront() {
        timer.cancel(again);
        inFront = true;
        look.run();
        timer.after(PERIOD_MS, again);
    }

    /** The screen is no longer in front: nothing is looked at until it is again. */
    void gone() {
        inFront = false;
        timer.cancel(again);
    }

    private void lookAgain() {
        if (!inFront) return;
        look.run();
        timer.after(PERIOD_MS, again);
    }
}
