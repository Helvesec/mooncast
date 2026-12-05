package tv.mooncast.receiver.airplay;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Decides when the sender is asked for the frames of sound that did not come, and how long
 * the stream is worth holding back for each of them.
 *
 * <p>A missing frame is of use for as long as it can still be played. A sender stamps its
 * sound ahead of sending it: by a second and a half and more when it plays music, by about
 * 150 ms when it mirrors its screen. A network that loses packets in bursts loses the request
 * or its answer as well, so a frame is asked for more than once: at once when it is missed,
 * then at intervals that double up to a bound, and no more once an answer could not be here
 * before the frame is given up, by the round trip measured with the sender. Frames that are
 * neighbours and asked for at the same instant go in one request. A frame that comes
 * meanwhile, by itself or sent again, is asked for no more.
 *
 * <p>A frame is given up {@link #PLAY_MARGIN_NS} before it is due, and never sooner than
 * {@link #SHORT_WAIT_NS} after it was missed: the short wait is all it gets when nothing
 * tells the instant it is due, or when that instant is closer than the margin.
 *
 * <p>What a network that fails can make this device send is bounded. No more than
 * {@link #MAX_AWAITED_FRAMES} frames are followed at a time. Requests leave
 * {@link #REQUESTS_AT_ONCE} in a row at most, and one more every {@link #REQUEST_EVERY_NS}
 * after that. A sender that answered none of the last {@link #UNANSWERED_BEFORE_SILENT}
 * requests, {@link #SILENCE_NS} after the first of them, does not send frames again: it is
 * asked once every {@link #SILENT_SENDER_INTERVAL_NS} only, and its frames get the short
 * wait, until it answers. Every wait counts from the instant the frame was missed.
 *
 * <p>Not synchronised, and it reads no clock: each call is given the instant it is made at.
 */
final class ResendSchedule {
    /** {@code count} frames to ask the sender for, from {@code firstSequence} on. */
    static final class Request {
        final long firstSequence;
        final int count;

        Request(long firstSequence, int count) {
            this.firstSequence = firstSequence;
            this.count = count;
        }
    }

    /** Nothing tells when the frame is due. */
    static final long DUE_UNKNOWN = Long.MIN_VALUE;
    /** The frame is not followed: nothing here tells how long it is worth waiting for. */
    static final long NOT_AWAITED = Long.MIN_VALUE;
    /** How long a missing frame is waited for at least, and without a known due instant. */
    static final long SHORT_WAIT_NS = 60_000_000L;
    /**
     * How long before it is due a frame is given up, and the ones held behind it handed
     * over. A player decodes them and its output plays them in that time: more than the
     * output of a television takes, and longer than the lead of a sender that mirrors, whose
     * frames therefore get the short wait as they always did.
     */
    static final long PLAY_MARGIN_NS = 250_000_000L;
    /** A frame due further ahead than any player holds sound for has no known due instant. */
    static final long MAX_AHEAD_NS = 4_000_000_000L;
    static final int MAX_FRAMES_PER_REQUEST = 64;
    /** Two seconds of the shortest frames a sender uses. */
    static final int MAX_AWAITED_FRAMES = 256;
    /** The round trip taken for a sender that answered no timing exchange: a slow Wi-Fi's. */
    static final long ASSUMED_ROUND_TRIP_NS = 40_000_000L;
    /** Between the first request and the second; twice the round trip when that is longer. */
    static final long FIRST_INTERVAL_NS = 20_000_000L;
    static final long LONGEST_INTERVAL_NS = 320_000_000L;
    static final int REQUESTS_AT_ONCE = 24;
    static final long REQUEST_EVERY_NS = 10_000_000L;
    static final int UNANSWERED_BEFORE_SILENT = 16;
    static final long SILENCE_NS = 1_000_000_000L;
    static final long SILENT_SENDER_INTERVAL_NS = 1_000_000_000L;

    private static final class Awaited {
        final long missedNs;
        final long untilNs;
        int requests;
        long nextRequestNs;

        Awaited(long missedNs, long untilNs) {
            this.missedNs = missedNs;
            this.untilNs = untilNs;
            this.nextRequestNs = missedNs;
        }
    }

    /** The missing frames that are followed, by extended sequence number. */
    private final TreeMap<Long, Awaited> awaited = new TreeMap<>();
    /** Requests that may leave now, and the instant that count was last added to. */
    private int allowance = REQUESTS_AT_ONCE;
    private long allowanceAtNs;
    private boolean asked;
    /** Requests made since the sender last sent a frame again, and when the first left. */
    private int unanswered;
    private long unansweredSinceNs;
    private long lastRequestNs;

    /**
     * Starts following a frame that was missed at {@code nowNs}; its first request is due at
     * once. False when it is not followed: it already is, or as many frames as are ever
     * followed already are.
     *
     * @param dueNs the local instant at which the frame is to be heard, or {@link #DUE_UNKNOWN}
     */
    boolean await(long sequence, long dueNs, long nowNs) {
        if (awaited.size() >= MAX_AWAITED_FRAMES || awaited.containsKey(sequence)) return false;
        long untilNs = nowNs + SHORT_WAIT_NS;
        if (dueNs != DUE_UNKNOWN && dueNs - nowNs <= MAX_AHEAD_NS
                && dueNs - PLAY_MARGIN_NS - untilNs > 0) {
            untilNs = dueNs - PLAY_MARGIN_NS;
        }
        awaited.put(sequence, new Awaited(nowNs, untilNs));
        return true;
    }

    /**
     * The frame came, by itself or sent again: nothing more is asked for it. Returns how
     * many requests had named it, zero for a frame that was not followed.
     */
    int arrived(long sequence) {
        Awaited frame = awaited.remove(sequence);
        return frame == null ? 0 : frame.requests;
    }

    /** The sender sent a frame again, whichever: it answers requests. */
    void senderAnswered() {
        unanswered = 0;
    }

    /** The frames before {@code sequence} were handed over or given up. */
    void forgetBefore(long sequence) {
        awaited.headMap(sequence).clear();
    }

    /** The run ended: none of its frames is awaited. What is known of the sender stays. */
    void clear() {
        awaited.clear();
    }

    int awaitedFrames() { return awaited.size(); }

    /**
     * Until when the stream is worth holding back for a missing frame, or {@link #NOT_AWAITED}
     * for a frame that is not followed. A frame of a sender that answers nothing is worth
     * the short wait, counted like the others from the instant it was missed: frames that
     * were awaited for longer when the sender fell silent are all given up together.
     */
    long waitedUntilNs(long sequence, long nowNs) {
        Awaited frame = awaited.get(sequence);
        if (frame == null) return NOT_AWAITED;
        return senderSilent(nowNs) ? frame.missedNs + SHORT_WAIT_NS : frame.untilNs;
    }

    /**
     * The first frame from {@code from} on and before {@code to} that the stream is still
     * worth holding back for at {@code nowNs}, or {@code to} when there is none. Each frame
     * of a hole has its own wait: the first frames of a long burst are due soonest, and
     * giving them up says nothing of the frames behind them, which may be due a second
     * later. A frame that is not followed is worth no wait.
     */
    long firstWorthTheWait(long from, long to, long nowNs) {
        boolean silent = senderSilent(nowNs);
        for (Map.Entry<Long, Awaited> entry : awaited.subMap(from, to).entrySet()) {
            Awaited frame = entry.getValue();
            long untilNs = silent ? frame.missedNs + SHORT_WAIT_NS : frame.untilNs;
            if (nowNs - untilNs <= 0) return entry.getKey();
        }
        return to;
    }

    /** Whether the sender let enough requests go unanswered, for long enough, to be left alone. */
    boolean senderSilent(long nowNs) {
        return unanswered >= UNANSWERED_BEFORE_SILENT && nowNs - unansweredSinceNs >= SILENCE_NS;
    }

    /**
     * The requests to send at {@code nowNs}, the most pressing first; they count as sent.
     * Call it again whenever time has passed: what was held back by a bound is due later.
     *
     * @param roundTripNs how long a datagram and its answer take with the sender, negative
     *        when that was not measured
     */
    List<Request> due(long nowNs, long roundTripNs) {
        if (awaited.isEmpty()) return Collections.emptyList();
        long tripNs = roundTripNs < 0 ? ASSUMED_ROUND_TRIP_NS : roundTripNs;
        List<Request> requests = new ArrayList<>();
        long first = 0;
        int count = 0;
        for (Map.Entry<Long, Awaited> entry : awaited.entrySet()) {
            long sequence = entry.getKey();
            Awaited frame = entry.getValue();
            // Due, and the answer would be here before the frame is given up.
            boolean wanted = nowNs - frame.nextRequestNs >= 0
                    && nowNs + tripNs - frame.untilNs < 0;
            if (wanted && count > 0 && count < MAX_FRAMES_PER_REQUEST
                    && sequence == first + count) {
                count++;
                continue;
            }
            if (count > 0 && !request(first, count, nowNs, tripNs, requests)) return requests;
            first = sequence;
            count = wanted ? 1 : 0;
        }
        if (count > 0) request(first, count, nowNs, tripNs, requests);
        return requests;
    }

    /** Makes one request if the bounds allow one now; false when they do not. */
    private boolean request(long first, int count, long nowNs, long tripNs,
            List<Request> requests) {
        if (!takeAllowance(nowNs)) return false;
        for (long sequence = first; sequence < first + count; sequence++) {
            Awaited frame = awaited.get(sequence);
            frame.requests++;
            frame.nextRequestNs = nowNs + intervalNs(frame.requests, tripNs);
        }
        requests.add(new Request(first, count));
        return true;
    }

    /** How long after its request number {@code made} a frame is asked for again. */
    private static long intervalNs(int made, long tripNs) {
        long first = Math.max(FIRST_INTERVAL_NS, 2 * tripNs);
        long doubled = first << Math.min(made - 1, 16);
        return Math.min(doubled, Math.max(LONGEST_INTERVAL_NS, first));
    }

    private boolean takeAllowance(long nowNs) {
        if (senderSilent(nowNs) && nowNs - lastRequestNs < SILENT_SENDER_INTERVAL_NS) {
            return false;
        }
        if (!asked) {
            asked = true;
            allowanceAtNs = nowNs;
        }
        long gained = (nowNs - allowanceAtNs) / REQUEST_EVERY_NS;
        if (gained > 0) {
            allowance = (int) Math.min(REQUESTS_AT_ONCE, allowance + gained);
            allowanceAtNs += gained * REQUEST_EVERY_NS;
        }
        if (allowance == 0) return false;
        allowance--;
        if (unanswered == 0) unansweredSinceNs = nowNs;
        if (unanswered < UNANSWERED_BEFORE_SILENT) unanswered++;
        lastRequestNs = nowNs;
        return true;
    }
}
