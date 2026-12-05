package tv.mooncast.receiver.protocol;

import java.util.Date;

/**
 * Dates as property lists count them: seconds, with a fraction, from the first instant of
 * 2001 in UTC. Both plist forms share this one conversion so that they agree to the
 * millisecond, which is all a {@link Date} holds.
 */
final class PlistDates {
    /** Seconds from the Unix epoch to 2001-01-01T00:00:00Z. */
    private static final long REFERENCE_UNIX_SECONDS = 978_307_200L;
    /** Largest magnitude whose milliseconds still fit a {@code long} with room to spare. */
    private static final double MAX_SECONDS = 1e15;

    private PlistDates() {}

    static Date fromReferenceSeconds(double seconds) throws BplistException {
        if (!(Math.abs(seconds) <= MAX_SECONDS)) {
            throw new BplistException(BplistException.Reason.MALFORMED, "Date out of range");
        }
        return new Date(Math.round((seconds + REFERENCE_UNIX_SECONDS) * 1000.0));
    }

    static double toReferenceSeconds(Date date) {
        return date.getTime() / 1000.0 - REFERENCE_UNIX_SECONDS;
    }
}
