package tv.mooncast.receiver.playback;

/**
 * Decides what to do with the oldest decoded picture that has not been shown yet. Every
 * compressed picture is decoded; this is the only place where one may be left out, and only
 * after decoding, so the pictures that follow still decode correctly.
 */
public final class VideoReleasePolicy {
    public enum Action {
        /** Too early: keep the picture and ask again at {@link Decision#timeNs}. */
        WAIT,
        /** Hand the picture to the display, to be shown at {@link Decision#timeNs}. */
        RENDER,
        /** Its time has passed and a newer picture is ready: release it without showing it. */
        SKIP
    }

    public static final class Decision {
        public final Action action;
        /** A {@link System#nanoTime()} value; its meaning depends on {@link #action}. */
        public final long timeNs;

        private Decision(Action action, long timeNs) {
            this.action = action;
            this.timeNs = timeNs;
        }
    }

    private final long leadNs;
    private final long lateToleranceNs;

    /**
     * @param leadNs how long before its deadline a picture is handed to the display, which
     *        needs about two refresh periods to schedule it
     * @param lateToleranceNs how far past its deadline a picture still counts as on time; below
     *        one refresh period it reaches the screen at the same refresh anyway
     */
    public VideoReleasePolicy(long leadNs, long lateToleranceNs) {
        if (leadNs < 0 || lateToleranceNs < 0) {
            throw new IllegalArgumentException("Lead and tolerance cannot be negative");
        }
        this.leadNs = leadNs;
        this.lateToleranceNs = lateToleranceNs;
    }

    /** How long before its deadline a picture is handed to the display. */
    public long leadNs() { return leadNs; }

    /**
     * @param nowNs the current {@link System#nanoTime()}
     * @param deadlineNs when the picture is due, computed now: the sender clock may have been
     *        corrected since the picture arrived
     * @param newerDecoded whether a picture that follows this one is already decoded
     */
    public Decision decide(long nowNs, long deadlineNs, boolean newerDecoded) {
        long untilDeadlineNs = deadlineNs - nowNs;
        if (untilDeadlineNs > leadNs) return new Decision(Action.WAIT, deadlineNs - leadNs);
        if (untilDeadlineNs >= 0) return new Decision(Action.RENDER, deadlineNs);
        if (-untilDeadlineNs > lateToleranceNs && newerDecoded) {
            return new Decision(Action.SKIP, nowNs);
        }
        return new Decision(Action.RENDER, nowNs);
    }
}
