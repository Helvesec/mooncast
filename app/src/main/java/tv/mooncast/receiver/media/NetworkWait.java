package tv.mooncast.receiver.media;

/**
 * The wait for the network of one video played from its address: which failure of its
 * player is waited out instead of ending the video, and for how long.
 *
 * <p>The rule. A failure is waited out when the video was loaded and the failure is one of
 * its network ({@link FailureCause#UNREACHABLE}): its server is not reached, answers too
 * late or not at all, or says that it cannot answer now. The wait lasts
 * {@link #LASTS_MS}, counted from the moment the video ran out of data: that is when its
 * picture stopped and its sender began to read "loading", and a player asks again by
 * itself for a while before it reports a failure. Measured on the bench with media3:
 * no time at all for a file whose server refuses the connection, 18 s for a stream in
 * pieces. The player is told to load again, from where the video stands,
 * {@link #ASKS_AGAIN_AFTER_MS} after each failure, and a failure that comes once the wait
 * has run out ends the video as any failure did before. The wait is over the moment the
 * player has data again, and the next loss has a wait of its own.
 *
 * <p>Nothing else is waited out. A video that was never loaded has the time it is given
 * to load ({@link LoadLimits}) and the look of its relay. A format this device does not
 * read, a server that refuses or has nothing at the address, a certificate that is
 * refused and protected content are no better a minute later: the sender is told at
 * once, and takes its video back.
 *
 * <p>Why a minute: a router that restarts and a Wi-Fi that changes its channel are back
 * within it, and a viewer who looks at a still picture for longer has already taken the
 * remote. It is a minute of still picture whatever the player, which is why it counts
 * from there. Why two seconds: media3 asks four times by itself before it reports a
 * failure, about three seconds for a server that refuses the connection at once, so the
 * source is asked every five seconds or so while it is away, and the video goes on
 * within that of its coming back.
 *
 * <p>It is given the time, and knows nothing of the player: the rule is tested without
 * one. Not thread-safe: called on the one thread the player reports on.
 */
final class NetworkWait {
    /** How long the network is waited for, from the moment the video ran out of data. */
    static final long LASTS_MS = 60_000;
    /** How long after a failure the player is told to load again. */
    static final long ASKS_AGAIN_AFTER_MS = 2_000;

    /** Where the wait is counted from; less than 0 when nothing is waited for. */
    private long sinceMs = -1;

    /**
     * The player gave the video up.
     *
     * @param loaded the video was loaded before that
     * @param stoppedAtMs since when the video has been without data, which is where a
     *        wait that begins with this failure is counted from; {@code nowMs} for a
     *        player that was not waiting for data when it gave up
     * @return true when the failure is waited out: the video is kept, and its player is
     *         to load again after {@link #ASKS_AGAIN_AFTER_MS}. False when the video is
     *         given up for it.
     */
    boolean holds(FailureCause cause, boolean loaded, long nowMs, long stoppedAtMs) {
        if (!waitedFor(cause, loaded)) return false;
        if (sinceMs < 0) sinceMs = Math.min(nowMs, stoppedAtMs);
        return nowMs - sinceMs < LASTS_MS;
    }

    /** True for the failures that are waited out while a wait lasts: see the rule above. */
    static boolean waitedFor(FailureCause cause, boolean loaded) {
        return loaded && cause == FailureCause.UNREACHABLE;
    }

    /** True from the first failure that is waited out until {@link #over}. */
    boolean underway() { return sinceMs >= 0; }

    /** For how long the wait has lasted, the time it is counted from; 0 without one. */
    long lastedMs(long nowMs) { return sinceMs < 0 ? 0 : nowMs - sinceMs; }

    /** How long is left of the wait; 0 when it has run out, or when nothing is waited for. */
    long leftMs(long nowMs) {
        return sinceMs < 0 ? 0 : Math.max(0, sinceMs + LASTS_MS - nowMs);
    }

    /** The player has data again, or the video is over: nothing is waited for any more. */
    void over() { sinceMs = -1; }
}
