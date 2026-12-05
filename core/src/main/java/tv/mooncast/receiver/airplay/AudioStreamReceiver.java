package tv.mooncast.receiver.airplay;

import java.io.Closeable;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketAddress;
import java.security.GeneralSecurityException;
import java.util.ArrayDeque;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.LongSupplier;
import tv.mooncast.receiver.net.ServingThreads;

/**
 * Receives one audio stream: frames arrive as RTP datagrams on the data port; the control port
 * carries the sender's synchronisation packets, which tie sample positions to its clock, and
 * the frames it sends again on request.
 *
 * <p>Frames are handed over in sequence order. A missing one is asked for again, as often
 * and awaited as long as {@link ResendSchedule} says: while it can still be played. If it
 * does not come, its place is handed over empty so the output stays in step. A sender that
 * jumps further than a loss can explain starts a new run: the next frame follows with its
 * own sample position and no empty places in between.
 *
 * <p>Datagrams of another stream can reach the same ports: those of a sender that was just
 * replaced and still sends, when the ports are the same from one session to the next and
 * both senders are seen at one address. Nothing in a datagram names its stream, but its
 * timestamp tells: two streams count their samples from unrelated starts. A frame far from
 * where this stream is, by its last frame and by what its sender last said, is set aside
 * instead of being taken for a frame of the run. A frame where the sender says the stream
 * is, while the run is elsewhere, starts a new run; the frames set aside become the stream
 * when a synchronisation packet names them or, as long as the control address the sender
 * announced has said nothing, when the run has ended.
 *
 * <p>A stream whose sender sends no synchronisation packet is timed by the arrival of its
 * frames, see {@link ArrivalTiming}; one that its sender times never is.
 *
 * <p>The listener is called with the stream's state locked, which is what keeps frames in
 * order across the two receiving threads. Nothing the owner calls waits for that lock without
 * a bound: a listener that keeps a frame must not keep the session from closing.
 */
final class AudioStreamReceiver implements Closeable, AudioPorts.Reader {
    interface Listener {
        void onAudioFrame(AudioFrame frame);
        /** What was handed over is to be discarded: told before any frame that follows. */
        void onAudioFlush();
    }

    /** How long a later frame is held back, at least, while a missing one may still arrive. */
    private static final long GAP_WAIT_NS = ResendSchedule.SHORT_WAIT_NS;
    /** No more are kept, whatever is awaited: four seconds of the shortest frames. */
    private static final int MAX_HELD_FRAMES = 512;
    private static final int MAX_RESEND_FRAMES = ResendRequests.MAX_FRAMES;
    /**
     * Frames kept while nothing times them: a second of the shortest frames a sender uses,
     * twice over. Past that the oldest goes out untimed for each that comes, so a late packet
     * still times the newest and a sender that sends none still gets them out.
     */
    private static final int MAX_UNTIMED_FRAMES = 256;
    /**
     * How far from the stream's place a frame's timestamp may lie. A frame is due within the
     * longest latency a sender announces, 7.5 s, of the sample it last said to be due, so
     * one further than this could not be played even if it were the stream's.
     */
    private static final long FOREIGN_SECONDS = 20;
    /** Two seconds of each of two streams that both send the shortest frames. */
    private static final int MAX_SET_ASIDE = 512;
    /** A run that got no frame for this long, while other frames keep coming, has ended. */
    private static final long RUN_OVER_NS = 200_000_000L;
    private static final long CLOSE_WAIT_MS = 2_000;
    /** Many frame durations, yet short for the sender, whose FLUSH is answered after it. */
    private static final long FLUSH_WAIT_MS = 200;

    private final AudioPorts ports;
    private final AudioFormat format;
    private final StreamKeys.AudioCipher cipher;
    private final SenderDatagrams fromSender;
    /** Where the sender said its control packets come from, or null. */
    private final SocketAddress announcedControl;
    private final SenderClock clock;
    private final Listener out;
    private final ReceiverLog log;
    private final LongSupplier nanoTime;
    /** Set by {@link #flush}; whoever holds the state next forgets the run in flight. */
    private volatile boolean flushRequested;
    private volatile FlushPoint flushPoint;

    /** Guards the fields below, down to the counters. */
    private final ReentrantLock state = new ReentrantLock();
    /** Frames received ahead of {@link #nextSequence}, by extended sequence number. */
    private final TreeMap<Long, Held> held = new TreeMap<>();
    private long nextSequence = -1;
    private long highestSequence = -1;
    private long lastPosition = Long.MIN_VALUE;
    /** Asks for the missing frames, and tells until when each is worth the wait. */
    private final ResendRequests resends;

    /** Timestamp and arrival of the last frame that was the run's; unknown before one. */
    private boolean runKnown;
    private long runTimestamp;
    private long runArrivalNs;
    /** Frames that are not the run's, oldest first. */
    private final ArrayDeque<Incoming> aside = new ArrayDeque<>();
    /** A synchronisation packet came from {@link #announcedControl}: only those count now. */
    private boolean announcedSpoke;

    private boolean synced;
    /** Frames received in order while {@link #synced} is false, oldest first. */
    private final ArrayDeque<Held> untimed = new ArrayDeque<>();
    private final LastSync lastSync;
    private final ArrivalTiming arrivals;
    private final SoundSinceFlush sinceFlush;

    private int syncPackets;

    /** Read without the state: the owner logs them while a listener may be holding a frame. */
    private final AtomicLong framesReceived = new AtomicLong();
    private final AtomicLong framesLost = new AtomicLong();
    private final AtomicLong framesRecovered = new AtomicLong();

    /** A frame as it came, before its place in the stream is known. */
    private static final class Incoming {
        final int sequence16;
        final long timestamp;
        final byte[] payload;
        final long arrival;
        final boolean resent;

        Incoming(int sequence16, long timestamp, byte[] payload, long arrival, boolean resent) {
            this.sequence16 = sequence16;
            this.timestamp = timestamp;
            this.payload = payload;
            this.arrival = arrival;
            this.resent = resent;
        }
    }

    private static final class Held {
        final byte[] payload;
        final long position;
        final long arrival;

        Held(byte[] payload, long position, long arrival) {
            this.payload = payload;
            this.position = position;
            this.arrival = arrival;
        }
    }

    /**
     * {@code cipher} is null for a stream sent in clear; {@code peer} is the address of the
     * sender's connection, null for any ({@link SenderDatagrams}); {@code nanoTime} is the
     * clock the two ports tell their arrivals by, {@link System#nanoTime()}.
     */
    AudioStreamReceiver(DatagramSocket data, DatagramSocket control, AudioFormat format,
            StreamKeys.AudioCipher cipher, InetAddress peer, SocketAddress senderControl,
            SenderClock clock, ArrivalTiming arrivals, Listener out, Runnable activity,
            ReceiverLog log, ServingThreads threads, LongSupplier nanoTime) {
        this.nanoTime = nanoTime;
        this.format = format;
        this.cipher = cipher;
        this.fromSender = new SenderDatagrams(peer, log);
        this.announcedControl = senderControl;
        this.resends = new ResendRequests(control, clock, senderControl);
        this.clock = clock;
        this.arrivals = arrivals;
        this.lastSync = new LastSync(format.sampleRate);
        this.sinceFlush = new SoundSinceFlush(FOREIGN_SECONDS * format.sampleRate);
        this.out = out;
        this.log = log;
        this.ports = new AudioPorts(data, control, fromSender, this, activity, log, threads);
    }

    void start() { ports.start(); }

    int dataPort() { return ports.dataPort(); }
    int controlPort() { return ports.controlPort(); }

    /**
     * Forgets everything in flight; the next frame at or past {@code point}, where the sender
     * said the sound goes on, starts a new run, which the last synchronisation packet times if
     * that frame confirms it ({@link LastSync}). When this returns, no frame received before it
     * is handed over any more, and the listener was told to discard those it was, before any
     * of the new run; unless it kept one longer than {@link #FLUSH_WAIT_MS}: it is then told at
     * once without waiting, and again when it lets go of the frame and the run is forgotten.
     * A FLUSH whose point all the sound since the last one lies at or past discards nothing,
     * and tells the listener nothing ({@link SoundSinceFlush}).
     */
    void flush(FlushPoint point) {
        flushPoint = point;
        flushRequested = true;
        try {
            if (state.tryLock(FLUSH_WAIT_MS, TimeUnit.MILLISECONDS)) {
                try {
                    forgetRunIfAsked();
                } finally {
                    state.unlock();
                }
                return;
            }
        } catch (InterruptedException hurried) {
            Thread.currentThread().interrupt();
        }
        sinceFlush.listenerToldAtOnce();
        out.onAudioFlush();
    }

    private void forgetRunIfAsked() {
        if (!flushRequested) return;
        flushRequested = false;
        if (sinceFlush.keepsAll(flushPoint, log)) return;
        endRun();
        aside.clear();
        lastSync.flushed(synced, flushPoint);
        synced = false;
        out.onAudioFlush();
    }

    /** The next frame taken starts a new run; what the sender said last still holds. */
    private void endRun() {
        sinceFlush.runEnded();
        held.clear();
        untimed.clear();
        nextSequence = -1;
        highestSequence = -1;
        resends.runEnded();
        arrivals.runEnded();
        lastPosition = Long.MIN_VALUE;
        runKnown = false;
    }

    /**
     * Takes the state for a receiving thread and applies a pending flush. False when the
     * stream was closed meanwhile: the thread then has nothing left to do, and it must not
     * wait behind a listener that never returns.
     */
    private boolean enter() {
        try {
            state.lockInterruptibly();
        } catch (InterruptedException closing) {
            return false;
        }
        if (ports.closed()) {
            state.unlock();
            return false;
        }
        forgetRunIfAsked();
        return true;
    }

    /** True when the frames in hand must not be handed over any more. */
    private boolean dropping() {
        return ports.closed() || flushRequested;
    }

    String statistics() {
        return framesReceived + " frames, " + framesRecovered + " recovered, " + framesLost
                + " lost; " + resends.statistics() + fromSender.statistics();
    }

    /**
     * A synchronisation packet says which sample is due at which instant of the sender's
     * clock: bytes 4-7 hold that sample's timestamp, bytes 8-15 the instant.
     *
     * <p>One that comes from the control address the sender announced is the sender's word,
     * and once it has spoken no other is listened to. Until then any is believed, as it must
     * be through a relay that sends from an address of its own, unless it sides with the
     * frames set aside against the run: it is then the other stream's.
     */
    @Override public void onSync(byte[] packet, SocketAddress source, long arrival) {
        if (!enter()) return;
        try {
            long timestamp = RtpNumbers.bigEndian32(packet, 4);
            boolean announced = source.equals(announcedControl);
            boolean elsewhere = runKnown && far(timestamp, runTimestamp);
            if (!announced && (announcedSpoke || elsewhere && isAnySetAsideNear(timestamp))) {
                return;
            }
            if (announced) announcedSpoke = true;
            // Missing frames are asked for where the sender's control packets come from.
            resends.sender(source);
            if (elsewhere) endRun();
            // The instant comes in the same form as a timing reply, counted from 1900.
            lastSync.take(timestamp, NtpTime.timingToMediaNanos(NtpTime.get(packet, 8)),
                    RtpNumbers.bigEndian32(packet, 16), arrival);
            synced = true;
            arrivals.synced();
            handOverUntimed();
            takeSetAsideNear(timestamp);
            if (syncPackets++ < 4) {
                long aheadMs = (clock.toLocalNanoTime(lastSync.dueSenderNs())
                        - nanoTime.getAsLong()) / 1_000_000L;
                log.info("Audio sync: sample " + timestamp + " due in " + aheadMs
                        + " ms, next sample sent " + RtpNumbers.bigEndian32(packet, 16));
            }
        } finally {
            state.unlock();
        }
    }

    @Override public void onFrame(byte[] packet, int offset, int length, long arrival,
            boolean resent) {
        if (!enter()) return;
        try {
            int sequence16 = (packet[offset + 2] & 0xff) << 8 | (packet[offset + 3] & 0xff);
            long timestamp = RtpNumbers.bigEndian32(packet, offset + 4);
            byte[] payload;
            try {
                int bodyOffset = offset + AudioPorts.RTP_HEADER_BYTES;
                int bodyLength = length - AudioPorts.RTP_HEADER_BYTES;
                if (cipher != null) {
                    payload = cipher.decrypt(packet, bodyOffset, bodyLength);
                } else {
                    payload = new byte[bodyLength];
                    System.arraycopy(packet, bodyOffset, payload, 0, bodyLength);
                }
            } catch (GeneralSecurityException failure) {
                // Not a frame of this stream: it must not even say where the stream starts.
                return;
            }
            place(new Incoming(sequence16, timestamp, payload, arrival, resent));
        } finally {
            state.unlock();
        }
    }

    /**
     * Decides what a frame is to the stream by its timestamp. Before the point the last FLUSH
     * named, it is let go: the sender asked to discard it. Near the last frame of the run it
     * is the run's: a sender may stop counting samples while it sends nothing. Near the
     * sample the sender's last synchronisation leads to by now, while the run is elsewhere,
     * it starts a new run: the old one was another stream's, or the sender moved on. Far
     * from both it is set aside.
     */
    private void place(Incoming frame) {
        if (lastSync.discards(frame.timestamp)) return;
        if (runKnown && !far(frame.timestamp, runTimestamp) || !runKnown && !synced) {
            holdFrame(frame);
            return;
        }
        if (synced && !far(frame.timestamp, lastSync.timestampBy(frame.arrival))) {
            endRun();
            holdFrame(frame);
            return;
        }
        if (aside.size() == MAX_SET_ASIDE) aside.poll();
        aside.add(frame);
        // Without the sender's word on it, the frames set aside are the stream once the run
        // has stopped: what started the run was the end of another stream. They wait for a
        // synchronisation of their own.
        boolean runOver = !runKnown || frame.arrival - runArrivalNs > RUN_OVER_NS;
        if (!announcedSpoke && runOver) {
            endRun();
            synced = false;
            lastSync.disown();
            takeSetAsideNear(frame.timestamp);
        }
    }

    /** Whether two 32-bit timestamps are further apart than one stream ever has them. */
    private boolean far(long timestamp, long other) {
        return Math.abs((long) (int) (timestamp - other)) > FOREIGN_SECONDS * format.sampleRate;
    }

    private boolean isAnySetAsideNear(long timestamp) {
        for (Incoming frame : aside) {
            if (!far(frame.timestamp, timestamp)) return true;
        }
        return false;
    }

    /** Takes the frames set aside near {@code timestamp} into the run; the others stay. */
    private void takeSetAsideNear(long timestamp) {
        if (aside.isEmpty()) return;
        Incoming[] frames = aside.toArray(new Incoming[0]);
        aside.clear();
        for (Incoming frame : frames) {
            if (far(frame.timestamp, timestamp)) {
                aside.add(frame);
            } else {
                holdFrame(frame);
            }
        }
    }

    private void holdFrame(Incoming frame) {
        long arrival = frame.arrival;
        runKnown = true;
        runTimestamp = frame.timestamp;
        runArrivalNs = arrival;
        long sequence = highestSequence < 0 ? frame.sequence16
                : RtpNumbers.extend(frame.sequence16, highestSequence, 16);
        long position = lastPosition == Long.MIN_VALUE ? frame.timestamp
                : RtpNumbers.extend(frame.timestamp, lastPosition, 32);
        if (nextSequence < 0) nextSequence = sequence;
        boolean taken = sequence >= nextSequence && !held.containsKey(sequence);
        // A frame sent again shows a sender that answers, even one that is of no use by now.
        if (frame.resent) resends.sentAgain(taken);
        if (!taken) return;
        sinceFlush.taken(frame.sequence16, frame.timestamp);
        framesReceived.incrementAndGet();
        if (frame.resent) framesRecovered.incrementAndGet();
        resends.arrived(sequence, frame.resent);
        // A frame set aside for a while is taken long after it arrived: requests go by now.
        long now = nanoTime.getAsLong();
        if (sequence > highestSequence) newestArrived(position, arrival);
        // Whatever this frame jumped over is asked for at once, wherever it lies in the line.
        long jumped = highestSequence < 0 ? 0 : sequence - highestSequence - 1;
        if (jumped > 0) {
            long firstPosition = position - jumped * format.samplesPerFrame;
            resends.missed(highestSequence + 1, jumped,
                    dueNs(firstPosition),
                    format.samplesPerFrame * 1_000_000_000L / format.sampleRate, now);
        }
        if (sequence > highestSequence) highestSequence = sequence;
        held.put(sequence, new Held(frame.payload, position, arrival));
        deliverInOrder();
        giveUpOverdueGaps(arrival);
        if (!dropping()) resends.sendDue(now);
    }

    /**
     * Tells {@link #arrivals} of the newest frame: what times it, or what lead it shows. One
     * that was sent again is never the newest, and its arrival would tell of the request.
     */
    private void newestArrived(long position, long arrival) {
        if (!synced) {
            arrivals.arrived(position, arrival);
        } else if (clock.known()) {
            arrivals.arrivedTimed(dueNs(position), arrival);
        }
    }

    /** The local instant a sample is due at, or {@link ResendSchedule#DUE_UNKNOWN}. */
    private long dueNs(long position) {
        if (!synced) return arrivals.dueNs(position);
        return clock.known() ? clock.toLocalNanoTime(lastSync.senderNs(position))
                : ResendSchedule.DUE_UNKNOWN;
    }

    /**
     * Bounds the wait for a missing frame, and asks for it again when that is due. It runs
     * after every frame as well as when the data port is idle: a stream that keeps flowing
     * past a hole must not postpone the moment the hole is given up. The wait of a missing
     * frame counts from the instant it was missed, not from the one it reaches the head of
     * the line at: holes that come faster than their wait is long would hold the frames
     * behind them back longer and longer.
     */
    @Override public void onDataIdle(long now) {
        if (!enter()) return;
        try {
            giveUpOverdueGaps(now);
            if (!dropping()) resends.sendDue(now);
            if (!dropping() && !synced && arrivals.timesWithoutMore(now)) {
                handOverUntimed();
            }
        } finally {
            state.unlock();
        }
    }

    private void giveUpOverdueGaps(long now) {
        while (!dropping() && !held.isEmpty()) {
            long untilNs = resends.waitedUntilNs(nextSequence, now);
            // A hole nobody follows was seen when the frame behind it came, at the latest.
            if (untilNs == ResendSchedule.NOT_AWAITED) {
                untilNs = held.firstEntry().getValue().arrival + GAP_WAIT_NS;
            }
            boolean full = held.size() > MAX_HELD_FRAMES;
            if (now - untilNs <= 0 && !full) return;
            // Room is made by the whole hole. A wait that is over ends for the frames it
            // is over for: those behind them in the hole are due later, and still awaited.
            long firstHeld = held.firstKey();
            skipGap(full ? firstHeld : resends.firstWorthTheWait(nextSequence, firstHeld, now));
        }
    }

    /**
     * Gives up on the missing frames before {@code end}, which is the first held frame or
     * a missing one before it. Their places are handed over empty, unless there are more
     * of them than one request names: so many given up at once, that nothing came to
     * fill, are taken for a sender that started a new run further on, and filling them
     * would hold the output back by their whole length.
     */
    private void skipGap(long end) {
        long missing = end - nextSequence;
        long endPosition = held.firstEntry().getValue().position
                - (held.firstKey() - end) * format.samplesPerFrame;
        if (missing > MAX_RESEND_FRAMES) missing = 0;
        for (long i = 0; i < missing && !dropping(); i++) {
            long position = endPosition - (missing - i) * format.samplesPerFrame;
            framesLost.incrementAndGet();
            emit(null, position, nanoTime.getAsLong());
        }
        nextSequence = end;
        deliverInOrder();
    }

    private void deliverInOrder() {
        Held next;
        while (!dropping() && (next = held.remove(nextSequence)) != null) {
            nextSequence++;
            emit(next.payload, next.position, next.arrival);
        }
        resends.doneBefore(nextSequence);
    }

    private void emit(byte[] payload, long position, long arrival) {
        lastPosition = position;
        if (!synced && payload != null && lastSync.awaitsFrame()) {
            synced = lastSync.confirmedBy(position, arrival, log);
        }
        if (!synced) {
            // A sender starts, or resumes after a pause, up to a second before the packet that
            // says when its samples are due. These frames wait for it rather than go out
            // untimed: an output that cannot place them would drop the start of every song.
            untimed.add(new Held(payload, position, arrival));
            if (arrivals.times(nanoTime.getAsLong())) {
                handOverUntimed();
            } else if (untimed.size() > MAX_UNTIMED_FRAMES) {
                Held oldest = untimed.poll();
                handOver(oldest.payload, oldest.position, oldest.arrival);
            }
            return;
        }
        handOver(payload, position, arrival);
    }

    /** Hands over the frames kept until something times them. */
    private void handOverUntimed() {
        Held next;
        while ((next = untimed.poll()) != null) handOver(next.payload, next.position, next.arrival);
    }

    private void handOver(byte[] payload, long position, long arrival) {
        long senderNs = synced ? lastSync.senderNs(position) : arrivals.senderNs(position);
        out.onAudioFrame(new AudioFrame(payload, position, senderNs, arrival));
    }

    /**
     * Stops the stream. When this returns no frame is being handed over and none will be, so
     * the owner can tell the output that the stream is closed. A listener that keeps a frame
     * is interrupted; one that still does not return is waited for {@link #CLOSE_WAIT_MS} at
     * most, and whatever it lets go of later is the last frame it gets.
     */
    @Override public void close() { ports.close(CLOSE_WAIT_MS); }
}
