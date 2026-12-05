package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.AudioFrame;

/**
 * The sound of a recorded session replayed where its recording is not plain: what the
 * replayer sends when a frame came late, and what the receiver hears across the wrap of the
 * sender's counter.
 */
public final class ReplaySoundTest {
    private static final double FRAME_MS = 480 * 1000.0 / 44_100;
    /**
     * The machine's time a replay of 80 frames may take when none of its waits is really
     * made: forty times the longest of 40 replays on a busy machine (2.8 to 10.0 ms, load
     * 12 to 51), and less than half of what the sound lasts.
     */
    private static final long OWN_WORK_LIMIT_NS = 400_000_000L;

    @Rule public final Timeout limit = Timeout.seconds(30);
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    private ReceiverFixture fixture;

    @Before public void start() throws Exception {
        fixture = new ReceiverFixture();
    }

    @After public void stop() {
        fixture.close();
    }

    @Test public void frameThatCameLateDoesNotHoldBackTheOnesBehindIt() throws Exception {
        // Frame 40 was missed and came again 45 ms after its turn: the index lists it in its
        // place, between two frames that arrived before it. Frames 41 to 44 came meanwhile.
        int frames = 80;
        int late = 40;
        double lateMs = 45;
        SyntheticRecording recording = sound(1_000_000, frames, late, lateMs);
        File directory = folder.newFolder("session-01");
        recording.write(directory);
        List<Integer> turns = new ArrayList<>();
        for (int i = 0; i < frames; i++) {
            if (i != late) turns.add(i);
        }
        turns.add(turns.indexOf(late + 4) + 1, late);

        // What the replayer puts on the wire is read from the wire, on sockets of this
        // test, and its waits are counted on a time of this test: no receiver, whose 60 ms
        // for a missing frame are the machine's, and no wait really made.
        InetAddress local = InetAddress.getLoopbackAddress();
        FakeClock clock = new FakeClock(3_000_000_000L, 0);
        try (RecordedSession session = RecordedSession.open(directory);
                DatagramSocket data = listen(local);
                DatagramSocket control = listen(local);
                AudioSender sender = new AudioSender(local, clock, 44_100, 0, 0, 0,
                        AudioLoss.NONE, false, 1, 0, ArrivalDelay.NONE)) {
            sender.open((InetSocketAddress) data.getLocalSocketAddress(),
                    (InetSocketAddress) control.getLocalSocketAddress());
            ReplayWindow window = ReplayWindow.of(session, 0, Double.POSITIVE_INFINITY, true);
            ReplayTimeline timeline = new ReplayTimeline(clock, window.originMs, 1,
                    new WaitsAskedFor());
            AudioReplay replay = new AudioReplay(session.audio(), window.audioFrames, sender,
                    timeline, ReplayStamps.of(window));
            timeline.start();
            long startedNs = System.nanoTime();
            replay.run();
            long tookNs = System.nanoTime() - startedNs;
            assertEquals(frames, sender.framesSent());

            // The frames left in the order they had arrived in, the late one behind the
            // four that came before it, each with the number of its place and its samples.
            byte[] packet = new byte[2048];
            for (int turn = 0; turn < frames; turn++) {
                DatagramPacket datagram = new DatagramPacket(packet, packet.length);
                data.receive(datagram);
                int place = Wire.bigEndian16(packet, 2);
                assertEquals("the frame that left in turn " + turn,
                        (int) turns.get(turn), place);
                SyntheticRecording.Frame recorded = recording.frames.get(place);
                assertEquals("position of frame " + place, recorded.position & 0xffffffffL,
                        (Wire.bigEndian16(packet, 4) & 0xffffL) << 16
                                | Wire.bigEndian16(packet, 6) & 0xffffL);
                assertArrayEquals("frame " + place, recorded.payload,
                        Arrays.copyOfRange(packet, 12, datagram.getLength()));
            }
            // No frame waited for another: each left at its own instant, which the four
            // frames held behind the late one would have missed by 34, 23, 12 and 1.5 ms.
            // On the time of this test that is counted without what the machine adds to a
            // wait: 36.6 and 38.9 ms were seen there on a busy machine.
            assertTrue("a frame left " + replay.maxLateNs() / 1e6 + " ms after its instant",
                    replay.maxLateNs() < 1_000_000L);
            // The time of this test does not see what the replayer would spend outside the
            // waits it asks for. The machine's time does, now that no wait is really made:
            // the whole replay lasts what its own work takes, a few milliseconds for 870 ms
            // of sound.
            assertTrue("the replay took " + tookNs / 1e6 + " ms of the machine's time "
                    + "outside the waits it asked for", tookNs < OWN_WORK_LIMIT_NS);
        }
    }

    @Test public void positionsBehindTheWrapOfTheCounterAreTheRecordedOnesModuloIt()
            throws Exception {
        // The sender's 32-bit counter wraps at frame 30. The recording receiver, there from
        // the start, counted on past it; a receiver that only hears the part behind it
        // counts from what the frames carry.
        long wrap = 1L << 32;
        int frames = 110;
        SyntheticRecording recording = sound(wrap - 30 * 480, frames, -1, 0);
        File directory = folder.newFolder("session-01");
        recording.write(directory);
        try (RecordedSession session = RecordedSession.open(directory)) {
            ReplayWindow window = ReplayWindow.of(session, 0.6, Double.POSITIVE_INFINITY, true);
            int first = frames - window.audioFrames.size();
            assertTrue("the window opens behind the wrap", first > 30 && first < frames - 10);
            assertTrue(window.audioFrames.get(0).position > wrap);
            replay(session, window);
            assertTrue("audio frames received\n" + fixture.log(), fixture.sink.await(
                    () -> fixture.sink.audioFrameCount() == frames - first, 10_000));
            List<AudioFrame> audio = fixture.sink.audioFrames();
            for (int i = first; i < frames; i++) {
                AudioFrame heard = audio.get(i - first);
                assertEquals("position of audio frame " + i,
                        recording.frames.get(i).position - wrap, heard.samplePosition);
                assertArrayEquals("audio frame " + i, recording.frames.get(i).payload,
                        heard.payload);
            }
        }
    }

    @Test public void positionsOfAWindowAcrossTheWrapAreTheRecordedOnes() throws Exception {
        long wrap = 1L << 32;
        int frames = 60;
        SyntheticRecording recording = sound(wrap - 30 * 480, frames, -1, 0);
        File directory = folder.newFolder("session-01");
        recording.write(directory);
        try (RecordedSession session = RecordedSession.open(directory)) {
            replay(session, ReplayWindow.of(session, 0.2, Double.POSITIVE_INFINITY, true));
            int first = 10;
            assertTrue("audio frames received\n" + fixture.log(), fixture.sink.await(
                    () -> fixture.sink.audioFrameCount() == frames - first, 10_000));
            List<AudioFrame> audio = fixture.sink.audioFrames();
            for (int i = first; i < frames; i++) {
                assertEquals("position of audio frame " + i, recording.frames.get(i).position,
                        audio.get(i - first).samplePosition);
            }
            assertTrue(audio.get(frames - first - 1).samplePosition > wrap);
        }
    }

    /**
     * {@code frames} AAC-ELD frames from {@code firstPosition} on, at the pace of their
     * samples from 100 ms after the session opened, due 170 ms after their turn; the one at
     * {@code late}, if any, arrives {@code lateMs} after its turn.
     */
    private static SyntheticRecording sound(long firstPosition, int frames, int late,
            double lateMs) {
        SyntheticRecording recording = new SyntheticRecording()
                .audioFormat("AAC_ELD 44100 Hz, 2 ch, 480 samples per frame");
        Random bytes = new Random(20261115);
        for (int i = 0; i < frames; i++) {
            byte[] payload = new byte[60 + bytes.nextInt(200)];
            bytes.nextBytes(payload);
            double heldMs = i == late ? lateMs : 0;
            recording.frame(firstPosition + i * 480L, 100 + i * FRAME_MS + heldMs, 170 - heldMs,
                    payload);
        }
        return recording;
    }

    /** A socket of this test for the replayer to send to; it keeps what is sent until read. */
    private static DatagramSocket listen(InetAddress local) throws Exception {
        DatagramSocket socket = new DatagramSocket(new InetSocketAddress(local, 0));
        socket.setReceiveBufferSize(1 << 20);
        socket.setSoTimeout(10_000);
        return socket;
    }

    private SessionReplay replay(RecordedSession session, ReplayWindow window) throws Exception {
        SessionReplay replay = new SessionReplay(session, window, 1);
        FakeSender sender = fixture.sender(replay.options(new FakeSender.Options()));
        replay.open(sender);
        replay.start(sender);
        assertTrue("replay finished", replay.awaitFinished(20_000));
        assertNull(replay.failure());
        return replay;
    }
}
