package tv.mooncast.receiver.card;

/** One visible cover change owes one turn; newer pixels join a turn already in progress. */
public final class MusicCoverTurn<T> {
    public static final long TURN_MS = 1_100;
    public static final long CHROME_MS = 400;
    private T previous;
    private long began;
    private boolean started;
    private boolean ownsImage;
    private boolean seen;
    private boolean startsWithContent;

    /** Observe a real shown picture, including an empty glass, never an unprepared view. */
    public boolean shown(T cover, long now, boolean animate) {
        return shown(cover, now, animate, false);
    }

    /** Returns true only for a new turn, whose previous capsule must be retired. */
    public boolean shown(T cover, long now, boolean animate, boolean withContent) {
        if (!animate) { started = false; ownsImage = false; }
        if (!seen) {
            seen = true;
            previous = cover;
            return false;
        }
        if (cover == null) { ownsImage = false; return false; }
        if (cover == previous) return false;
        previous = cover;
        ownsImage = animate;
        if (animate && !turning(now)) {
            began = now;
            started = true;
            startsWithContent = withContent;
            return true;
        }
        return false;
    }

    public float angle(long now, boolean animate) {
        if (!animate || !turning(now)) return 0;
        return 360 * MusicCoverTurnCurve.at(Math.max(0, now - began) / (float) TURN_MS);
    }

    public float chrome(long now, boolean animate) {
        if (!animate || !started) return 1;
        return CardCurve.FAST_OUT_SLOW_IN.at((now - began - TURN_MS) / (float) CHROME_MS);
    }

    public boolean moving(long now, boolean animate) {
        return animate && started && now - began < TURN_MS + CHROME_MS;
    }

    /** A joined image keeps the first arrival's opacity instead of fading back from zero. */
    public float reveal(long now) {
        return started && !startsWithContent
                ? CardCurve.FAST_OUT_SLOW_IN.at((now - began) / (float) TURN_MS) : 1;
    }

    public boolean owns(T cover) { return ownsImage && cover == previous; }

    /** Hidden time follows the content's suspended presentation clock. */
    public void delay(long hiddenMillis) {
        if (started) began += Math.max(0, hiddenMillis);
    }

    public void clear() {
        previous = null;
        started = false;
        ownsImage = false;
        seen = false;
        startsWithContent = false;
    }

    public boolean turning(long now) { return started && now - began < TURN_MS; }
}
