package tv.mooncast.receiver.airplay;

import java.io.Closeable;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import tv.mooncast.receiver.net.ServingThreads;

/**
 * Measures the sender's clock: the receiver asks, the sender answers with its receive and send
 * times, and the round trip gives the offset between the two clocks. A request is sent every
 * few seconds for the whole session, so drift between the clocks is followed.
 *
 * <p>Senders answer one of two request layouts on their timing port: the 32-byte layout of
 * the audio protocol, or a plain 48-byte NTP request. Both are tried until one is answered.
 */
final class TimingClient implements Closeable {
    private static final long PERIOD_NS = 2_000_000_000L;
    private static final long FAST_PERIOD_NS = 250_000_000L;
    private static final int FAST_PROBES = 6;
    private static final int COMPACT_BYTES = 32;
    private static final int NTP_BYTES = 48;
    /** Local times travel as offsets from this instant, so they stay small and positive. */
    private static final long LOCAL_EPOCH = System.nanoTime() - 1_000_000_000L;

    private final DatagramSocket socket;
    private final InetSocketAddress sender;
    private final SenderClock clock;
    private final Runnable activity;
    private final ReceiverLog log;
    private final Thread thread;
    private volatile boolean closed;
    /** Layout the sender answers: 0 until known, then {@link #COMPACT_BYTES} or {@link #NTP_BYTES}. */
    private int answeredLayout;

    TimingClient(DatagramSocket socket, InetSocketAddress sender, SenderClock clock,
            Runnable activity, ReceiverLog log, ServingThreads threads) {
        this.socket = socket;
        this.sender = sender;
        this.clock = clock;
        this.activity = activity;
        this.log = log;
        this.thread = threads.daemon("airplay-timing", this::run);
    }

    void start() { thread.start(); }

    int port() { return socket.getLocalPort(); }

    private void run() {
        byte[] buffer = new byte[128];
        long compactStamp = 0;
        long compactSentNs = 0;
        long ntpStamp = 0;
        long ntpSentNs = 0;
        long nextSendNs = System.nanoTime();
        int sent = 0;
        try {
            while (!closed) {
                long now = System.nanoTime();
                if (now >= nextSendNs) {
                    if (answeredLayout != NTP_BYTES) {
                        byte[] request = new byte[COMPACT_BYTES];
                        request[0] = (byte) 0x80;
                        request[1] = (byte) 0xd2;
                        request[3] = 0x07;
                        compactSentNs = System.nanoTime();
                        compactStamp = NtpTime.fromNanos(compactSentNs - LOCAL_EPOCH);
                        NtpTime.put(request, 24, compactStamp);
                        socket.send(new DatagramPacket(request, request.length, sender));
                    }
                    if (answeredLayout != COMPACT_BYTES) {
                        byte[] request = new byte[NTP_BYTES];
                        request[0] = 0x23;
                        ntpSentNs = System.nanoTime();
                        ntpStamp = NtpTime.fromNanos(ntpSentNs - LOCAL_EPOCH);
                        NtpTime.put(request, 40, ntpStamp);
                        socket.send(new DatagramPacket(request, request.length, sender));
                    }
                    sent++;
                    nextSendNs = now + (sent < FAST_PROBES ? FAST_PERIOD_NS : PERIOD_NS);
                }
                long waitMs = Math.max(1, (nextSendNs - System.nanoTime()) / 1_000_000L);
                socket.setSoTimeout((int) Math.min(waitMs, 500));
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                try {
                    socket.receive(packet);
                } catch (SocketTimeoutException idle) {
                    continue;
                }
                long receivedNs = System.nanoTime();
                int length = packet.getLength();
                if (length == COMPACT_BYTES && (buffer[1] & 0x7f) == 0x53
                        && compactStamp != 0 && NtpTime.get(buffer, 8) == compactStamp) {
                    compactStamp = 0;
                    accept(COMPACT_BYTES, compactSentNs, NtpTime.get(buffer, 16),
                            NtpTime.get(buffer, 24), receivedNs);
                } else if (length == NTP_BYTES && (buffer[0] & 0x07) == 4
                        && ntpStamp != 0 && NtpTime.get(buffer, 24) == ntpStamp) {
                    ntpStamp = 0;
                    accept(NTP_BYTES, ntpSentNs, NtpTime.get(buffer, 32),
                            NtpTime.get(buffer, 40), receivedNs);
                }
            }
        } catch (IOException failure) {
            if (!closed) log.warn("Timing exchange stopped", failure);
        } finally {
            socket.close();
        }
    }

    private void accept(int layout, long sentNs, long senderReceive, long senderSend,
            long receivedNs) {
        if (answeredLayout == 0) {
            answeredLayout = layout;
            log.info("Sender clock measured (" + layout + "-byte timing replies)");
        }
        clock.onExchange(sentNs, NtpTime.timingToMediaNanos(senderReceive),
                NtpTime.timingToMediaNanos(senderSend), receivedNs);
        activity.run();
    }

    @Override public void close() {
        closed = true;
        socket.close();
    }
}
