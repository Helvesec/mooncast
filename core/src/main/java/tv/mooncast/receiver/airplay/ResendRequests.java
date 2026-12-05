package tv.mooncast.receiver.airplay;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.SocketAddress;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Asks the sender of an audio stream for the frames that did not come: follows them as
 * {@link ResendSchedule} says and writes its requests to the sender's control port. A request
 * names a first sequence number and a count of frames; the sender answers each frame on the
 * control port of the stream.
 *
 * <p>Not synchronised: the stream calls it with its state locked. The counters alone are read
 * without it.
 */
final class ResendRequests {
    /** The frames one request names at most. */
    static final int MAX_FRAMES = ResendSchedule.MAX_FRAMES_PER_REQUEST;

    private final DatagramSocket control;
    private final SenderClock clock;
    private final ResendSchedule schedule = new ResendSchedule();
    /** Where requests go: where the sender's control packets come from, or null. */
    private volatile SocketAddress sender;
    private final AtomicLong requestsSent = new AtomicLong();
    /** Frames sent again that came after more than one request had named them. */
    private final AtomicLong framesAskedAgain = new AtomicLong();
    /** Frames sent again that were of no use: already there, or given up by then. */
    private final AtomicLong framesSentInVain = new AtomicLong();

    ResendRequests(DatagramSocket control, SenderClock clock, SocketAddress sender) {
        this.control = control;
        this.clock = clock;
        this.sender = sender;
    }

    void sender(SocketAddress source) { sender = source; }

    /**
     * {@code count} frames from {@code first} on were jumped over at {@code now}: they are
     * followed until they come or are given up, as many of them as are followed at a time.
     * A network that fails for half a second loses more frames than one request names, and
     * a sender that sent them a second and more before they are due can still send them
     * again: such a hole takes several requests. No request is written from here, whatever
     * the hole: each leaves when the schedule says, within its bounds.
     *
     * @param firstDueNs the local instant the first of them is due, or
     *        {@link ResendSchedule#DUE_UNKNOWN}; each of the others {@code frameNs} later
     */
    void missed(long first, long count, long firstDueNs, long frameNs, long now) {
        if (sender == null) return;
        long followed = Math.min(count, ResendSchedule.MAX_AWAITED_FRAMES);
        for (long i = 0; i < followed; i++) {
            long dueNs = firstDueNs == ResendSchedule.DUE_UNKNOWN ? firstDueNs
                    : firstDueNs + i * frameNs;
            schedule.await(first + i, dueNs, now);
        }
    }

    /**
     * A frame of the run came and is taken. One sent again is counted when more than one
     * request had named it by then. Nothing in it names the request it answers: it may be
     * the answer to the first, from a sender that took longer than the second request
     * waited. Such a sender answers the second as well, and that copy is counted by
     * {@link #sentAgain} as of no use; a frame the second request saved comes once.
     */
    void arrived(long sequence, boolean sentAgain) {
        int timesAsked = schedule.arrived(sequence);
        if (sentAgain && timesAsked > 1) framesAskedAgain.incrementAndGet();
    }

    /**
     * The sender sent a frame again: it answers. {@code taken} is false for a frame that
     * is of no use, already there or given up by now.
     */
    void sentAgain(boolean taken) {
        schedule.senderAnswered();
        if (!taken) framesSentInVain.incrementAndGet();
    }

    /** The frames before {@code sequence} were handed over or given up. */
    void doneBefore(long sequence) { schedule.forgetBefore(sequence); }

    void runEnded() { schedule.clear(); }

    /** See {@link ResendSchedule#waitedUntilNs}. */
    long waitedUntilNs(long sequence, long now) { return schedule.waitedUntilNs(sequence, now); }

    /** See {@link ResendSchedule#firstWorthTheWait}. */
    long firstWorthTheWait(long from, long to, long now) {
        return schedule.firstWorthTheWait(from, to, now);
    }

    /** Sends the requests that are due at {@code now} for the frames still missing. */
    void sendDue(long now) {
        if (schedule.awaitedFrames() == 0) return;
        for (ResendSchedule.Request request : schedule.due(now, clock.roundTripNs())) {
            write(request.firstSequence, request.count);
        }
    }

    String statistics() {
        return framesAskedAgain + " recovered after more than one request, " + requestsSent
                + " requests, " + framesSentInVain + " sent again to no use";
    }

    private void write(long firstSequence, int frames) {
        SocketAddress target = sender;
        if (target == null) return;
        byte[] request = {(byte) 0x80, (byte) 0xd5, 0x00, 0x01,
                (byte) (firstSequence >> 8), (byte) firstSequence,
                (byte) (frames >> 8), (byte) frames};
        try {
            control.send(new DatagramPacket(request, request.length, target));
            requestsSent.incrementAndGet();
        } catch (IOException failure) {
            // The frame is asked for again if there is time, and counted as lost if not.
        }
    }
}
