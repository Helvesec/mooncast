package tv.mooncast.receiver.airplay;

import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import tv.mooncast.receiver.net.ServingThreads;

/**
 * A stream of music without any synchronisation packet, as its ports tell the receiver of it:
 * the real timing of its frames, on the clock of a test.
 */
public final class ArrivalTimedSound implements AutoCloseable {
    public static final int RATE = 44_100;
    public static final int SAMPLES = 352;

    private final DatagramSocket data = new DatagramSocket();
    private final DatagramSocket control = new DatagramSocket();
    private final LongSupplier nanoTime;
    private final AudioStreamReceiver receiver;

    public ArrivalTimedSound(SenderClock clock, LongSupplier nanoTime, Consumer<AudioFrame> out,
            Runnable flushed) throws Exception {
        this.nanoTime = nanoTime;
        InetAddress local = InetAddress.getLoopbackAddress();
        receiver = new AudioStreamReceiver(data, control, format(), null, local, null, clock,
                new ArrivalTiming(format(), clock, new SoundLead(), SoundLead.ASSUMED_NS,
                        () -> false, ReceiverLog.NONE),
                new AudioStreamReceiver.Listener() {
                    @Override public void onAudioFrame(AudioFrame frame) { out.accept(frame); }
                    @Override public void onAudioFlush() { flushed.run(); }
                }, () -> { }, ReceiverLog.NONE,
                new ServingThreads((line, fault) -> { }, () -> { }), nanoTime);
    }

    public static AudioFormat format() {
        return new AudioFormat(AudioFormat.Codec.ALAC, RATE, 2, SAMPLES);
    }

    /** Frame {@code number} comes now; its first sample is {@code number} times a frame. */
    public void frame(int number) {
        byte[] packet = new byte[16];
        packet[0] = (byte) 0x80;
        packet[1] = 0x60;
        packet[2] = (byte) (number >> 8);
        packet[3] = (byte) number;
        long timestamp = (long) number * SAMPLES;
        for (int i = 0; i < 4; i++) packet[4 + i] = (byte) (timestamp >>> (24 - 8 * i));
        receiver.onFrame(packet, 0, packet.length, nanoTime.getAsLong(), false);
    }

    /** The sender asks to discard what comes before frame {@code number}. */
    public void flush(int number) {
        receiver.flush(FlushPoint.at((long) number * SAMPLES, number));
    }

    @Override public void close() {
        data.close();
        control.close();
    }
}
