package tv.mooncast.receiver;

/**
 * How long the receiver lives, by the kind of device it runs on.
 *
 * <p>On a television nothing ends it: it starts with the device, starts again when the app
 * was updated or when the system had to stop it, and goes on while no screen of the app is
 * shown, which is its normal condition.
 *
 * <p>On a device held in hand it lives while the app is open. Nothing starts it but the
 * home screen; it goes on for as long as a screen of the app is in front or a sender is
 * served, so that music goes on with the display off; and it ends
 * {@link #LAST_MINUTE_MS} after the moment neither was true any more: the announcement is
 * withdrawn, the receiver core closed and the service stopped, which the system does not
 * start again. Coming back to the app within that minute keeps it, and so does a sender
 * that arrives, were it gone again the moment after; the minute then runs afresh from the
 * next moment the receiver is idle.
 *
 * <p>The clock is whatever the caller counts milliseconds on, as long as it counts the
 * sleep of the device as well. Used from the main thread only.
 */
final class Lifetime {
    /** What a look found. */
    enum Step {
        /** The receiver runs, and nothing is to be looked at until something changes. */
        RUNS,
        /** The app is not in front, and a sender is served: look again later. */
        SERVES,
        /** The app is not in front and no sender is served, as of this look. */
        LAST_MINUTE,
        /** As {@link #LAST_MINUTE}, which an earlier look already found. */
        STILL_LAST_MINUTE,
        /** The last minute has passed: the receiver stops. */
        ENDS
    }

    /** How long a receiver nobody uses is kept after its app was left. */
    static final long LAST_MINUTE_MS = 60_000;
    /**
     * How long between two looks at a sender served while the app is not in front: one
     * that is only connected, without a session, leaves without anything being told.
     */
    static final long LOOK_AGAIN_MS = 5_000;

    /** Whether the last minute runs, and since when. */
    private boolean idle;
    private long idleSinceMs;
    private long lookAgainMs;

    /**
     * Whether {@code signal}, which the system gives while the app is closed, starts the
     * receiver: on a television each of them does, on a device held in hand none.
     */
    static boolean startsOn(DeviceKind kind, StartSignal signal) {
        return kind == DeviceKind.TELEVISION;
    }

    /** Whether the system is asked to start a service again that it had to stop. */
    static boolean keptBySystem(DeviceKind kind) {
        return kind == DeviceKind.TELEVISION;
    }

    /**
     * Whether the receiver ends with the app: the home screen then says so, and starts
     * the receiver again each time it comes back in front.
     */
    static boolean endsWithApp(DeviceKind kind) {
        return kind == DeviceKind.HANDHELD;
    }

    /**
     * Looks at what the receiver is for right now.
     *
     * @param inFront whether a screen of the app is in front
     * @param servesASender whether a sender is connected, in a session, or shown something
     * @param nowMs the time
     */
    Step look(DeviceKind kind, boolean inFront, boolean servesASender, long nowMs) {
        if (kind == DeviceKind.TELEVISION || inFront) {
            idle = false;
            lookAgainMs = 0;
            return Step.RUNS;
        }
        if (servesASender) {
            idle = false;
            lookAgainMs = LOOK_AGAIN_MS;
            return Step.SERVES;
        }
        boolean already = idle;
        if (!idle) {
            idle = true;
            idleSinceMs = nowMs;
        }
        lookAgainMs = Math.max(0, idleSinceMs + LAST_MINUTE_MS - nowMs);
        if (lookAgainMs == 0) return Step.ENDS;
        return already ? Step.STILL_LAST_MINUTE : Step.LAST_MINUTE;
    }

    /**
     * A sender connected since the last look. It may be gone already, and the next look
     * then finds nobody served: the last minute that ran is over all the same, and that
     * look starts another.
     */
    void onSenderCame() {
        idle = false;
    }

    /**
     * How long after the last look the next one is due; 0 when none is, because the
     * receiver runs on or because it stops.
     */
    long lookAgainMs() {
        return lookAgainMs;
    }

    /** Whether the last look found the last minute running. */
    boolean inLastMinute() {
        return idle && lookAgainMs > 0;
    }
}
