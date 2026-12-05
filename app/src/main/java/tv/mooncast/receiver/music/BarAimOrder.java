package tv.mooncast.receiver.music;

import tv.mooncast.receiver.airplay.MusicCommand;

/** Evidence and elapsed time for one submitted position. */
final class BarAimOrder {
    final MusicCommand command;
    final long at;
    final long wait;
    final BarAim.Phase phase;
    BarAimOrder previous;
    BarAimSubmission submission;
    final int evidence;
    boolean answered;
    boolean acknowledged;
    boolean confirmed;
    boolean effects;
    boolean expired;
    boolean counted;
    boolean provable;
    boolean paused;
    boolean resumeReport;
    long expected;
    long reach;
    long expectedAt;
    long playedMs;
    long natural;
    Object confirmation;
    long handoffMs;
    long resumedAt = -1;

    BarAimOrder(long target, long now, long wait, BarAim.Phase phase, BarAimOrder previous, boolean paused, int evidence) {
        command = MusicCommand.position(target);
        at = expectedAt = now;
        expected = reach = target;
        this.wait = wait;
        this.phase = phase;
        this.previous = previous;
        this.evidence = evidence;
        this.paused = paused;
        resumeReport = paused;
    }
}
