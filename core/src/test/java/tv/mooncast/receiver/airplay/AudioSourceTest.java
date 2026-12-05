package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;

import java.io.Closeable;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

/** Whose datagrams an audio stream takes, by the address they come from. */
public final class AudioSourceTest {
    private static final int SAMPLES = 352;
    /** The address of the control connection, and others. */
    private static final String SENDER = "2001:db8:1:2::37";
    private static final String SAME_PREFIX = "2001:db8:1:2:a8bb:ccff:fedd:eeff";
    private static final String OTHER_PREFIX = "2001:db8:1:3::37";
    private static final String IPV4 = "192.168.7.37";
    private static final String PLAIN_STATISTICS = " frames, 0 recovered, 0 lost; "
            + "0 recovered after more than one request, 0 requests, 0 sent again to no use";

    @Rule public final Timeout limit = Timeout.seconds(20);

    private Rig rig;

    @After public void stop() {
        if (rig != null) rig.close();
    }

    @Test public void theSoundMayComeFromAnotherAddressOfTheSender() throws Exception {
        rig = new Rig(SENDER);
        // Sample 0 is due at 5 s on the sender's clock.
        rig.sync(SENDER, 0, 5L << 32);
        for (int i = 0; i < 8; i++) rig.frame(SAME_PREFIX, i);

        List<AudioFrame> frames = rig.awaitFrames(8);
        for (int i = 0; i < 8; i++) {
            assertEquals(i, frames.get(i).payload[0]);
            assertEquals((long) i * SAMPLES, frames.get(i).samplePosition);
            assertEquals(5_000_000_000L + (long) i * SAMPLES * 1_000_000_000L / 44_100,
                    frames.get(i).senderTimeNs);
        }
        assertEquals("told once, and without an address",
                List.of("Audio stream: its datagrams come from another address of the sender "
                        + "than its connection does"), rig.sourceLines());
        assertEquals("8" + PLAIN_STATISTICS, rig.receiver.statistics());
    }

    @Test public void theSynchronisationMayComeFromAnotherAddressOfTheSender() throws Exception {
        rig = new Rig(SENDER);
        rig.frame(SENDER, 0);
        rig.sync(SAME_PREFIX, 0, 5L << 32);

        assertEquals(5_000_000_000L, rig.awaitFrames(1).get(0).senderTimeNs);
        assertEquals(1, rig.sourceLines().size());
        assertEquals("1" + PLAIN_STATISTICS, rig.receiver.statistics());
    }

    @Test public void aStreamFromTheAddressOfTheConnectionSaysNothingOfAddresses()
            throws Exception {
        rig = new Rig(SENDER);
        rig.sync(SENDER, 0, 5L << 32);
        rig.frame(SENDER, 0);
        rig.awaitFrames(1);

        assertEquals(List.of(), rig.sourceLines());
        assertEquals("1" + PLAIN_STATISTICS, rig.receiver.statistics());
    }

    @Test public void datagramsFromElsewhereAreDroppedAndCounted() throws Exception {
        rig = new Rig(SENDER);
        rig.sync(OTHER_PREFIX, 0, 9L << 32);
        rig.sync(IPV4, 0, 9L << 32);
        rig.control.awaitTaken();
        rig.frame(OTHER_PREFIX, 0);
        rig.frame(IPV4, 1);
        rig.frame("fe80::1:2:3:4", 2);
        rig.sync(SENDER, 0, 5L << 32);
        rig.control.awaitTaken();
        rig.frame(SENDER, 3);

        List<AudioFrame> frames = rig.awaitFrames(1);
        assertEquals(3, frames.get(0).payload[0]);
        assertEquals("by the sender's word alone",
                5_000_000_000L + 3L * SAMPLES * 1_000_000_000L / 44_100,
                frames.get(0).senderTimeNs);
        assertEquals("1" + PLAIN_STATISTICS + ", 5 datagrams from elsewhere dropped",
                rig.receiver.statistics());
        assertEquals(List.of(), rig.sourceLines());
    }

    /** A datagram of a kind that is not read is told once, without its sender or its bytes. */
    @Test public void whatIsNotReadIsToldOnceForEachTypeOfEachPort() throws Exception {
        rig = new Rig(SENDER);
        rig.control.give(SENDER, packet(0xd7, 28));
        rig.control.give(SENDER, packet(0xd7, 28));
        rig.control.give(SENDER, packet(0xd4, 16));
        rig.control.give(SENDER, packet(0x05, 3));
        rig.control.give(SENDER, packet(0, 1));
        rig.control.give(OTHER_PREFIX, packet(0xd9, 8));
        rig.control.awaitTaken();
        assertEquals(List.of(
                "Audio control port: a datagram that is not read came, type 57, 28 bytes",
                "Audio control port: a datagram that is not read came, type 54, 16 bytes",
                "Audio control port: a datagram that is not read came, type 05, 3 bytes",
                "Audio control port: a datagram that is not read came, without a type, 1 bytes"),
                rig.sourceLines());
        rig.data.give(SENDER, packet(0xe1, 40));
        rig.data.give(SENDER, packet(0x60, 11));
        rig.data.give(SENDER, packet(0xe1, 41));
        rig.data.awaitTaken();
        assertEquals(List.of(
                "Audio data port: a datagram that is not read came, type 61, 40 bytes",
                "Audio data port: a datagram that is not read came, type 60, 11 bytes"),
                rig.sourceLines().subList(4, 6));
        assertEquals(6, rig.sourceLines().size());
        assertEquals("0" + PLAIN_STATISTICS + ", 1 datagrams from elsewhere dropped",
                rig.receiver.statistics());
    }

    private static byte[] packet(int type, int length) {
        byte[] packet = new byte[length];
        packet[0] = (byte) 0x80;
        if (length > 1) packet[1] = (byte) type;
        return packet;
    }

    /** Every address of a link begins alike in IPv4 and in fe80::/64, whosever it is. */
    @Test public void ofAnIpv4OrLinkLocalSenderOnlyItsOwnAddressIsTaken() throws Exception {
        rig = new Rig(IPV4);
        rig.frame("192.168.7.38", 0);
        rig.frame(SAME_PREFIX, 1);
        rig.data.awaitTaken();
        assertEquals("0" + PLAIN_STATISTICS + ", 2 datagrams from elsewhere dropped",
                rig.receiver.statistics());
        rig.close();

        rig = new Rig("fe80::1:2:3:4");
        rig.frame("fe80::1:2:3:5", 0);
        rig.data.awaitTaken();
        assertEquals("0" + PLAIN_STATISTICS + ", 1 datagrams from elsewhere dropped",
                rig.receiver.statistics());
    }

    /** A socket whose datagrams are given to it, each with the address it comes from. */
    private static final class GivenSocket extends DatagramSocket {
        private static final DatagramPacket CLOSED = new DatagramPacket(new byte[0], 0);

        private final LinkedBlockingQueue<DatagramPacket> given = new LinkedBlockingQueue<>();
        private volatile int timeoutMs;
        private int added;
        /** The datagrams the receiver is done with: it came back for another after each. */
        private int done;
        private boolean holdsOne;

        GivenSocket() throws IOException {
            super(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
        }

        synchronized void give(String source, byte[] packet) throws IOException {
            added++;
            given.add(new DatagramPacket(packet, packet.length,
                    InetAddress.getByName(source), 6_001));
        }

        /** Waits until the receiver is done with every datagram given. */
        synchronized void awaitTaken() throws InterruptedException {
            while (done < added) wait();
        }

        @Override public void receive(DatagramPacket packet) throws IOException {
            synchronized (this) {
                if (holdsOne) done++;
                holdsOne = false;
                notifyAll();
            }
            DatagramPacket next;
            try {
                next = timeoutMs == 0 ? given.take()
                        : given.poll(timeoutMs, TimeUnit.MILLISECONDS);
            } catch (InterruptedException closing) {
                throw new SocketException("closed");
            }
            if (next == CLOSED) throw new SocketException("closed");
            if (next == null) throw new SocketTimeoutException();
            synchronized (this) {
                holdsOne = true;
            }
            System.arraycopy(next.getData(), 0, packet.getData(), 0, next.getLength());
            packet.setLength(next.getLength());
            packet.setSocketAddress(next.getSocketAddress());
        }

        @Override public void setSoTimeout(int timeout) { timeoutMs = timeout; }

        @Override public void close() {
            // Called by the constructor of the superclass when it fails, before there is a line.
            if (given != null) given.add(CLOSED);
            super.close();
        }
    }

    private static final class Rig implements Closeable, AudioStreamReceiver.Listener, ReceiverLog {
        final GivenSocket data = new GivenSocket();
        final GivenSocket control = new GivenSocket();
        final AudioStreamReceiver receiver;
        private final List<AudioFrame> frames = new ArrayList<>();
        private final List<String> lines = new CopyOnWriteArrayList<>();

        Rig(String sender) throws IOException {
            InetAddress address = InetAddress.getByName(sender);
            AudioFormat format = new AudioFormat(AudioFormat.Codec.PCM, 44_100, 2, SAMPLES);
            SenderClock clock = new SenderClock();
            receiver = new AudioStreamReceiver(data, control, format, null, address,
                    new InetSocketAddress(address, 6_001), clock,
                    new ArrivalTiming(format, clock, new SoundLead(), SoundLead.ASSUMED_NS,
                            () -> false, this), this, () -> { },
                    this, TestThreads.printing(), System::nanoTime);
            receiver.start();
        }

        /** Frame {@code number}, of the samples from {@code number} times a frame on. */
        void frame(String source, int number) throws IOException {
            byte[] packet = new byte[12 + 8];
            packet[0] = (byte) 0x80;
            packet[1] = 0x60;
            packet[3] = (byte) number;
            put32(packet, 4, (long) number * SAMPLES);
            packet[12] = (byte) number;
            data.give(source, packet);
        }

        void sync(String source, long timestamp, long ntpInstant) throws IOException {
            byte[] packet = new byte[20];
            packet[0] = (byte) 0x80;
            packet[1] = (byte) 0xd4;
            put32(packet, 4, timestamp);
            NtpTime.put(packet, 8, ntpInstant);
            put32(packet, 16, timestamp);
            control.give(source, packet);
        }

        private static void put32(byte[] bytes, int offset, long value) {
            for (int i = 0; i < 4; i++) bytes[offset + i] = (byte) (value >>> (24 - 8 * i));
        }

        synchronized List<AudioFrame> awaitFrames(int count) throws InterruptedException {
            long deadline = System.nanoTime() + 5_000_000_000L;
            while (frames.size() < count) {
                long leftMs = (deadline - System.nanoTime()) / 1_000_000L;
                if (leftMs <= 0) {
                    throw new AssertionError("Only " + frames.size() + " of " + count
                            + " frames: " + receiver.statistics());
                }
                wait(leftMs);
            }
            return new ArrayList<>(frames);
        }

        /** What the log says but of the synchronisation. */
        List<String> sourceLines() {
            List<String> told = new ArrayList<>(lines);
            told.removeIf(line -> line.startsWith("Audio sync: "));
            return told;
        }

        @Override public synchronized void onAudioFrame(AudioFrame frame) {
            frames.add(frame);
            notifyAll();
        }

        @Override public void onAudioFlush() { }

        @Override public void info(String message) { lines.add(message); }

        @Override public void warn(String message, Throwable cause) {
            lines.add(message + ": " + cause);
        }

        @Override public void close() { receiver.close(); }
    }
}
