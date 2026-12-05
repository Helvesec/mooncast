package tv.mooncast.receiver;

/**
 * Whether the receiver is announced afresh when the device wakes up. A device that slept may
 * have left the network for the time of its sleep without the system reporting a change, and
 * senders that looked for the receiver meanwhile stopped showing it: they find it again at
 * once when its records are withdrawn and announced, instead of when they next ask.
 *
 * <p>Announcing afresh withdraws the records for a moment, so it is done once for a wake,
 * and not at all for a wake that finds a sender served: that sender found the receiver, and
 * it is often the one whose screen woke the device. A device that wakes without a network
 * has nothing to announce on, and one whose network came back with the wake was announced
 * for that already ({@link RepublishGate}); neither is announced a second time here.
 *
 * <p>Used from the main thread only.
 */
final class WakeGate {
    /** An announcement this recent is the one the wake would have made. */
    static final long FRESH_MS = 10_000;

    /** The display went off and has not come back on since. */
    private boolean asleep;
    private boolean everAnnounced;
    private long announcedAtMs;

    /**
     * The display starts being watched, and is on or off at that moment. A receiver the
     * system started while the device slept never hears that sleep begin: it begins here,
     * and the wake that follows is one.
     */
    void onWatched(boolean displayOn) {
        asleep = !displayOn;
    }

    /** The display of the device went off. */
    void onSleep() {
        asleep = true;
    }

    /** The records were asked to be announced, for whatever reason, at {@code nowMs}. */
    void onAnnounced(long nowMs) {
        everAnnounced = true;
        announcedAtMs = nowMs;
    }

    /**
     * The display of the device came on.
     *
     * @param nowMs the time, on the clock {@link #onAnnounced} is told with
     * @param connected whether the device has a network
     * @param servesASender whether a sender is connected, in a session, or shown something
     * @return true when the records are to be withdrawn and announced again
     */
    boolean onWake(long nowMs, boolean connected, boolean servesASender) {
        // The system says "on" once for a wake; said again without a sleep, it is none.
        if (!asleep) return false;
        asleep = false;
        if (!connected || servesASender) return false;
        return !everAnnounced || nowMs - announcedAtMs >= FRESH_MS;
    }
}
