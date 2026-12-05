package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.Closeable;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * A stream of music whose sender sends its frames, at the pace of their samples and 1.75 s
 * before they are due, and no synchronisation packet. All on simulated time: the stream is told
 * of each datagram as its ports would, and its requests are answered as they leave.
 */
public final class SoundWithoutSyncTest {
    private static final int SAMPLES = 352;
    private static final long MS = 1_000_000L;
    private static final long FRAME_NS = SAMPLES * 1_000_000_000L / 44_100;
    private static final long LEAD = 1_750 * MS;
    /** How long a datagram takes to come. */
    private static final long TRIP = 5 * MS;
    /** How far the sender's clock is ahead of this device's. */
    private static final long CLOCK_NS = 1_000_000 * MS;
    private static final String TOLD = "Audio stream: no synchronisation came in 1250 ms; "
            + "the sound is timed by its arrival, 1750 ms after it";

    private static final InetAddress LOOPBACK = InetAddress.getLoopbackAddress();
    private static final InetSocketAddress ANNOUNCED = new InetSocketAddress(LOOPBACK, 6_001);

    private Rig rig;

    @Before public void start() throws Exception { rig = new Rig(); }

    @After public void stop() { rig.close(); }

    @Test public void everyFrameIsHandedOverBeforeItIsDueItsLeadAfterItArrived() throws Exception {
        rig.send(0, 250, rig.now);
        rig.runFor(3_000);
        assertEquals(250, rig.handed.size());
        rig.assertEven(0, 250, rig.startNs + TRIP + LEAD);
        for (Handed at : rig.handed) assertTrue(at.aheadMs() >= 490);
        assertEquals("from the decision on, as they come", 1_750, rig.handed.get(200).aheadMs(), 1);
        assertEquals(List.of(TOLD), rig.told());
    }

    /** The first second of a run goes out though nothing follows it. */
    @Test public void aRunThatStopsWhileItWaitsIsStillHeard() throws Exception {
        rig.send(0, 20, rig.now);
        rig.runFor(2_000);
        assertEquals(20, rig.handed.size());
        for (Handed at : rig.handed) assertTrue(at.aheadMs() > 450);
    }

    /**
     * A Mac that plays its music sends its first packet a second after its first frame: the
     * packet times all of them, as it always did, and nothing is said.
     */
    @Test public void aFirstPacketASecondAfterTheFirstFrameTimesThemAll() throws Exception {
        rig.send(0, 300, rig.now);
        rig.runFor(1_100);
        assertEquals("the frames wait for it", 0, rig.handed.size());
        rig.sync(0, 5_000 * MS);
        rig.runFor(2_000);
        assertEquals(300, rig.handed.size());
        for (int i = 0; i < 300; i++) {
            assertEquals(5_000 * MS + (long) i * SAMPLES * 1_000_000_000L / 44_100,
                    rig.handed.get(i).frame.senderTimeNs);
        }
        assertEquals(List.of(), rig.told());
    }

    /** A stream that had a packet keeps its frames for the next one, as long as it always did. */
    @Test public void afterAFlushTheNextPacketMayComeTwoSecondsLater() throws Exception {
        rig.sync(0, 5_000 * MS);
        rig.send(0, 100, rig.now);
        rig.runFor(1_000);
        rig.receiver.flush(null);
        rig.send(100, 400, rig.now);
        rig.runFor(1_950);
        assertEquals("the frames wait for it", 100, rig.handed.size());
        rig.sync(100L * SAMPLES, 9_000 * MS);
        rig.runFor(2_000);
        assertEquals(400, rig.handed.size());
        assertEquals(9_000 * MS, rig.handed.get(100).frame.senderTimeNs);
        assertEquals(List.of(), rig.told());
    }

    /** Not even a frame of before the pause that comes after its FLUSH times what follows. */
    @Test public void aFrameOfBeforeAPauseDoesNotTimeTheSoundOfAfterIt() throws Exception {
        rig.sync(0, 5_000 * MS);
        rig.send(0, 100, rig.now);
        rig.runFor(1_000);
        rig.receiver.flush(null);
        rig.send(100, 101, rig.now);
        rig.runFor(3_000);
        assertEquals("nor is it heard in the pause", 100, rig.handed.size());
        rig.send(101, 401, rig.now);
        rig.runFor(1_950);
        assertEquals("the frames wait for their packet", 100, rig.handed.size());
        rig.sync(101L * SAMPLES, 9_000 * MS);
        rig.runFor(2_000);
        assertEquals(401, rig.handed.size());
        assertEquals(9_000 * MS, rig.handed.get(101).frame.senderTimeNs);
        assertEquals(List.of(), rig.told());
    }

    /** And when none comes, the stream is heard, where it used to be silent for good. */
    @Test public void aStreamWhosePacketsStopIsStillHeard() throws Exception {
        rig.sync(0, rig.now + LEAD + CLOCK_NS);
        rig.send(0, 200, rig.now);
        rig.runFor(1_700);
        rig.receiver.flush(FlushPoint.at(200L * SAMPLES, 200));
        rig.runFor(800);
        rig.send(200, 700, rig.now);
        rig.runFor(6_000);
        assertEquals(700, rig.handed.size());
        rig.assertEven(500, 700, rig.handed.get(500).dueNs());
        for (int i = 500; i < 700; i++) assertEquals(1_750, rig.handed.get(i).aheadMs(), 6);
    }

    @Test public void aPacketThatComesLaterTimesWhatFollowsIt() throws Exception {
        rig.send(0, 300, rig.now);
        rig.runFor(1_600);
        int before = rig.handed.size();
        assertTrue(before > 150 && before < 250);
        // Sample 0 due 50 ms sooner than by its arrival, says the sender.
        long dueNs = rig.startNs + TRIP + LEAD - 50 * MS;
        rig.sync(0, dueNs + CLOCK_NS);
        rig.runFor(2_000);
        assertEquals(300, rig.handed.size());
        rig.assertEven(0, before, rig.startNs + TRIP + LEAD);
        rig.assertEven(before, 300, dueNs + before * FRAME_NS);
        assertEquals("told before it, and not again", List.of(TOLD), rig.told());
    }

    /**
     * One frame in a hundred is lost. The receiver asks the address the SETUP announced, from
     * which nothing ever came, and waits for the answer while the frame can still be played: it
     * takes 400 ms here, where a frame nobody knows the deadline of is given up after 60.
     */
    @Test public void lostFramesAreAskedForAndAwaitedWithoutAnyPacket() throws Exception {
        rig.answerAfterNs = 400 * MS;
        rig.lossFrom = 170;
        rig.send(0, 1_990, rig.now);
        rig.runFor(17_000);
        assertEquals(1_990, rig.handed.size());
        for (Handed at : rig.handed) assertFalse(at.frame.lost());
        rig.assertEven(0, 1_990, rig.startNs + TRIP + LEAD);
        for (Handed at : rig.handed) assertTrue(at.aheadMs() > 400);
        assertTrue(rig.receiver.statistics(), rig.receiver.statistics()
                .startsWith("1990 frames, 18 recovered, 0 lost"));
    }

    /** In the first second, before the run is timed, a lost frame is asked for as well. */
    @Test public void aFrameLostBeforeTheRunIsTimedIsAskedForToo() throws Exception {
        rig.answerAfterNs = 30 * MS;
        rig.lossFrom = 0;
        rig.send(0, 250, rig.now);
        rig.runFor(3_000);
        assertEquals(250, rig.handed.size());
        rig.assertEven(0, 250, rig.startNs + TRIP + LEAD);
        assertTrue(rig.receiver.statistics(), rig.receiver.statistics()
                .startsWith("250 frames, 2 recovered, 0 lost"));
    }

    /** A pause with its FLUSH, then the rest of the song: a run of its own, timed as the first. */
    @Test public void afterAFlushAndAPauseTheNextRunIsTimedByItsOwnArrivals() throws Exception {
        rig.send(0, 200, rig.now);
        rig.runFor(1_700);
        assertEquals(200, rig.handed.size());
        rig.receiver.flush(FlushPoint.at(201L * SAMPLES, 201));
        assertEquals(1, rig.flushes);
        rig.runFor(700);
        // One of before the FLUSH, late on its way, is let go.
        rig.send(200, 201, rig.now);
        rig.runFor(50);
        long resumed = rig.now;
        rig.send(201, 400, rig.now);
        rig.runFor(3_000);
        assertEquals(399, rig.handed.size());
        assertEquals(201, rig.handed.get(200).frame.samplePosition / SAMPLES);
        rig.assertEven(200, 399, resumed + TRIP + LEAD);
        for (Handed at : rig.handed) assertTrue(at.aheadMs() >= 490);
        assertEquals(List.of(TOLD), rig.told());
    }

    /** The FLUSH of the opening names the first frame, and comes before or after it. */
    @Test public void aFlushAtTheStartOfTheSoundChangesNothing() throws Exception {
        rig.send(0, 250, rig.now);
        rig.runFor(34);
        rig.receiver.flush(FlushPoint.at(0, 0));
        rig.runFor(3_000);
        assertEquals(250, rig.handed.size());
        assertEquals(0, rig.flushes);
        rig.assertEven(0, 250, rig.startNs + TRIP + LEAD);
    }

    /** A stop the sender says nothing of: what follows is due its lead after it arrives. */
    @Test public void afterAStopWithoutAWordTheStreamIsHeardAgain() throws Exception {
        rig.send(0, 200, rig.now);
        rig.runFor(4_000);
        long resumed = rig.now;
        rig.send(200, 400, rig.now);
        rig.runFor(3_000);
        assertEquals(400, rig.handed.size());
        rig.assertEven(200, 400, resumed + TRIP + LEAD);
        for (int i = 200; i < 400; i++) assertTrue(rig.handed.get(i).aheadMs() >= 1_200);
    }

    /** A stall of the network: what it kept comes at once, and nothing of it moves. */
    @Test public void aBurstAfterAStallKeepsTheDeadlinesOfItsFrames() throws Exception {
        rig.stallFrom = rig.now + 1_600 * MS;
        rig.stallTo = rig.now + 2_900 * MS;
        rig.send(0, 600, rig.now);
        rig.runFor(6_000);
        assertEquals(600, rig.handed.size());
        rig.assertEven(0, 600, rig.startNs + TRIP + LEAD);
        for (Handed at : rig.handed) assertTrue(at.aheadMs() > 400);
    }

    @Test public void withPicturesTheFramesStillWaitForAPacket() throws Exception {
        rig.pictures = true;
        rig.send(0, 300, rig.now);
        rig.runFor(1_900);
        assertEquals(0, rig.handed.size());
        rig.sync(0, 5_000 * MS);
        rig.runFor(1_000);
        assertEquals(5_000 * MS, rig.handed.get(0).frame.senderTimeNs);
        assertEquals(List.of(), rig.told());
    }

    /** A frame handed over, and when. */
    private final class Handed {
        final AudioFrame frame;
        final long atNs = rig.now;

        Handed(AudioFrame frame) { this.frame = frame; }

        long dueNs() { return rig.clock.toLocalNanoTime(frame.senderTimeNs); }

        long aheadMs() { return (dueNs() - atNs) / MS; }
    }

    /** A datagram on its way. */
    private static final class Coming {
        final long atNs;
        final long order;
        final byte[] packet;
        final boolean resent;

        Coming(long atNs, long order, byte[] packet, boolean resent) {
            this.atNs = atNs;
            this.order = order;
            this.packet = packet;
            this.resent = resent;
        }
    }

    private final class Rig implements Closeable, AudioStreamReceiver.Listener,
            ReceiverLog {
        private final DatagramSocket data = new DatagramSocket(new InetSocketAddress(LOOPBACK, 0));
        /** The control port: what the receiver asks for leaves there. */
        private final DatagramSocket control = new DatagramSocket(
                new InetSocketAddress(LOOPBACK, 0)) {
            @Override public void send(DatagramPacket request) { asked(request); }
        };
        final SenderClock clock = new SenderClock();
        final AudioStreamReceiver receiver;
        final List<Handed> handed = new ArrayList<>();
        private final List<String> lines = new ArrayList<>();
        private final PriorityQueue<Coming> coming = new PriorityQueue<>((one, other) ->
                one.atNs != other.atNs ? Long.compare(one.atNs, other.atNs)
                        : Long.compare(one.order, other.order));
        private final java.util.Set<Integer> asked = new java.util.HashSet<>();
        private long order;
        private long lastDataNs;
        long now = 50_000 * MS;
        /** When the first frame sent left. */
        final long startNs = now;
        boolean pictures;
        int flushes;
        /** From this frame on, one in a hundred does not leave; none before any is set. */
        int lossFrom = Integer.MAX_VALUE;
        /** How long after a request its answer comes. */
        long answerAfterNs;
        /** What would come in this interval comes at the end of it. */
        long stallFrom;
        long stallTo;

        Rig() throws IOException {
            AudioFormat format = new AudioFormat(AudioFormat.Codec.ALAC, 44_100, 2, SAMPLES);
            clock.onExchange(now, now + CLOCK_NS, now + CLOCK_NS, now);
            receiver = new AudioStreamReceiver(data, control, format, null, LOOPBACK, ANNOUNCED,
                    clock, new ArrivalTiming(format, clock, new SoundLead(),
                            SoundLead.ASSUMED_NS, () -> pictures, this), this, () -> { }, this,
                    TestThreads.printing(), () -> now);
        }

        /** The frames from {@code from} to {@code to} leave at their pace, the first at once. */
        void send(int from, int to, long leavesNs) {
            for (int i = from; i < to; i++) {
                if (i >= lossFrom && i % 100 == 99) continue;
                long at = leavesNs + (i - from) * FRAME_NS + TRIP;
                if (at > stallFrom && at < stallTo) at = stallTo;
                coming.add(new Coming(at, order++, framePacket(i), false));
            }
        }

        /** Simulated time passes, with what comes meanwhile and the idle looks of the port. */
        void runFor(long ms) {
            long untilNs = now + ms * MS;
            while (now < untilNs) {
                Coming next = coming.peek();
                long at = Math.min(untilNs, lastDataNs == 0 ? untilNs : lastDataNs + 20 * MS);
                if (next != null && next.atNs <= at) {
                    now = Math.max(now, next.atNs);
                    coming.poll();
                    if (!next.resent) lastDataNs = now;
                    receiver.onFrame(next.packet, 0, next.packet.length, now, next.resent);
                } else {
                    now = Math.max(now, at);
                    if (lastDataNs == 0) continue;
                    lastDataNs = now;
                    receiver.onDataIdle(now);
                }
            }
        }

        /** A packet: the sample at {@code timestamp} is due at {@code dueSenderNs}. */
        void sync(long timestamp, long dueSenderNs) {
            byte[] packet = new byte[20];
            packet[0] = (byte) 0x80;
            packet[1] = (byte) 0xd4;
            put32(packet, 4, timestamp);
            NtpTime.put(packet, 8, NtpTime.fromNanos(dueSenderNs));
            put32(packet, 16, timestamp);
            receiver.onSync(packet, ANNOUNCED, now);
        }

        private byte[] framePacket(int number) {
            byte[] packet = new byte[12 + 8];
            packet[0] = (byte) 0x80;
            packet[1] = 0x60;
            packet[2] = (byte) (number >> 8);
            packet[3] = (byte) number;
            put32(packet, 4, (long) number * SAMPLES);
            return packet;
        }

        private void put32(byte[] bytes, int offset, long value) {
            for (int i = 0; i < 4; i++) bytes[offset + i] = (byte) (value >>> (24 - 8 * i));
        }

        /** The sender answers the first request for each frame. */
        private void asked(DatagramPacket request) {
            assertEquals(ANNOUNCED, request.getSocketAddress());
            byte[] bytes = request.getData();
            int first = (bytes[4] & 0xff) << 8 | (bytes[5] & 0xff);
            int count = (bytes[6] & 0xff) << 8 | (bytes[7] & 0xff);
            for (int i = first; i < first + count; i++) {
                if (!asked.add(i)) continue;
                coming.add(new Coming(now + answerAfterNs, order++, framePacket(i), true));
            }
        }

        /** What the log says but of the packets and the FLUSHes. */
        List<String> told() {
            List<String> told = new ArrayList<>(lines);
            told.removeIf(line -> line.startsWith("Audio sync: ") || line.startsWith("FLUSH"));
            return told;
        }

        /** The frames from {@code from} to {@code to} are whole and due one after the other. */
        void assertEven(int from, int to, long firstDueNs) {
            for (int i = from; i < to; i++) {
                Handed at = handed.get(i);
                assertTrue("frame " + i + " has a time",
                        at.frame.senderTimeNs != Long.MIN_VALUE);
                assertEquals("frame " + i, firstDueNs + (i - from) * FRAME_NS, at.dueNs(), MS);
                if (i == from) continue;
                assertEquals("frame " + i, handed.get(i - 1).frame.samplePosition + SAMPLES,
                        at.frame.samplePosition);
            }
        }

        @Override public void onAudioFrame(AudioFrame frame) { handed.add(new Handed(frame)); }

        @Override public void onAudioFlush() { flushes++; }

        @Override public void info(String message) { lines.add(message); }

        @Override public void warn(String message, Throwable cause) { lines.add(message); }

        @Override public void close() {
            data.close();
            control.close();
        }
    }
}
