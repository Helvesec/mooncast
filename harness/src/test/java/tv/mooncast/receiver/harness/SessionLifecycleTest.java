package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.List;
import java.util.TreeSet;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.airplay.VideoFrame;

public final class SessionLifecycleTest {
    @Rule public final Timeout limit = Timeout.seconds(30);

    private ReceiverFixture fixture;

    @After public void stop() {
        if (fixture != null) fixture.close();
    }

    @Test public void teardownClosesEverythingAndLeavesNoThread() throws Exception {
        fixture = new ReceiverFixture();
        H264Clip clip = TestClip.load();
        FakeSender sender = fixture.streamingSender(new FakeSender.Options());
        sender.startScreen(clip, 120, 30);
        sender.startAudio(40);
        assertTrue(sender.screen().awaitFinished(5_000));
        assertTrue(sender.audio().awaitFinished(5_000));
        assertTrue(fixture.sink.await(() -> fixture.sink.videoFrameCount() == 30
                && fixture.sink.audioFrameCount() == 40, 5_000));

        sender.teardownStreams();
        assertEquals(List.of("opened Fake Sender", "audioFormat PCM 44100 352",
                "videoFormat 640x360", "videoClosed", "audioClosed"), fixture.sink.events());

        assertTrue("receiver closed the control connection", sender.teardownSession(5_000));
        assertEquals("closed Fake Sender",
                fixture.sink.events().get(fixture.sink.events().size() - 1));
        assertEquals("threads left after the session", new TreeSet<>(),
                ReceiverFixture.awaitOnlyThreads(5_000, "airplay-accept"));

        fixture.receiver.close();
        assertEquals("threads left after the receiver", new TreeSet<>(),
                ReceiverFixture.awaitOnlyThreads(5_000));
    }

    @Test public void hostThatTakesTheScreenBackEndsTheSessionWhileItFlows() throws Exception {
        fixture = new ReceiverFixture();
        FakeSender sender = fixture.streamingSender(new FakeSender.Options());
        sender.startScreen(TestClip.load(), 30, TestClip.FRAMES);
        sender.startAudio(400);
        assertTrue(fixture.sink.await(() -> fixture.sink.videoFrameCount() >= 5
                && fixture.sink.audioFrameCount() >= 5, 5_000));

        fixture.receiver.closeActiveSession();

        // The sink marks an end told on a thread with an interrupt pending: none here, though
        // both streams were stopped in mid-flow.
        assertEquals(List.of("opened Fake Sender", "audioFormat PCM 44100 352",
                "videoFormat 640x360", "videoClosed", "audioClosed", "closed Fake Sender"),
                fixture.sink.events());
        assertTrue("sender cut off", sender.awaitClosedByReceiver(5_000));
        assertEquals(new TreeSet<>(), ReceiverFixture.awaitOnlyThreads(5_000, "airplay-accept"));
    }

    @Test public void senderThatFallsSilentIsClosedByTheWatchdog() throws Exception {
        fixture = new ReceiverFixture(builder -> builder.idleLimitMs(400));
        FakeSender sender = fixture.sender(new FakeSender.Options()
                .timing(TimingLayout.SILENT).feedbackPeriodMs(0));
        sender.connect();
        sender.pair();
        sender.setupSession();
        sender.setupScreen();
        sender.record();
        long silentSince = System.nanoTime();

        assertTrue("session closed\n" + fixture.log(),
                fixture.sink.awaitEvent("closed Fake Sender", 5_000));
        long waitedMs = (System.nanoTime() - silentSince) / 1_000_000L;
        assertTrue("closed after " + waitedMs + " ms, before the limit", waitedMs >= 400);
        assertEquals(List.of("opened Fake Sender", "videoClosed", "closed Fake Sender"),
                fixture.sink.events());
        assertTrue("sender cut off", sender.awaitClosedByReceiver(5_000));
        assertEquals(new TreeSet<>(), ReceiverFixture.awaitOnlyThreads(5_000, "airplay-accept"));
    }

    @Test public void senderThatKeepsTalkingIsNotClosedByTheWatchdog() throws Exception {
        fixture = new ReceiverFixture(builder -> builder.idleLimitMs(400));
        FakeSender sender = fixture.sender(new FakeSender.Options()
                .timing(TimingLayout.SILENT).feedbackPeriodMs(100));
        sender.connect();
        sender.pair();
        sender.setupSession();
        sender.record();

        assertFalse("session closed although the sender sends feedback\n" + fixture.log(),
                fixture.sink.awaitEvent("closed Fake Sender", 1_200));
    }

    @Test public void connectionThatAsksNothingIsClosedAfterTheIdleLimit() throws Exception {
        fixture = new ReceiverFixture(builder -> builder.idleLimitMs(300));
        // A sender that went away without closing, or a scan of the network: with no
        // session there is no watchdog, and only the connection itself can give up.
        try (Socket silent = new Socket(InetAddress.getLoopbackAddress(),
                fixture.receiver.port())) {
            silent.setSoTimeout(5_000);
            long since = System.nanoTime();

            assertEquals("the receiver closes the connection", -1,
                    silent.getInputStream().read());

            long waitedMs = (System.nanoTime() - since) / 1_000_000L;
            assertTrue("closed after " + waitedMs + " ms, before the limit", waitedMs >= 300);
        }
        assertEquals(new TreeSet<>(), ReceiverFixture.awaitOnlyThreads(5_000, "airplay-accept"));
    }

    @Test public void sessionWhoseControlConnectionIsQuietIsKeptWhileItsMediaFlows()
            throws Exception {
        fixture = new ReceiverFixture(builder -> builder.idleLimitMs(300));
        H264Clip clip = TestClip.load();
        FakeSender sender = fixture.streamingSender(new FakeSender.Options()
                .timing(TimingLayout.SILENT).feedbackPeriodMs(0));
        // A second and a half of pictures, five idle limits, and not one request meanwhile.
        sender.startScreen(clip, 30, 45);

        assertTrue("every picture arrives\n" + fixture.log(),
                fixture.sink.await(() -> fixture.sink.videoFrameCount() == 45, 10_000));
        assertFalse(fixture.sink.saw("closed Fake Sender"));
        assertTrue("the control connection still answers", sender.teardownSession(5_000));
    }

    @Test public void immediateReconnectionWorksWithFixedSessionPorts() throws Exception {
        int[] ports = ReceiverFixture.freeSessionPorts();
        fixture = new ReceiverFixture(builder ->
                builder.sessionPorts(ports[0], ports[1], ports[2], ports[3], ports[4]));
        H264Clip clip = TestClip.load();
        for (int round = 0; round < 3; round++) {
            int before = fixture.sink.videoFrameCount();
            int audioBefore = fixture.sink.audioFrameCount();
            FakeSender sender = fixture.streamingSender(new FakeSender.Options());
            sender.startScreen(clip, 0, 10);
            sender.startAudio(10);
            assertTrue("round " + round + "\n" + fixture.log(), fixture.sink.await(
                    () -> fixture.sink.videoFrameCount() == before + 10
                            && fixture.sink.audioFrameCount() == audioBefore + 10, 5_000));
            sender.teardownStreams();
            assertTrue(sender.teardownSession(5_000));
        }
    }

    @Test public void senderThatStartsWithPairVerifyIsAccepted() throws Exception {
        fixture = new ReceiverFixture();
        H264Clip clip = TestClip.load();
        FakeSender sender = fixture.streamingSender(new FakeSender.Options().pairSetup(false));
        sender.startScreen(clip, 0, 10);

        assertTrue(fixture.sink.await(() -> fixture.sink.videoFrameCount() == 10, 5_000));
    }

    @Test public void secondSenderTakesTheScreenAndTheFirstSessionIsClosedFirst() throws Exception {
        fixture = new ReceiverFixture();
        H264Clip clip = TestClip.load();
        FakeSender first = fixture.streamingSender(
                new FakeSender.Options().name("First").feedbackPeriodMs(0));
        first.startScreen(clip, 30, TestClip.FRAMES);
        assertTrue(fixture.sink.await(() -> fixture.sink.videoFrameCount() >= 5, 5_000));

        FakeSender second = fixture.streamingSender(new FakeSender.Options().name("Second"));
        int fromFirst = fixture.sink.videoFrameCount();
        second.startScreen(clip, 120, 30);
        assertTrue(second.screen().awaitFinished(5_000));
        assertTrue("frames of the second sender\n" + fixture.log(),
                fixture.sink.await(() -> fixture.sink.videoFrameCount() == fromFirst + 30, 5_000));

        assertEquals(List.of("opened First", "audioFormat PCM 44100 352", "videoFormat 640x360",
                "videoClosed", "audioClosed", "closed First",
                "opened Second", "audioFormat PCM 44100 352", "videoFormat 640x360"),
                fixture.sink.events());
        assertTrue("first sender cut off", first.awaitClosedByReceiver(5_000));
        // Nothing of the first sender slipped in after the second one took the screen.
        List<VideoFrame> frames = fixture.sink.videoFrames();
        for (int i = 0; i < fromFirst; i++) {
            assertArrayEquals("picture " + i + " of the first sender",
                    clip.accessUnits().get(i).annexB(), frames.get(i).annexB);
        }
        for (int i = 0; i < 30; i++) {
            assertArrayEquals("picture " + i + " of the second sender",
                    clip.accessUnits().get(i).annexB(), frames.get(fromFirst + i).annexB);
        }
    }

    @Test public void secondSenderTakesOverOnFixedSessionPorts() throws Exception {
        int[] ports = ReceiverFixture.freeSessionPorts();
        fixture = new ReceiverFixture(builder ->
                builder.sessionPorts(ports[0], ports[1], ports[2], ports[3], ports[4]));
        H264Clip clip = TestClip.load();
        FakeSender first = fixture.streamingSender(new FakeSender.Options().name("First"));
        first.startScreen(clip, 30, TestClip.FRAMES);
        assertTrue(fixture.sink.await(() -> fixture.sink.videoFrameCount() >= 3, 5_000));

        // The second sender arrives while the first still holds every session port.
        FakeSender second = fixture.streamingSender(new FakeSender.Options().name("Second"));
        int fromFirst = fixture.sink.videoFrameCount();
        second.startScreen(clip, 0, 10);
        second.startAudio(10);
        assertTrue("second session streams\n" + fixture.log(), fixture.sink.await(
                () -> fixture.sink.videoFrameCount() == fromFirst + 10
                        && fixture.sink.audioFrameCount() == 10, 5_000));
        assertTrue(fixture.sink.events().contains("closed First"));
    }

    @Test public void secondSenderIsHeardWhileTheFirstStillSendsItsSoundToTheSamePorts()
            throws Exception {
        int[] ports = ReceiverFixture.freeSessionPorts();
        fixture = new ReceiverFixture(builder ->
                builder.sessionPorts(ports[0], ports[1], ports[2], ports[3], ports[4]));
        // Two senders count their samples from unrelated starts, as real ones do.
        FakeSender first = fixture.streamingSender(new FakeSender.Options().name("First")
                .audioStart(1_000, 40_000_000L));
        first.startAudio(2_500);
        assertTrue(fixture.sink.await(() -> fixture.sink.audioFrameCount() >= 20, 5_000));

        // The first sender is dropped, and goes on sending its sound and its
        // synchronisation packets to the ports that are now the second sender's.
        FakeSender second = fixture.streamingSender(new FakeSender.Options().name("Second"));
        second.startAudio(250);
        long start = second.audio().positionOfFrame(0);
        long end = second.audio().positionOfFrame(250);
        assertTrue("the second sender's sound\n" + fixture.log(), fixture.sink.await(() -> {
            long heard = 0;
            for (AudioFrame frame : fixture.sink.audioFrames()) {
                if (frame.samplePosition >= start && frame.samplePosition < end) heard++;
            }
            return heard == 250;
        }, 10_000));

        List<AudioFrame> frames = fixture.sink.audioFrames();
        int from = 0;
        while (frames.get(from).samplePosition != start) from++;
        // From its first frame on there is nothing but its sound, whole, in order, and due
        // when it says: nothing of the first sender's comes in between.
        for (int i = 0; i < 250; i++) {
            AudioFrame frame = frames.get(from + i);
            assertEquals("position of frame " + i, second.audio().positionOfFrame(i),
                    frame.samplePosition);
            assertFalse("frame " + i + " lost", frame.lost());
            long error = frame.senderTimeNs - second.audio().dueSenderNs(frame.samplePosition);
            assertTrue("due time of frame " + i + " off by " + error + " ns",
                    Math.abs(error) < 2_000_000L);
        }
        assertEquals(0, second.audio().resendRequests());
        assertFalse("the first sender still sends", first.audio().awaitFinished(0));
    }

    @Test public void senderDroppedByTheWatchdogIsReplacedAtOnceOnFixedSessionPorts()
            throws Exception {
        int[] ports = ReceiverFixture.freeSessionPorts();
        fixture = new ReceiverFixture(builder -> builder.idleLimitMs(400)
                .sessionPorts(ports[0], ports[1], ports[2], ports[3], ports[4]));
        H264Clip clip = TestClip.load();
        FakeSender first = fixture.streamingSender(new FakeSender.Options().name("First")
                .timing(TimingLayout.SILENT).feedbackPeriodMs(0));
        first.startScreen(clip, 0, 10);
        // The first sender falls silent with its event and screen connections open: the
        // receiver is the one that closes them, which leaves its ends of them lingering.
        assertTrue("watchdog\n" + fixture.log(), fixture.sink.awaitEvent("closed First", 5_000));

        FakeSender second = fixture.streamingSender(new FakeSender.Options().name("Second"));
        second.startScreen(clip, 0, 10);
        second.startAudio(10);
        assertTrue("second session streams\n" + fixture.log(), fixture.sink.await(
                () -> fixture.sink.videoFrameCount() == 20
                        && fixture.sink.audioFrameCount() == 10, 5_000));
    }

    @Test public void sessionOfferThatCannotBeServedLeavesNoSessionAndNoPortBehind()
            throws Exception {
        int[] ports = ReceiverFixture.freeSessionPorts();
        fixture = new ReceiverFixture(builder ->
                builder.sessionPorts(ports[0], ports[1], ports[2], ports[3], ports[4]));
        FakeSender sender = fixture.sender(new FakeSender.Options().announcedTimingPort(70_000));
        sender.connect();
        sender.pair();
        assertThrows("a timing port that is no port is refused", SenderException.class,
                sender::setupSession);

        // The refused request opened no session: a stream set up next on the connection
        // belongs to a session of its own, which the sink hears open before anything else.
        sender.setupScreen();
        sender.startScreen(TestClip.load(), 0, 5);
        assertTrue(fixture.log(), fixture.sink.await(() -> fixture.sink.videoFrameCount() == 5,
                5_000));
        assertEquals(List.of("opened ", "videoFormat 640x360"), fixture.sink.events());

        sender.close();
        assertEquals(new TreeSet<>(), ReceiverFixture.awaitOnlyThreads(5_000, "airplay-accept"));
        // Bound without address reuse: a socket left open by the refused request would refuse.
        try (DatagramSocket timing = new DatagramSocket(null)) {
            timing.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), ports[4]));
        }
    }

    @Test public void receiverClosedWhileASessionOpensLeavesNothingBehind() throws Exception {
        fixture = new ReceiverFixture();
        // The receiver logs a SETUP on the control thread just before acting on it: closing
        // the receiver from there closes it between the request and the session it opens.
        fixture.onLog(line -> {
            if (line.startsWith("SETUP ")) fixture.receiver.close();
        });
        FakeSender sender = fixture.sender(new FakeSender.Options());
        sender.connect();
        sender.pair();

        assertThrows(IOException.class, sender::setupSession);

        assertEquals("threads left\n" + fixture.log(), new TreeSet<>(),
                ReceiverFixture.awaitOnlyThreads(5_000));
        List<String> events = fixture.sink.events();
        assertTrue("a session the sink heard open must be heard closed: " + events,
                events.isEmpty() || events.equals(List.of("opened Fake Sender",
                        "closed Fake Sender")));
    }
}
