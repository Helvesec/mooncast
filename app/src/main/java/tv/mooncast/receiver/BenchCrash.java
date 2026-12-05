package tv.mooncast.receiver;

import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * A thread of the app that throws, at the request of a bench: an exception nobody catches
 * ends the process, and a trial must see what the log then says and how long the system
 * takes to bring the receiver back. Asked for with a delay, so that the bench has the
 * time to put another app in front first. Like every option of a bench, the service
 * honours it in the debug and trial builds only ({@link BenchBuilds}).
 */
final class BenchCrash {
    /** How long after the request the thread throws, in milliseconds. */
    static final String EXTRA_AFTER_MS = "tv.mooncast.receiver.bench.CRASH_AFTER_MS";
    /** The name of the thread that throws, which the log then tells. */
    static final String THREAD = "bench-crash";
    static final int MAX_DELAY_MS = 60_000;

    private BenchCrash() {}

    /**
     * Starts the thread {@code extras} ask for, if they ask for one, and says so in the log.
     * A delay outside 0-{@link #MAX_DELAY_MS} starts nothing.
     */
    static void startIfAsked(BenchRequest.Extras extras, ReceiverLog log) {
        Thread thread;
        try {
            thread = asked(extras);
        } catch (InvalidBenchOptionException invalid) {
            log.warn("Bench crash ignored: " + invalid.getMessage(), null);
            return;
        }
        if (thread == null) return;
        log.info("A bench asked for an exception in the thread \"" + THREAD + "\" in "
                + extras.number(EXTRA_AFTER_MS) + " ms");
        thread.start();
    }

    /** The thread {@code extras} ask for, not started; null when they ask for none. */
    static Thread asked(BenchRequest.Extras extras) throws InvalidBenchOptionException {
        if (!extras.has(EXTRA_AFTER_MS)) return null;
        int delayMs = extras.number(EXTRA_AFTER_MS);
        if (delayMs < 0 || delayMs > MAX_DELAY_MS) {
            throw new InvalidBenchOptionException("The delay of " + delayMs
                    + " ms is outside 0-" + MAX_DELAY_MS);
        }
        return new Thread(() -> {
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException interrupted) {
                return;
            }
            throw new IllegalStateException("Thrown at the request of a bench");
        }, THREAD);
    }
}
