package tv.mooncast.receiver.airplay;

/**
 * One exchange at a time on a channel a sender turned around: the thread that writes its
 * requests writes the next once the sender began to answer each one written before it, or
 * once the last of them waited {@link #ANSWER_BEGUN_WITHIN_MS} without it. An answer has
 * begun when its first byte is read: the sender has read the request by then, and a long
 * answer, a photo, holds back nothing while it is read.
 *
 * <p>In a handoff from screen mirroring to a YouTube video, the event that told the
 * loading of the video and the request for its first resource, queued 2 ms apart, left
 * one behind the other before the first was answered. The iPhone gave that resource only
 * when the next event reached it, 132 ms after that event and ten seconds after its
 * request, when the video had failed. That morning, with a slower build of the receiver,
 * the request left 57 ms after the event and its resource came 68 ms after it. The day
 * before, two requests for a resource written together had made it fall behind for good
 * in the same way ({@link SenderTurns}), and the event of a loading and a request written
 * within a millisecond had been answered together 9 ms later: two requests on the wire do
 * not always do it, and none does it here.
 *
 * <p>The bound. That iPhone answered each event within a few milliseconds, 9 at the most
 * when two came together: with a sender that answers, the wait costs next to nothing. A
 * sender may leave a request unanswered all the same: the iPhone, fallen behind, kept an
 * event eight seconds, until the next; it answered a form of request it does not serve
 * ten seconds after it left ({@link SenderExchange}). Whatever waits behind such a request
 * waits the bound, and a request for a resource that does waits within its own limit: the
 * app gives a resource ten seconds from the moment its request has its turn. Two seconds
 * leave eight of them, and are more than two hundred times the longest answer measured.
 * It is the limit {@link SenderTurns} gives an answer of the receiver, for the same
 * reason: an answer is a few bytes written at once.
 *
 * <p>Once the bound is reached the sender is waited for no more until it has answered all
 * that was written: the next requests leave as they come, as they did before the channel
 * waited for answers. A sender that answers nothing, or one that stays a request behind and
 * answers each when the next reaches it, as on 16 November, holds back one request by the
 * bound, and not every one; while a slow sender catches up, nothing waits for it either.
 * The journal says it the first time, and how many times in all when the channel ends.
 *
 * <p>A request that waited {@link #NOTED_TURN_MS} or more for the answer to the one before
 * is told in the journal as it leaves, with the time since it was queued: whoever logged
 * it when it was queued, as a request for a resource is, can tell from there whether it
 * was the channel or its sender that took the time.
 */
final class ReplyPace {
    /** How long a request waits, at the most, for the answer to the one written before it. */
    static final long ANSWER_BEGUN_WITHIN_MS = 2_000;
    /**
     * From how long a wait for the answer to the request before is told: above the 9 ms
     * the iPhone took at the most on 16 November to answer two events written together.
     */
    static final long NOTED_TURN_MS = 20;

    private final ReceiverLog log;
    private final long answerWithinMs;
    /** The requests written so far. Guarded by this, as everything below. */
    private long written;
    /** The answers begun so far: the oldest requests are answered first. */
    private long begun;
    /**
     * True from a bound reached until the sender has answered all that was written: it is
     * not waited for meanwhile.
     */
    private boolean behind;
    private long lastWrittenNs;
    /** How many times a request left at the bound. */
    private int boundsReached;

    ReplyPace(ReceiverLog log, long answerWithinMs) {
        this.log = log;
        this.answerWithinMs = answerWithinMs;
    }

    /**
     * Waits until the next request, queued at {@code queuedNs} of {@link System#nanoTime},
     * may be written; false, with the interrupt kept, when the calling thread is
     * interrupted, which is how the channel ends the wait.
     */
    synchronized boolean awaitTurn(long queuedNs) {
        long startNs = System.nanoTime();
        try {
            while (begun < written && !behind) {
                long leftNs = lastWrittenNs + answerWithinMs * 1_000_000L - System.nanoTime();
                if (leftNs <= 0) {
                    behind = true;
                    if (++boundsReached == 1) {
                        log.info("Reverse channel: the sender began no answer within "
                                + answerWithinMs + " ms; what waits behind leaves without it, "
                                + "until it answers");
                    }
                    break;
                }
                wait(leftNs / 1_000_000L, (int) (leftNs % 1_000_000L));
            }
            long nowNs = System.nanoTime();
            long waitedMs = (nowNs - startNs) / 1_000_000L;
            if (waitedMs >= NOTED_TURN_MS) {
                log.info("Reverse channel: a request left " + (nowNs - queuedNs) / 1_000_000L
                        + " ms after it was queued, " + waitedMs + " ms of them waiting for "
                        + "the answer to the one before");
            }
            return true;
        } catch (InterruptedException ending) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** A request is about to be written: its answer cannot begin before this is said. */
    synchronized void writing() {
        written++;
        lastWrittenNs = System.nanoTime();
    }

    /** The first byte of an answer was read. One that answers nothing asked counts for none. */
    synchronized void answerBegins() {
        if (begun == written) return;
        begun++;
        if (begun == written) behind = false;
        notifyAll();
    }

    /** The channel ended: tells how many requests left at the bound, when more than one. */
    synchronized void ended() {
        if (boundsReached > 1) {
            log.info("Reverse channel: " + boundsReached + " times in all, a request left without "
                    + "the answer to the one before");
        }
    }
}
