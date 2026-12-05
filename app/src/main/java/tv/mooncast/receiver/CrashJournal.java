package tv.mooncast.receiver;

import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * Writes to the log of the receiver which thread let an exception out, before the process
 * dies of it. A thread of the receiver core that meets an exception nobody foresaw ends
 * the process; the system then starts the service again, and the log of the receiver,
 * which is what a bench and a report read, said nothing of why it had started twice.
 *
 * <p>The exception is then handed to what the platform had in place, which ends the
 * process as it always did: nothing here keeps a process alive whose state is unknown.
 */
final class CrashJournal implements Thread.UncaughtExceptionHandler {
    private final ReceiverLog log;
    private final Thread.UncaughtExceptionHandler platform;

    /**
     * @param platform what handled these exceptions until now; null when nothing did
     */
    CrashJournal(ReceiverLog log, Thread.UncaughtExceptionHandler platform) {
        this.log = log;
        this.platform = platform;
    }

    /** Puts a journal in front of what handles the exceptions no thread of the app caught. */
    static void install(ReceiverLog log) {
        Thread.setDefaultUncaughtExceptionHandler(
                new CrashJournal(log, Thread.getDefaultUncaughtExceptionHandler()));
    }

    @Override public void uncaughtException(Thread thread, Throwable thrown) {
        try {
            log.warn(line(thread.getName()), thrown);
        } catch (Throwable unwritten) {
            // A log that fails, for want of memory for one, must not keep the process alive.
        }
        if (platform != null) platform.uncaughtException(thread, thrown);
    }

    /** What the log says of an exception the thread {@code name} did not catch. */
    static String line(String name) {
        return "Uncaught exception in the thread \"" + name + "\": the process ends";
    }
}
