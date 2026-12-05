package tv.mooncast.receiver;

import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * Has the service follow the rule of {@link Lifetime}: looks at what the receiver is for
 * each time the app comes in front or leaves it, each time the service says that
 * something changed for a sender, each time a sender connects, and when the rule says to
 * look again; tells the service to end when the rule says so, once. The log says when the
 * last minute begins, what kept the receiver from it, and when it ends.
 *
 * <p>The processor is kept awake through the last minute. A device whose app was left
 * turns its display off and goes to sleep within seconds, and a sleeping device runs no
 * timer: the minute would end when the device next woke for long enough, hours later,
 * with the receiver announced on whatever network the device had joined by then. For the
 * same reason it is kept awake from one look to the next while the app is not in front
 * and a sender is served that keeps nothing awake itself: one that is only connected,
 * without a session, is found gone by a look, which a sleeping device would not take.
 *
 * <p>Used from one thread, the one {@link WhileInFront.Timer} runs its tasks on.
 */
final class LifetimeWatch {
    /** The service, as far as its lifetime goes. */
    interface Host {
        DeviceKind kind();

        /** Whether a sender is connected, in a session, or shown something. */
        boolean servesASender();

        /**
         * Whether what a sender is served holds locks of its own, which keep the device
         * awake: a session does, and what a sender handed over to be shown; a sender that
         * is only connected does not.
         */
        boolean servesUnderLocks();

        /** The time, on a clock that counts the sleep of the device. */
        long nowMs();

        /** Stops the service; the announcement and the receiver core go with it. */
        void stopForGood();
    }

    /** Keeps the processor awake for a time, or until it is let go. */
    interface Awake {
        void hold(long forMs);

        void letGo();
    }

    /**
     * How much longer than the last minute the processor is kept awake: what the service
     * needs to withdraw its announcement and close its receiver core once told to end.
     */
    static final long CLOSING_MS = 10_000;
    /**
     * How much longer than the wait for the next look the processor is kept awake for a
     * sender that keeps nothing awake itself: a look that comes late finds the device
     * awake all the same, and should none come, the lock falls by itself.
     */
    static final long LATE_LOOK_MS = 5_000;

    private final AppFront front;
    private final WhileInFront.Timer timer;
    private final Host host;
    private final ReceiverLog log;
    private final Awake awake;
    private final Lifetime lifetime = new Lifetime();
    private final Runnable look = this::look;
    /** The processor is kept awake at the asking of this watch, as far as it knows. */
    private boolean holds;
    /** The service was told to end, or is gone: nothing is looked at any more. */
    private boolean over;

    LifetimeWatch(AppFront front, WhileInFront.Timer timer, Host host, ReceiverLog log,
            Awake awake) {
        this.awake = awake;
        this.front = front;
        this.timer = timer;
        this.host = host;
        this.log = log;
    }

    /** The service starts: the app is watched from now on. */
    void open() {
        front.watch(look);
    }

    /** Something changed that the rule asks about, or may have. */
    void look() {
        look(false);
    }

    /**
     * A sender connected to the receiver core. One that opens no session is told of by
     * nothing else, and may be gone before anything looks: it is the coming that keeps
     * the receiver from the end of a last minute, not being found still there.
     */
    void onSenderConnected() {
        look(true);
    }

    private void look(boolean aSenderCame) {
        timer.cancel(look);
        if (over) return;
        boolean wasEnding = lifetime.inLastMinute();
        if (aSenderCame) lifetime.onSenderCame();
        Lifetime.Step step = lifetime.look(host.kind(), front.inFront(),
                host.servesASender(), host.nowMs());
        if (step == Lifetime.Step.ENDS) {
            log.info("The app was left a minute ago and no sender is served: the receiver"
                    + " stops");
            // The processor stays awake while the service closes: the lock falls by itself.
            holds = false;
            close();
            host.stopForGood();
            return;
        }
        if (step == Lifetime.Step.LAST_MINUTE) {
            String within = Lifetime.LAST_MINUTE_MS / 1000 + " s";
            // Found idle anew during a last minute: only a sender that came can do that.
            log.info(wasEnding ? "A sender came and left: the receiver stops in " + within
                    + " from now unless the app or a sender comes back"
                    : "The app is not in front and no sender is served: the receiver stops in "
                    + within + " unless one of them comes back");
        } else if (wasEnding && step == Lifetime.Step.SERVES) {
            log.info("A sender is served: the receiver stays");
        } else if (wasEnding && step == Lifetime.Step.RUNS) {
            log.info("The receiver stays: " + (front.inFront() ? "the app is back in front"
                    : "this device is a television"));
        }
        keepAwake(step);
        if (lifetime.lookAgainMs() > 0) timer.after(lifetime.lookAgainMs(), look);
    }

    /**
     * Keeps the processor awake up to the next look wherever nothing else does: through a
     * last minute that begins, and from look to look for a sender without locks of its
     * own. Lets it go when the receiver runs on, or serves a sender that has them.
     */
    private void keepAwake(Lifetime.Step step) {
        if (step == Lifetime.Step.LAST_MINUTE) {
            hold(Lifetime.LAST_MINUTE_MS + CLOSING_MS);
        } else if (step == Lifetime.Step.SERVES && !host.servesUnderLocks()) {
            hold(Lifetime.LOOK_AGAIN_MS + LATE_LOOK_MS);
        } else if (step != Lifetime.Step.STILL_LAST_MINUTE) {
            letGo();
        }
    }

    private void hold(long forMs) {
        holds = true;
        awake.hold(forMs);
    }

    private void letGo() {
        if (!holds) return;
        holds = false;
        awake.letGo();
    }

    /** The service goes away. */
    void close() {
        letGo();
        over = true;
        timer.cancel(look);
        front.stopWatching(look);
    }
}
