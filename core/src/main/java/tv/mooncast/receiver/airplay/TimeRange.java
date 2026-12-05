package tv.mooncast.receiver.airplay;

/** A stretch of a video, in seconds: what is loaded, or what can be reached by seeking. */
public final class TimeRange {
    public final double startSeconds;
    public final double durationSeconds;

    public TimeRange(double startSeconds, double durationSeconds) {
        this.startSeconds = startSeconds;
        this.durationSeconds = durationSeconds;
    }

    @Override public boolean equals(Object other) {
        return other instanceof TimeRange
                && ((TimeRange) other).startSeconds == startSeconds
                && ((TimeRange) other).durationSeconds == durationSeconds;
    }

    @Override public int hashCode() {
        return Double.hashCode(startSeconds) * 31 + Double.hashCode(durationSeconds);
    }

    @Override public String toString() {
        return "[" + startSeconds + " +" + durationSeconds + "]";
    }
}
