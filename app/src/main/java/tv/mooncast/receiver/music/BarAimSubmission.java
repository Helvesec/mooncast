package tv.mooncast.receiver.music;

/** Queue provenance survives local retries of the same requested order. */
final class BarAimSubmission {
    final long queuedAt;
    final String reason;
    String waitReason;
    boolean logged;
    boolean busyLogged;
    int retries;

    BarAimSubmission(long queuedAt, String reason, String waitReason) {
        this.queuedAt = queuedAt;
        this.reason = reason;
        this.waitReason = waitReason;
    }
}
