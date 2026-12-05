package tv.mooncast.receiver.harness;

import java.io.Closeable;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

/**
 * Sends the audio stream: one RTP datagram per frame of 352 samples of 16-bit big-endian
 * interleaved PCM, as it is or wrapped as Apple Lossless, at the pace of the samples or in
 * bursts. A second socket, the control port, carries a synchronisation packet every second
 * (which sample is due at which instant of the sender's clock) and answers the receiver's
 * requests for frames it missed.
 *
 * <p>The stream is either that tone, once {@link #start} is called, or frames and
 * synchronisation packets a caller hands over one by one ({@link #sendFrame},
 * {@link #sendSync}); never both.
 */
public final class AudioSender implements Closeable {
    private static final long TIMING_EPOCH_SECONDS = 2_208_988_800L;
    private static final int RTP_HEADER_BYTES = 12;
    private static final int HISTORY = 1024;

    private final DatagramSocket data;
    private final DatagramSocket control;
    private final FakeClock clock;
    private final int sampleRate;
    /** Frames of the tone between two synchronisation packets: one second of them. */
    private final int syncPeriodFrames;
    private final int firstSequence;
    private final long firstPosition;
    private final long latencyNs;
    private final AudioLoss loss;
    private final boolean alac;
    private final int burstFrames;
    private final long firstSyncFrame;
    private final ArrivalDelay hold;
    /** Packets by sequence number modulo {@link #HISTORY}, kept to be sent again. */
    private final byte[][] history = new byte[HISTORY][];
    private final AtomicLong framesSent = new AtomicLong();
    private final AtomicLong framesLost = new AtomicLong();
    private final AtomicLong resendRequests = new AtomicLong();
    private final AtomicLong framesResent = new AtomicLong();
    private final AtomicLong requestsUnanswered = new AtomicLong();
    /** Sequence numbers the receiver asked for once; only the control thread reads it. */
    private final java.util.BitSet askedOnce = new java.util.BitSet(1 << 16);
    private final AtomicLong framesLate = new AtomicLong();
    private final CountDownLatch finished = new CountDownLatch(1);
    private Thread sender;
    private Thread responder;
    private volatile InetSocketAddress receiverData;
    private volatile InetSocketAddress receiverControl;
    private volatile long startLocalNs;
    private volatile boolean closed;

    /**
     * @param sampleRate samples a second of the tone, which paces its frames
     * @param firstSequence RTP sequence number of the first frame, 0 to 65535
     * @param firstTimestamp RTP timestamp of the first frame, 0 to 2^32 - 1
     * @param latencyNs how long after it is sent a sample is due
     * @param alac wraps each frame as Apple Lossless instead of sending the PCM as it is
     * @param burstFrames frames sent in one go, the following ones ahead of their pace; 1
     *        sends each frame when its turn comes
     * @param firstSyncFrame the frame the first synchronisation packet goes out with; the
     *        frames before it reach the receiver without a word on when they are due; that of
     *        {@link Long#MAX_VALUE}, all of them do
     * @param hold how much later than its turn each frame leaves; when it is due does not
     *        change, so a frame held back comes that much closer to its deadline
     */
    AudioSender(InetAddress local, FakeClock clock, int sampleRate, int firstSequence,
            long firstTimestamp, long latencyNs, AudioLoss loss, boolean alac, int burstFrames,
            long firstSyncFrame, ArrivalDelay hold) throws IOException {
        this.data = new DatagramSocket(new InetSocketAddress(local, 0));
        this.control = new DatagramSocket(new InetSocketAddress(local, 0));
        this.clock = clock;
        this.sampleRate = sampleRate;
        this.syncPeriodFrames = sampleRate / AudioTone.SAMPLES_PER_FRAME;
        this.firstSequence = firstSequence & 0xffff;
        this.firstPosition = firstTimestamp & 0xffffffffL;
        this.latencyNs = latencyNs;
        this.loss = loss;
        this.alac = alac;
        this.burstFrames = Math.max(1, burstFrames);
        this.firstSyncFrame = Math.max(0, firstSyncFrame);
        this.hold = hold;
    }

    /** The port the receiver sends its resend requests to; announced in the stream's SETUP. */
    int controlPort() { return control.getLocalPort(); }

    /**
     * Takes the ports the receiver opened for the stream, and starts answering its requests
     * for frames it missed. Frames go out once {@link #start} is called, or one by one.
     */
    synchronized void open(InetSocketAddress receiverData, InetSocketAddress receiverControl) {
        if (responder != null) throw new IllegalStateException("Audio stream already open");
        this.receiverData = receiverData;
        this.receiverControl = receiverControl;
        responder = new Thread(this::answerResendRequests, "sender-audio-control");
        responder.setDaemon(true);
        responder.start();
    }

    /** Starts sending {@code frameCount} frames of the tone to the ports the receiver opened. */
    synchronized void start(long frameCount) {
        if (responder == null) throw new IllegalStateException("Audio stream not open");
        if (sender != null) throw new IllegalStateException("Audio stream already started");
        sender = new Thread(() -> send(frameCount), "sender-audio");
        sender.setDaemon(true);
        sender.start();
    }

    /**
     * Refuses, once a frame may have left, what has to come before the first: a FLUSH that
     * names the next frame names the first one only then. Sent once a burst has left, it names
     * the frame after it, and asks the receiver to discard the burst.
     */
    public synchronized void refuseOnceStarted(String what) {
        if (sender != null || framesSent.get() > 0) {
            throw new IllegalStateException(what + " goes before the first frame");
        }
    }

    /**
     * Sends one frame made elsewhere, for a caller that paces the stream itself instead of
     * calling {@link #start}: a frame of a recorded session, in whatever encoding the stream
     * was announced with. The frame is kept to be sent again if the receiver asks for it.
     *
     * @param sequence RTP sequence number; one left out is a frame the receiver sees as lost
     * @param position position of the frame's first sample; its low 32 bits travel
     * @param first true for the first frame of the stream, which a sender marks
     */
    public void sendFrame(int sequence, long position, byte[] payload, boolean first)
            throws IOException {
        byte[] packet = framePacket(sequence, position, payload, first);
        synchronized (history) {
            history[Wire.bigEndian16(packet, 2) % HISTORY] = packet;
        }
        data.send(new DatagramPacket(packet, packet.length, target(receiverData)));
        framesSent.incrementAndGet();
    }

    /**
     * Sends one synchronisation packet, for a caller that paces the stream itself: the
     * sample at {@code position} is due when the sender's clock reads {@code dueSenderNs}.
     *
     * @param first true for the first such packet of the stream, which a sender marks
     */
    public void sendSync(long position, long dueSenderNs, boolean first) throws IOException {
        byte[] sync = syncPacket(position, dueSenderNs, first);
        control.send(new DatagramPacket(sync, sync.length, target(receiverControl)));
    }

    private static InetSocketAddress target(InetSocketAddress address) throws IOException {
        if (address == null) throw new IOException("The audio stream is not open");
        return address;
    }

    /**
     * Position of the first sample of frame {@code index}, counted without wrapping from the
     * first timestamp: what a receiver reports as the frame's sample position.
     */
    public long positionOfFrame(long index) {
        return firstPosition + index * AudioTone.SAMPLES_PER_FRAME;
    }

    /**
     * Where the sound goes on from now, in the form of an {@code RTP-Info} header: the
     * sequence number and the timestamp of the next frame, which an iPhone's FLUSH names.
     */
    public String nextFrameInfo() {
        long next = framesSent.get();
        return "seq=" + ((firstSequence + next) & 0xffff) + ";rtptime="
                + (positionOfFrame(next) & 0xffffffffL);
    }

    /** The instant of the sender's clock at which the sample at {@code position} is due. */
    public long dueSenderNs(long position) {
        return clock.at(dueLocalNs((position - firstPosition) / AudioTone.SAMPLES_PER_FRAME))
                + latencyNs + (position - firstPosition) % AudioTone.SAMPLES_PER_FRAME
                        * 1_000_000_000L / sampleRate;
    }

    public long framesSent() { return framesSent.get(); }
    /** Frames withheld by the {@link AudioLoss} in force. */
    public long framesLost() { return framesLost.get(); }
    public long resendRequests() { return resendRequests.get(); }
    public long framesResent() { return framesResent.get(); }
    /** Frames named by a request that brought them nothing: the first one for each. */
    public long requestsUnanswered() { return requestsUnanswered.get(); }
    /** Withheld frames whose original was sent after all, late. */
    public long framesLate() { return framesLate.get(); }

    /** Waits until every frame is sent; false on timeout. */
    public boolean awaitFinished(long timeoutMs) throws InterruptedException {
        return finished.await(timeoutMs, TimeUnit.MILLISECONDS);
    }

    private long dueLocalNs(long frameIndex) {
        return startLocalNs
                + frameIndex * AudioTone.SAMPLES_PER_FRAME * 1_000_000_000L / sampleRate;
    }

    private void send(long frameCount) {
        startLocalNs = System.nanoTime();
        try {
            for (long frame = 0; frame < frameCount && !closed; frame++) {
                // A burst leaves when its first frame is due; the others go with it.
                long paceFrame = frame - frame % burstFrames;
                long leavesNs = dueLocalNs(paceFrame)
                        + hold.heldNs(paceFrame, dueLocalNs(paceFrame) - startLocalNs);
                long waitNs;
                while (!closed && (waitNs = leavesNs - System.nanoTime()) > 0) {
                    LockSupport.parkNanos(waitNs);
                }
                if (frame >= firstSyncFrame
                        && (frame - firstSyncFrame) % syncPeriodFrames == 0) {
                    byte[] sync = syncPacket(positionOfFrame(frame),
                            clock.at(dueLocalNs(frame)) + latencyNs, frame == firstSyncFrame);
                    control.send(new DatagramPacket(sync, sync.length, receiverControl));
                }
                byte[] packet = framePacket(frame);
                synchronized (history) {
                    history[Wire.bigEndian16(packet, 2) % HISTORY] = packet;
                }
                if (loss.loses(frame)) {
                    framesLost.incrementAndGet();
                } else {
                    data.send(new DatagramPacket(packet, packet.length, receiverData));
                }
                framesSent.incrementAndGet();
                long overdue = frame - loss.lateness();
                if (overdue >= 0 && loss.arrivesLate(overdue)) {
                    byte[] original = framePacket(overdue);
                    data.send(new DatagramPacket(original, original.length, receiverData));
                    framesLate.incrementAndGet();
                }
            }
        } catch (IOException ended) {
            // Closing the sockets is how the stream is stopped.
        } finally {
            finished.countDown();
        }
    }

    /** Frame {@code frame} of the tone, in the encoding of this stream. */
    private byte[] framePacket(long frame) {
        long position = positionOfFrame(frame);
        byte[] payload = AudioTone.frame(position, sampleRate);
        if (alac) payload = AlacFrame.uncompressed(payload);
        return framePacket((int) (firstSequence + frame), position, payload, frame == 0);
    }

    private static byte[] framePacket(int sequence, long position, byte[] payload,
            boolean first) {
        byte[] packet = new byte[RTP_HEADER_BYTES + payload.length];
        packet[0] = (byte) 0x80;
        packet[1] = (byte) (first ? 0xe0 : 0x60);
        Wire.putBigEndian16(packet, 2, sequence & 0xffff);
        Wire.putBigEndian32(packet, 4, position);
        System.arraycopy(payload, 0, packet, RTP_HEADER_BYTES, payload.length);
        return packet;
    }

    /**
     * Ties sample positions to the clock: bytes 4-7 name a sample, bytes 8-15 the instant it
     * is due, bytes 16-19 the next sample that will be sent.
     */
    private static byte[] syncPacket(long position, long dueSenderNs, boolean first) {
        byte[] sync = new byte[20];
        sync[0] = (byte) (first ? 0x90 : 0x80);
        sync[1] = (byte) 0xd4;
        sync[3] = 0x07;
        Wire.putBigEndian32(sync, 4, position);
        // Like a timing reply, the instant counts from 1900 while frames are stamped from 1970.
        Wire.putBigEndian64(sync, 8, Wire.ntpFromNanos(dueSenderNs)
                + (TIMING_EPOCH_SECONDS << 32));
        Wire.putBigEndian32(sync, 16, position);
        return sync;
    }

    /**
     * A request names a first sequence number (bytes 4-5) and a count of frames (bytes 6-7).
     * On a network that loses first requests, a frame is sent the second time it is named.
     */
    private void answerResendRequests() {
        byte[] buffer = new byte[64];
        try {
            while (!closed) {
                DatagramPacket request = new DatagramPacket(buffer, buffer.length);
                control.receive(request);
                if (request.getLength() < 8 || (buffer[1] & 0x7f) != 0x55) continue;
                resendRequests.incrementAndGet();
                if (!loss.resendsOnRequest()) continue;
                int first = Wire.bigEndian16(buffer, 4);
                int count = Wire.bigEndian16(buffer, 6);
                for (int i = 0; i < count; i++) {
                    int sequence = (first + i) & 0xffff;
                    byte[] original;
                    synchronized (history) {
                        original = history[sequence % HISTORY];
                    }
                    if (original == null || Wire.bigEndian16(original, 2) != sequence) continue;
                    if (loss.losesFirstRequest() && !askedOnce.get(sequence)) {
                        askedOnce.set(sequence);
                        requestsUnanswered.incrementAndGet();
                        continue;
                    }
                    // A resent frame is the original datagram behind a four-byte header.
                    byte[] resent = new byte[4 + original.length];
                    resent[0] = (byte) 0x80;
                    resent[1] = (byte) 0xd6;
                    resent[3] = 0x01;
                    System.arraycopy(original, 0, resent, 4, original.length);
                    control.send(new DatagramPacket(resent, resent.length,
                            request.getSocketAddress()));
                    framesResent.incrementAndGet();
                }
            }
        } catch (IOException ended) {
            // Closing the sockets is how the stream is stopped.
        }
    }

    @Override public void close() {
        closed = true;
        data.close();
        control.close();
        Thread running;
        synchronized (this) {
            running = sender;
        }
        if (running != null) LockSupport.unpark(running);
    }
}
