package tv.mooncast.receiver.airplay;

import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import tv.mooncast.receiver.net.ServingThreads;

/** Real RTP sequencing and first-sync buffering driven without receiving threads or a device. */
public final class SynchronizedMusicStream implements AutoCloseable {
    private final DatagramSocket data = new DatagramSocket();
    private final DatagramSocket control = new DatagramSocket();
    private final AudioStreamReceiver receiver;
    private final LongSupplier time;
    private int received;
    private int delivered;
    private AudioFrame first;

    public SynchronizedMusicStream(AudioFormat format, SenderClock clock, LongSupplier time,
            Consumer<AudioFrame> out) throws Exception {
        this.time = time;
        receiver = new AudioStreamReceiver(data, control, format, null,
                InetAddress.getLoopbackAddress(), null, clock,
                new ArrivalTiming(format, clock, new SoundLead(), SoundLead.ASSUMED_NS,
                        () -> false, ReceiverLog.NONE),
                new AudioStreamReceiver.Listener() {
                    @Override public void onAudioFrame(AudioFrame frame) {
                        delivered++;
                        out.accept(frame);
                    }
                    @Override public void onAudioFlush() {
                        throw new AssertionError("unexpected receiver flush");
                    }
                }, () -> {}, ReceiverLog.NONE,
                new ServingThreads((message, failure) -> {}, () -> {}), time);
    }

    public void frame(AudioFrame frame) {
        if (first == null) first = frame;
        byte[] packet = new byte[12 + frame.payload.length];
        packet[0] = (byte) 0x80;
        packet[1] = 0x60;
        packet[2] = (byte) (received >>> 8);
        packet[3] = (byte) received;
        put32(packet, 4, frame.samplePosition);
        System.arraycopy(frame.payload, 0, packet, 12, frame.payload.length);
        received++;
        receiver.onFrame(packet, 0, packet.length, time.getAsLong(), false);
    }

    public void firstSync() {
        if (first == null) throw new AssertionError("sync needs an anchor frame");
        byte[] packet = new byte[20];
        put32(packet, 4, first.samplePosition);
        NtpTime.put(packet, 8, NtpTime.fromNanos(first.senderTimeNs));
        put32(packet, 16, first.samplePosition + (long) received * 352);
        receiver.onSync(packet, new InetSocketAddress(InetAddress.getLoopbackAddress(), 1),
                time.getAsLong());
    }

    public int received() { return received; }
    public int delivered() { return delivered; }

    private static void put32(byte[] bytes, int offset, long value) {
        for (int i = 0; i < 4; i++) bytes[offset + i] = (byte) (value >>> (24 - i * 8));
    }

    @Override public void close() {
        data.close();
        control.close();
    }
}
