package tv.mooncast.receiver.playback;

import java.util.Arrays;

/**
 * Watches whether pictures leave the decoder in time to be shown at their deadline, and tells
 * when the playback delay must grow for them.
 *
 * <p>A delay helps against one thing only: a decoder that takes a steady time longer than the
 * margin the sender left. Its pictures are then all late, by about the same amount, for as
 * long as the stream lasts. Everything else that makes pictures late is not cured by showing
 * them later: a backlog (the screen took a moment to open, the network held pictures back) is
 * worked off within a second, and a device too busy to keep up falls further and further
 * behind, which only the sender can stop by sending less. So a late picture counts only when
 * the decoder was given it in time and at once, without a wait behind other pictures; and
 * such pictures count only as an unbroken run that is long, lasting, and steady.
 *
 * <p>Used from one thread, the one of the decoder.
 */
final class DecodeLateness {
    /** Half a second of pictures at 60 per second. */
    static final int SUSTAINED_PICTURES = 30;
    /** Longer than any backlog takes to be worked off. */
    static final long SUSTAINED_NS = 2_000_000_000L;
    /**
     * How far apart the latenesses of a steady decoder may lie, the three smallest and the
     * three largest of the run left aside. Pictures of a backlog or of an overloaded device
     * differ by far more within thirty pictures.
     */
    static final long STEADY_SPREAD_NS = 40_000_000L;
    private static final int ASIDE = SUSTAINED_PICTURES / 10;
    /** A picture that waited longer than this for the decoder to take it was held up. */
    static final long PROMPT_NS = 10_000_000L;

    private final long[] lateNs = new long[SUSTAINED_PICTURES];
    private int next;
    private int count;
    private long runSinceNs;

    /**
     * Takes one picture as it leaves the decoder. All instants are {@link System#nanoTime()}
     * values.
     *
     * @param deadlineNs when the picture is due
     * @param givenNs when the decoder was given it
     * @param waitedNs how long it had waited for the decoder to take it, after it arrived
     * @param nowNs the instant it left the decoder
     * @return zero, or, when the last pictures the decoder was answerable for were late
     *         without a break, for long enough and all by about the same time, how late they
     *         typically were; the run then starts again, so a delay raised by that much gets
     *         a fresh look
     */
    long onDecoded(long deadlineNs, long givenNs, long waitedNs, long nowNs) {
        long afterDeadlineNs = nowNs - deadlineNs;
        if (afterDeadlineNs <= 0) {
            count = 0;
            return 0;
        }
        // Late, but not by the decoder's doing: it was behind with other pictures, or got
        // this one when it was already due. That says nothing about the time it takes.
        if (waitedNs > PROMPT_NS || givenNs >= deadlineNs) return 0;
        if (count == 0) runSinceNs = nowNs;
        lateNs[next] = afterDeadlineNs;
        next = (next + 1) % SUSTAINED_PICTURES;
        if (count < SUSTAINED_PICTURES) count++;
        if (count < SUSTAINED_PICTURES || nowNs - runSinceNs < SUSTAINED_NS) return 0;
        long[] sorted = lateNs.clone();
        Arrays.sort(sorted);
        if (sorted[SUSTAINED_PICTURES - 1 - ASIDE] - sorted[ASIDE] > STEADY_SPREAD_NS) return 0;
        count = 0;
        return sorted[SUSTAINED_PICTURES / 2];
    }
}
