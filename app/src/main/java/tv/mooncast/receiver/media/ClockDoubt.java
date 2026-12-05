package tv.mooncast.receiver.media;

/**
 * Whether the clock of this device seems wrong, asked when a certificate was refused. A
 * certificate is valid between two dates, which are compared with that clock: a
 * television whose clock was never set, or went back to the day it was made, refuses the
 * certificate of every server, and every video fetched over HTTPS fails. The viewer can
 * do something about that, and nothing about a server whose certificate is bad.
 *
 * <p>Android does not say that the dates were what failed. Measured on the bench's
 * emulator (Android 16) with its clock set to 1 January 2019 and a public stream whose
 * certificate is good: "Trust anchor for certification path not found", the words of a
 * certificate nobody vouches for, and no date anywhere under them. So the clock is
 * judged by itself, with the one thing known here without asking anybody: this rule
 * was written on {@link #WRITTEN_MS}, and a clock that says an earlier day is wrong. A
 * clock that lost its time says the day the software of the device was made, or 1970:
 * an earlier day for every device whose software is older than this rule.
 *
 * <p>A clock that is wrong and says a later day is not found out: nothing here knows
 * the time but that clock. Its viewer is told that the certificate was refused. That
 * is also the clock of a device made, or brought up to date, after this rule was
 * written, when it falls back to the day of its software: the rule wears with time.
 * Only a time taken from outside the device would find those out, the date a server
 * gives with its answers for one; none is asked for here.
 */
final class ClockDoubt {
    /** 16 November 2026, 00:00 UTC. */
    static final long WRITTEN_MS = 1_794_787_200_000L;

    private ClockDoubt() {}

    /** @param nowMs the time by the clock of the device, in milliseconds since 1970 */
    static boolean seemsWrong(long nowMs) {
        return nowMs < WRITTEN_MS;
    }
}
