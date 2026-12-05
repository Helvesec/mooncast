package tv.mooncast.receiver.net;

/**
 * Makes the threads that serve one sender, and keeps what goes wrong in one of them to
 * what that thread served.
 *
 * <p>A thread expects the failures of its work: a connection that breaks, a request that
 * is malformed. An exception nobody expected, or an error, leaves its run method, and a
 * thread that ends so takes with it, on a host that ends with any of its threads, every
 * session and the receiver itself. So the work of each thread made here is run inside a
 * catch of everything: what the thread served is closed ({@code release}), a line that
 * names the thread goes to the journal, and the thread ends alone. Whoever it served sees
 * a connection close, as when a receiver is switched off, and may come back; everybody
 * else is served on.
 *
 * <p>An error of memory is treated the same, with nothing made for it: the line is
 * written when the thread is made, what the thread served is closed before the journal
 * is told, since closing gives memory back and telling may take some, and the journal is
 * handed the error as it came. Neither step can fail the thread a second time.
 */
public final class ServingThreads {
    /** Where a fault is told; {@code line} names the thread, {@code fault} is what it threw. */
    public interface Journal {
        void fault(String line, Throwable fault);
    }

    private final Journal journal;
    private final Runnable release;

    /**
     * Threads whose faults are told to {@code journal} once {@code release} has closed what
     * they served. {@code release} is run on the thread that failed, and may be run more
     * than once: it closes something that may be closed already.
     */
    public ServingThreads(Journal journal, Runnable release) {
        this.journal = journal;
        this.release = release;
    }

    /** A daemon thread named {@code name}, not started, that runs {@code work}. */
    public Thread daemon(String name, Runnable work) {
        String failed = "Thread " + name + " failed: what it served is closed";
        String failedAgain = "Thread " + name + " failed again while what it served was closed";
        Thread thread = new Thread(() -> {
            try {
                work.run();
            } catch (Throwable fault) {
                try {
                    release.run();
                } catch (Throwable second) {
                    tell(journal, failedAgain, second);
                }
                tell(journal, failed, fault);
            }
        }, name);
        thread.setDaemon(true);
        return thread;
    }

    /**
     * Takes one step of the end of what {@code ending} names, "Session close" for one. An
     * end is taken to its end: the fault of a step is told, with the thread it happened
     * on, and kept from the steps that follow, which give back what the others do not.
     */
    public static void step(Journal journal, String ending, Runnable step) {
        try {
            step.run();
        } catch (Throwable fault) {
            try {
                journal.fault(ending + ": a step failed on thread "
                        + Thread.currentThread().getName() + ", the others are taken", fault);
            } catch (Throwable untold) {
                // Not even the line could be made: the steps that follow matter more.
            }
        }
    }

    /**
     * Takes one step of an end as {@link #step(Journal, String, Runnable)} does: its fault
     * is told where the faults of these threads are.
     */
    public void step(String ending, Runnable step) {
        step(journal, ending, step);
    }

    /**
     * Tells {@code journal} of {@code fault}. A journal that fails in its turn is left
     * alone: the thread that tells has nobody else to tell.
     */
    public static void tell(Journal journal, String line, Throwable fault) {
        try {
            journal.fault(line, fault);
        } catch (Throwable untold) {
            // Nothing is left to do with it.
        }
    }
}
