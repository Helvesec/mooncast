package tv.mooncast.receiver.airplay;

import static tv.mooncast.receiver.airplay.MediaPlayback.sessionLabel;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Whose turn it is to ask a sender for a resource: one request at a time for a session,
 * the others in a line, in the order they came. A request has its turn from the moment it
 * may leave until it is over, whatever ends it: the resource, a refusal, the limit of its
 * wait, the loss of its channel or the end of its video.
 *
 * <p>In a YouTube handoff, a player asked for the playlist of the picture and for that of
 * the sound at once: the two events left one behind the other, the iPhone acknowledged
 * one of them, and from there on it gave each resource only when the next event reached
 * it: 4 to 5 ms after that event, eight seconds after its own when the player had nothing
 * else to ask. It stayed one request behind until the video failed: ten events had left,
 * nine were acknowledged. Asked for one resource at a time, the day before and for the
 * first two of that evening, it gave each within 45 ms.
 *
 * <p>A sender gives a resource in a request of its own, and that exchange is over when
 * its answer is written, which is after the resource reached whoever waited for it. No
 * turn comes while an answer is owed to the sender of its session: the next request
 * leaves behind the answer, not beside it. That evening, while the iPhone still gave
 * each resource at once, the next request left 23 and 16 ms after a resource was given,
 * the time its player took to ask: no request nearer to the answer was seen served.
 *
 * <p>When the sender mirrored its screen and then opened a YouTube video, a request
 * that left after a state event, before the
 * iPhone had answered that event, troubled it as two requests at once had. The event of
 * the loading and the request for the first playlist were queued 2 ms apart; the iPhone
 * gave that playlist only when the next event reached it, ten seconds later. The line
 * orders the requests for a resource among themselves only: what keeps any request, of
 * a resource or not, from leaving before the answer to the one before it is the channel
 * it leaves on ({@link ReplyPace}).
 *
 * <p><b>Still supposed</b>: that a request the receiver gave up, at the limit of its wait
 * or with its video, leaves that sender as it was; the next one leaves at once. And that
 * a request which reaches a sender before the answer to what it just gave could trouble
 * it as two requests at once did: no real sender was seen with one, and that answer,
 * written on another connection, is not what the channel waits for.
 *
 * <p>The line knows nothing of videos. Whoever has the turn says when its request is
 * over, and whoever comes to its turn looks whether its video still wants the resource.
 *
 * <p>Nothing here calls out, and every wait is bounded.
 */
final class SenderTurns {
    /**
     * From how many milliseconds in the line the log tells that wait with the request. A
     * request that found nobody before it waits none.
     */
    static final long NOTED_WAIT_MS = 1;
    /**
     * How long an answer that is not written keeps the next request back at the most. An
     * answer is a few bytes written at once: one that takes this long is for a sender
     * that reads nothing of its connection.
     */
    static final long ANSWERED_WITHIN_MS = 2_000;

    private final ReceiverLog log;
    /** The longest any wait for a turn lasts, whatever its caller asks for. */
    private final long longestWaitMs;
    private final long answeredWithinMs;
    /** The line of each session that has one; its head has the turn. Guarded by this. */
    private final Map<String, ArrayDeque<Turn>> lines = new HashMap<>();
    /** The answers owed to the sender of each session that is owed one. Guarded by this. */
    private final Map<String, List<Answer>> owed = new HashMap<>();

    SenderTurns(ReceiverLog log, long longestWaitMs) {
        this(log, longestWaitMs, ANSWERED_WITHIN_MS);
    }

    /** With the limit of an answer given: a test does not wait for the one of a receiver. */
    SenderTurns(ReceiverLog log, long longestWaitMs, long answeredWithinMs) {
        this.log = log;
        this.longestWaitMs = longestWaitMs;
        this.answeredWithinMs = answeredWithinMs;
    }

    /** The place of one request in the line of its session; guarded by the turns. */
    static final class Turn {
        final String session;
        private final long joinedNs = System.nanoTime();

        private Turn(String session) {
            this.session = session;
        }
    }

    /** The answer owed to a sender for one request of its own; guarded by the turns. */
    static final class Answer {
        final String session;
        private final long sinceNs = System.nanoTime();

        private Answer(String session) {
            this.session = session;
        }
    }

    /**
     * Takes a place at the end of the line of {@code session} and returns at once: the
     * order of the line is the order of these calls. Whoever joins leaves, whatever its
     * request came to: see {@link #leave}.
     */
    synchronized Turn join(String session) {
        Turn turn = new Turn(session);
        lines.computeIfAbsent(session, unused -> new ArrayDeque<>()).addLast(turn);
        return turn;
    }

    /**
     * Waits until {@code turn} is the first of its line and its sender is owed no answer,
     * for {@code waitMs} at the most, and returns how many milliseconds it waited since it
     * joined, 0 when it had nothing to wait for as it came here. A turn that does not
     * come in that time is told as a sender that gives nothing, which is what keeps the
     * line: the sender still owes what was asked before. The place is given up then, as
     * it is when the calling thread is interrupted. The first of the line is not refused
     * for an answer that is slow to be written: it leaves at that time.
     */
    synchronized long await(Turn turn, long waitMs)
            throws SenderRefusalException, InterruptedException {
        long boundedMs = Math.max(1, Math.min(waitMs, longestWaitMs));
        long deadline = turn.joinedNs + boundedMs * 1_000_000L;
        boolean came = false;
        boolean waited = false;
        try {
            while (true) {
                long now = System.nanoTime();
                long leftNs = deadline - now;
                ArrayDeque<Turn> line = lines.get(turn.session);
                boolean first = line != null && line.peekFirst() == turn;
                long owedNs = first ? owedNs(turn.session, now) : 0;
                if (first && (owedNs <= 0 || leftNs <= 0)) {
                    came = true;
                    // What passed before it looked is its thread's doing, not the line's.
                    return waited ? (now - turn.joinedNs) / 1_000_000L : 0;
                }
                if (leftNs <= 0) {
                    SenderRefusalException late = new SenderRefusalException(
                            SenderRefusalException.Reason.TIMED_OUT, "Resource not asked from "
                                    + "session " + sessionLabel(turn.session) + ": its sender gave "
                                    + "nothing of what was asked before it within " + boundedMs
                                    + " ms");
                    log.info(late.getMessage());
                    throw late;
                }
                waited = true;
                long waitNs = first ? Math.min(leftNs, owedNs) : leftNs;
                wait(waitNs / 1_000_000L, (int) (waitNs % 1_000_000L));
            }
        } finally {
            if (!came) leave(turn);
        }
    }

    /**
     * The sender of {@code session} gives something in a request that is being served:
     * it is owed the answer, and no turn of that session comes before {@link #answered}
     * is called with what this returns. To be called before what the request gives
     * reaches anyone, so that whoever asks next finds the answer owed.
     */
    synchronized Answer answering(String session) {
        Answer answer = new Answer(session);
        owed.computeIfAbsent(session, unused -> new ArrayList<>()).add(answer);
        return answer;
    }

    /**
     * {@code answer} is written, or never will be, its connection being over: the sender
     * is owed it no more. An answer told twice, or given up for its time, changes nothing.
     */
    synchronized void answered(Answer answer) {
        List<Answer> ofSession = owed.get(answer.session);
        if (ofSession == null || !ofSession.remove(answer)) return;
        if (ofSession.isEmpty()) owed.remove(answer.session);
        notifyAll();
    }

    /**
     * For how many nanoseconds from {@code now} the sender of {@code session} may still
     * be owed an answer, 0 when it is owed none. An answer that was not written within
     * its limit is given up here, and told. Called with the monitor held.
     */
    private long owedNs(String session, long now) {
        List<Answer> ofSession = owed.get(session);
        if (ofSession == null) return 0;
        long longestNs = 0;
        for (Iterator<Answer> each = ofSession.iterator(); each.hasNext();) {
            long leftNs = each.next().sinceNs + answeredWithinMs * 1_000_000L - now;
            if (leftNs > 0) {
                longestNs = Math.max(longestNs, leftNs);
            } else {
                each.remove();
                log.info("An answer to session " + sessionLabel(session) + " was not written within "
                        + answeredWithinMs + " ms: the next request waits for it no longer");
            }
        }
        if (ofSession.isEmpty()) owed.remove(session);
        return longestNs;
    }

    /**
     * The request of {@code turn} is over, or never left: the next of its line has the
     * turn. A turn that left already leaves nothing.
     */
    synchronized void leave(Turn turn) {
        ArrayDeque<Turn> line = lines.get(turn.session);
        if (line == null || !line.remove(turn)) return;
        if (line.isEmpty()) lines.remove(turn.session);
        notifyAll();
    }

    /** How many requests wait behind another for their turn: for the tests. */
    synchronized int inLine() {
        int behind = 0;
        for (ArrayDeque<Turn> line : lines.values()) behind += line.size() - 1;
        return behind;
    }
}
