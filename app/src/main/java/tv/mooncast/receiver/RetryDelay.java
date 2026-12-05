package tv.mooncast.receiver;

/**
 * How long to wait before trying again what just failed: 2 s after the first failure, twice
 * as long after each one that follows, and never more than a minute. A failure that passes
 * is over within seconds; one that lasts must not keep the device busy.
 */
final class RetryDelay {
    static final long FIRST_MS = 2_000;
    static final long LONGEST_MS = 60_000;

    private RetryDelay() {}

    /** @param failures how many times in a row it has failed, 1 for the first */
    static long afterFailures(int failures) {
        if (failures <= 1) return FIRST_MS;
        // 2 s doubled five times is already over the longest wait.
        if (failures > 6) return LONGEST_MS;
        return Math.min(LONGEST_MS, FIRST_MS << (failures - 1));
    }
}
