package tv.mooncast.receiver.media;

/**
 * Where a video played from its address starts. A sender says it in two ways: in seconds, and
 * as a share of the duration. Safari sends both in the same request (measured: 14.47 s and
 * 0.6029 of a 24 s video); older senders send the share alone.
 *
 * <p>The seconds win when they are given: they need no duration, which a player only knows
 * once it has loaded the video, and they are exact where the share was rounded to a float.
 */
public final class StartPosition {
    private StartPosition() {}

    /**
     * The position to start at, in milliseconds from the beginning of the video.
     *
     * @param startSeconds the seconds the sender gave, or NaN when it gave none
     * @param startFraction the share of the duration it gave, from 0 to 1
     * @param durationMs the duration the player found, or 0 or less when it knows none, as for
     *        a live stream: a share then means nothing and the video starts where it is
     */
    public static long millis(double startSeconds, double startFraction, long durationMs) {
        double millis;
        if (startSeconds >= 0 && startSeconds <= Double.MAX_VALUE) {
            millis = startSeconds * 1000;
        } else if (startFraction > 0 && startFraction <= 1 && durationMs > 0) {
            millis = startFraction * durationMs;
        } else {
            return 0;
        }
        // Past the end the player would report the end at once, or refuse to move at all.
        if (durationMs > 0 && millis > durationMs) return durationMs;
        return Math.round(Math.min(millis, Long.MAX_VALUE / 2));
    }
}
