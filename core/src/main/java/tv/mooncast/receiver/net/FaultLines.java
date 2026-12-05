package tv.mooncast.receiver.net;

/**
 * Which faults of a thread that goes on after them have a line in the log: the log is not
 * filled by a fault that comes back, and no fault that is new passes without a line.
 *
 * <p>Faults of one kind that come less than {@link #QUIET_NS} apart are one run, and the
 * 1st, 2nd, 4th, 8th of a run has a line, and so on. A fault of a kind that has no run, or
 * one that comes after that long without any of its kind, begins a run: it has its line,
 * however many faults the thread has known since it started.
 *
 * <p>Each kind has its own run, so that faults of two kinds that come in turns have the
 * lines of two runs, and not a line each for as long as they last. The runs of
 * {@link #KINDS} kinds are kept; of more, the one whose last fault is the oldest is
 * forgotten.
 *
 * <p>Nothing is made to decide of a fault: an error of memory is counted like another.
 */
final class FaultLines {
    /** How long without a fault of its kind ends a run: ten minutes. */
    static final long QUIET_NS = 600_000_000_000L;
    /** How many kinds of fault have their run at one time. */
    static final int KINDS = 4;

    private final Class<?>[] kinds = new Class<?>[KINDS];
    private final long[] alike = new long[KINDS];
    private final long[] lastNs = new long[KINDS];

    /** True when {@code fault}, which came at {@code nowNs}, is to have a line. */
    boolean hasALine(Throwable fault, long nowNs) {
        Class<?> kind = fault.getClass();
        int run = runOf(kind);
        if (run < 0) {
            run = runToForget(nowNs);
            kinds[run] = kind;
            alike[run] = 0;
        } else if (nowNs - lastNs[run] > QUIET_NS) {
            alike[run] = 0;
        }
        lastNs[run] = nowNs;
        long count = ++alike[run];
        return (count & (count - 1)) == 0;
    }

    private int runOf(Class<?> kind) {
        for (int i = 0; i < KINDS; i++) {
            if (kinds[i] == kind) return i;
        }
        return -1;
    }

    /** A run never begun, or else the one whose last fault is the oldest. */
    private int runToForget(long nowNs) {
        int oldest = 0;
        for (int i = 0; i < KINDS; i++) {
            if (kinds[i] == null) return i;
            if (nowNs - lastNs[i] > nowNs - lastNs[oldest]) oldest = i;
        }
        return oldest;
    }
}
