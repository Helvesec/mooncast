package tv.mooncast.receiver.airplay;

import static tv.mooncast.receiver.airplay.MediaPlayback.sessionLabel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The resources asked from senders and not given yet. A resource is asked with an event on
 * the channel the sender turned around; the sender answers that event at once, which only
 * says that it got it, and gives the resource later in a request of its own,
 * {@code POST /action}. The two are tied by the number the event carried. What the two
 * messages are made of is {@link SenderExchange}'s business alone, and when a request may
 * leave is {@link SenderTurns}'s: a sender is asked for one resource at a time.
 *
 * <p>The sender returned the requested resource in each of these cases:
 * <ul>
 * <li>the event is acknowledged with 200 and the resource comes by itself (for the one
 * that was timed, 18 ms after that acknowledgement and 22 ms after the request);
 * <li>the request that carries the answer names, in {@code X-Apple-Session-ID}, the
 * session that asked for the video;
 * <li>the answer gives back the number of the request, and repeats the address that was
 * asked;
 * <li>a request in a form the sender does not answer is acknowledged with 200 all the
 * same, for the two forms seen to stay without an answer: the wait then lasts as long as
 * its caller allows, and nothing else ends it. A third form was acknowledged only ten
 * seconds after it left, its video over by then ({@link SenderExchange} tells which).
 * </ul>
 *
 * <p><b>Still supposed</b>, the measure having shown nothing of it:
 * <ul>
 * <li>that a sender which answers the event itself with an error will give nothing,
 * when the event was written once ({@link #acknowledged} tells what is done of an error
 * that answers an event written again);
 * <li>that every sender names that session, whatever the connection the answer comes on
 * (a public report shows an answer on a new one; the measure did not tell on which it
 * came). An answer under another session, or under none, is left aside and the resource
 * still waited for: the numbers are small and follow each other, so that without this
 * any device of the network could give, in the sender's place, what the receiver then
 * plays. A real sender that answers under another name would be seen at the line "comes
 * from session";
 * <li>that an answer under another address than the one asked is still the answer to its
 * number: the address is compared and a difference only logged.
 * </ul>
 *
 * <p>Nothing here calls out, and every wait is bounded.
 */
final class SenderRequests {
    /** A resource is given whole in one request: no larger than a request may be. */
    static final int MAX_ANSWER_BYTES = ReverseChannel.MAX_REPLY_BODY_BYTES;
    /**
     * The most times the event that asks for one resource is written: once, and again when
     * the channel it was written on ends before the sender answered it, the sender having
     * another ({@link #askedAgain}). A sender that opens its channel again does it once;
     * one whose channels end over and over within a single wait is not helped by one more
     * write, and any device that names its session opens channels as it likes.
     */
    static final int MOST_TIMES_ASKED = 3;

    private final ReceiverLog log;
    /** The longest any wait lasts, whatever its caller asks for. */
    private final long longestWaitMs;
    /** The resources asked and not given, by their numbers; guarded by this. */
    private final Map<Long, Asked> waiting = new HashMap<>();
    /** The number of the resource asked last; counted up with the monitor held. */
    private final AtomicLong lastNumber = new AtomicLong();

    SenderRequests(ReceiverLog log) {
        this(log, SenderResources.LONGEST_WAIT_MS);
    }

    /** With the longest wait given: a test does not wait for the one of a receiver. */
    SenderRequests(ReceiverLog log, long longestWaitMs) {
        this.log = log;
        this.longestWaitMs = longestWaitMs;
    }

    long longestWaitMs() { return longestWaitMs; }

    /** One resource asked from a sender; its fields are guarded by the requests. */
    static final class Asked {
        final long number;
        /** The video it is for: what {@link #cancel} is called with. */
        final Object owner;
        /**
         * The session of the sender it was asked of: the only one that may give it, and
         * what {@link #senderGone} is called with.
         */
        final String session;
        final String address;
        private SenderResource resource;
        private SenderRefusalException refusal;
        /** How many times its event was written, or queued to be. */
        private int timesAsked = 1;

        Asked(long number, Object owner, String session, String address) {
            this.number = number;
            this.owner = owner;
            this.session = session;
            this.address = address;
        }

        private boolean settled() { return resource != null || refusal != null; }
    }

    /**
     * Notes that {@code address} is asked for the video {@code owner}, of the sender whose
     * requests name {@code session}.
     */
    synchronized Asked open(Object owner, String session, String address) {
        Asked asked = new Asked(lastNumber.incrementAndGet(), owner, session, address);
        waiting.put(asked.number, asked);
        return asked;
    }

    /**
     * The number of the resource asked last, 0 when none was: every resource asked so far
     * has it or a smaller one, every resource asked from here on a larger one. It is what
     * {@link #senderGone} is told of the moment its sender was looked for, and is read
     * without the monitor: whoever reads it must not wait for a refusal in progress.
     */
    long lastAsked() { return lastNumber.get(); }

    /**
     * The sender answered the event that asked for {@code asked} with {@code status}, or
     * the channel ended before it did and the sender has no other (-1). An answer that is
     * not an error says nothing of the resource, which comes by itself.
     *
     * <p>An error refuses the resource when its event was written once. One that answers
     * an event written again ({@link #askedAgain}) refuses nothing: the sender may have
     * got the event the first time, on the channel that ended before its answer was read,
     * and say no to a request it has already while it gives the resource for the first.
     * Nothing tells that from a sender that never got the first and refuses the request
     * itself, and what a real sender answers to a request it gets twice was not measured.
     * Of the two mistakes, a refusal stops a video that would have played; the wait only
     * lasts, for a sender that gives nothing, until its limit or the last channel of that
     * sender.
     */
    void acknowledged(Asked asked, int status) {
        if (status < 0) {
            refuse(asked, SenderRefusalException.Reason.CHANNEL_CLOSED,
                    "the channel of its sender closed");
        } else if (status >= 400) {
            refusedBySender(asked, status);
        } else if (status != 200) {
            log.info("Resource " + asked.number + ": the sender answered the request with "
                    + status);
        }
    }

    private synchronized void refusedBySender(Asked asked, int status) {
        if (asked.timesAsked == 1) {
            refuse(asked, SenderRefusalException.Reason.REFUSED,
                    "its sender answered the request with " + status);
        } else if (!asked.settled() && waiting.get(asked.number) == asked) {
            log.info("Resource " + asked.number + ": its sender answered with " + status
                    + " a request written " + asked.timesAsked + " times, of which it may "
                    + "have got an earlier one: still waited for");
        }
    }

    /**
     * The channel the event that asks for {@code asked} was written on ended before the
     * sender answered the event, and the sender has another: the resource is still waited
     * for. True when the event is to be written again, which is counted here; false when
     * nobody waits for the resource any more, or when the event was written
     * {@link #MOST_TIMES_ASKED} times: the wait then goes on without another write, for an
     * answer to one of those, and ends as any other.
     */
    synchronized boolean askedAgain(Asked asked) {
        if (asked.settled() || waiting.get(asked.number) != asked) return false;
        if (asked.timesAsked >= MOST_TIMES_ASKED) {
            log.info("Resource " + asked.number + " is not asked again: its request was "
                    + "written " + asked.timesAsked + " times and never answered");
            return false;
        }
        asked.timesAsked++;
        return true;
    }

    /**
     * Reads {@code action}, the body of a {@code POST /action} whose request names
     * {@code session}; true when it is the answer to a resource, whether anyone still
     * waits for it or not. Only the session that was asked gives a resource.
     */
    boolean answered(Map<String, Object> action, String session) {
        SenderExchange.Answer answer = SenderExchange.read(action);
        if (answer == null) return false;
        // What the sender really wrote, for a trial with a real one: the names of its
        // fields and their types, and nothing of what they hold.
        log.info("Resource answer, its names and types: " + SenderExchange.shape(action));
        if (!answer.named) {
            log.info("Resource answer with none of the names an answer is known by in its \""
                    + SenderExchange.GIVEN + "\": left aside");
            return true;
        }
        String number = answer.number == null ? "without a number" : "" + answer.number;
        log.info("Resource answer " + number + (answer.saidStatus instanceof Number
                ? ": it says the status " + answer.saidStatus : ": it says no status")
                + ", taken as " + answer.status);
        synchronized (this) {
            Asked asked = answer.number != null ? waiting.get(answer.number) : null;
            if (asked == null) {
                log.info("Resource answer " + number + " finds nobody waiting: it came late, "
                        + "or for nothing asked");
                return true;
            }
            if (!asked.session.equals(session)) {
                // Answered as any other, so that nothing tells a guess that it was right.
                log.info("Resource answer " + asked.number + " comes from a different session "
                        + sessionLabel(session) + ": left aside");
                return true;
            }
            waiting.remove(asked.number);
            if (answer.address != null && !answer.address.equals(asked.address)) {
                log.info("Resource " + asked.number + " is answered under another address "
                        + "than it was asked under");
            }
            asked.resource = new SenderResource(asked.address, answer.status,
                    answer.headers, answer.data);
            log.info("Resource " + asked.number + " given: " + asked.resource);
            notifyAll();
        }
        return true;
    }

    /**
     * Waits for what {@code asked} comes to, for {@code waitMs} at the most; after that
     * the request is forgotten, and an answer that still comes finds nobody.
     */
    synchronized SenderResource await(Asked asked, long waitMs)
            throws SenderRefusalException, InterruptedException {
        long boundedMs = Math.max(1, Math.min(waitMs, longestWaitMs));
        long deadline = System.nanoTime() + boundedMs * 1_000_000L;
        try {
            while (!asked.settled()) {
                long leftNs = deadline - System.nanoTime();
                if (leftNs <= 0) {
                    asked.refusal = new SenderRefusalException(
                            SenderRefusalException.Reason.TIMED_OUT, "Resource " + asked.number
                                    + " not given: its sender gave nothing within "
                                    + boundedMs + " ms");
                    log.info(asked.refusal.getMessage());
                    break;
                }
                wait(leftNs / 1_000_000L, (int) (leftNs % 1_000_000L));
            }
        } finally {
            waiting.remove(asked.number);
        }
        if (asked.resource != null) return asked.resource;
        throw asked.refusal;
    }

    /** The video {@code owner} is over: whoever waits for a resource of it waits no more. */
    void cancel(Object owner) {
        List<Asked> over = new ArrayList<>();
        synchronized (this) {
            for (Asked asked : waiting.values()) {
                if (asked.owner == owner) over.add(asked);
            }
        }
        for (Asked asked : over) {
            refuse(asked, SenderRefusalException.Reason.VIDEO_OVER, "its video is over");
        }
    }

    /**
     * The sender of {@code session} was seen without a channel open: whoever waits for a
     * resource asked of it waits no more, whatever channel the request left on. A request
     * may have left on a channel that ended while the sender had another: its wait went
     * on then, and ends here with the last one.
     *
     * <p>{@code lastAsked} is what {@link #lastAsked} said before the channels of the
     * sender were looked for, and the resources asked after it are left alone. The sender
     * may turn another connection around and be asked on it between that look and this
     * call: such a resource never waited while its sender had no channel, and its channel
     * is open.
     */
    void senderGone(String session, long lastAsked) {
        List<Asked> lost = new ArrayList<>();
        synchronized (this) {
            for (Asked asked : waiting.values()) {
                if (asked.session.equals(session) && asked.number <= lastAsked) {
                    lost.add(asked);
                }
            }
        }
        for (Asked asked : lost) {
            refuse(asked, SenderRefusalException.Reason.CHANNEL_CLOSED,
                    "the channel of its sender closed");
        }
    }

    /** {@code asked} never left: it is forgotten, and nobody is told. */
    synchronized void drop(Asked asked) {
        waiting.remove(asked.number);
    }

    private synchronized void refuse(Asked asked, SenderRefusalException.Reason reason,
            String why) {
        if (asked.settled() || waiting.remove(asked.number) == null) return;
        asked.refusal = new SenderRefusalException(reason,
                "Resource " + asked.number + " not given: " + why);
        log.info(asked.refusal.getMessage());
        notifyAll();
    }

    /** How many resources are asked and not given: for the tests. */
    synchronized int waiting() { return waiting.size(); }
}
