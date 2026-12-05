package tv.mooncast.receiver.media;

import tv.mooncast.receiver.airplay.PlaybackStatus;

/**
 * Whether the screen of a video played from its address keeps its device from sleeping
 * and from starting its screen saver.
 *
 * <p>The rule. It does for as long as the video loads, waits for data or plays, and for
 * the first {@link #PAUSED_MS} of a pause. A video left paused for longer than that is
 * one its viewer walked away from: the screen then leaves the device to its own rules,
 * and the television dims, shows its screen saver or sleeps when its settings say so,
 * instead of holding one still picture lit for the night. The video itself stays as it
 * is, paused for its sender, until its sender, its viewer or the device ends it. The
 * moment it goes on, loads or waits again, the screen keeps the device awake as before.
 * A move asked for during the pause, by its sender or its viewer, shows that someone is
 * there: the five minutes start anew.
 *
 * <p>Why five minutes: longer than a pause to answer the door or the telephone, during
 * which a screen that went dark would be a fault, and no longer than the shortest time
 * after which a television starts its screen saver by itself.
 *
 * <p>It is given the time, so the rule is tested without a screen. Not thread-safe:
 * called on the one thread the player reports on.
 */
public final class Wakefulness {
    /** How long a paused video keeps its device awake. */
    public static final long PAUSED_MS = 5 * 60_000;
    /** What a trial that asks for no time of its own passes: the rule holds. */
    public static final long BY_RULE = -1;

    private final long pausedMs;
    /** Since when the video is paused and nobody moved it; less than 0 when it is not. */
    private long pausedSinceMs = -1;
    /** A move was asked for since the last look: see {@link #moved}. */
    private boolean moved;

    public Wakefulness() {
        this(BY_RULE);
    }

    /**
     * @param trialMs how long a paused video keeps its device awake in a trial that
     *        cannot wait five minutes; less than 0, {@link #BY_RULE}, for the rule
     */
    public Wakefulness(long trialMs) {
        pausedMs = trialMs < 0 ? PAUSED_MS : trialMs;
    }

    /** The video was told to move to another place. */
    public void moved() { moved = true; }

    /**
     * True when the screen keeps the device awake now.
     *
     * @param status what the video does, as its sender is told
     */
    public boolean at(long nowMs, PlaybackStatus status) {
        if (status != PlaybackStatus.PAUSED) {
            pausedSinceMs = -1;
        } else if (pausedSinceMs < 0 || moved) {
            pausedSinceMs = nowMs;
        }
        moved = false;
        return pausedSinceMs < 0 || nowMs - pausedSinceMs < pausedMs;
    }
}
