package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

/**
 * A fault nobody expected, of the host or of the receiver, on a thread of the receiver
 * while a sender mirrors: the session of that thread falls as a session ends, the log
 * names the thread, and the next sender is served on the same ports. The receiver has the
 * fixed session ports of the application, so a port a fallen session kept would refuse
 * the next one.
 */
public final class ThreadFaultsTest {
    @Rule public final Timeout limit = Timeout.seconds(60);

    private ReceiverFixture fixture;
    /** Set for the gate of the receiver to fail the next time it is asked. */
    private final AtomicBoolean gateFails = new AtomicBoolean();

    @After public void stop() {
        if (fixture != null) fixture.close();
    }

    private void start() throws IOException {
        int[] ports = ReceiverFixture.freeSessionPorts();
        fixture = new ReceiverFixture(builder -> builder
                .sessionPorts(ports[0], ports[1], ports[2], ports[3], ports[4])
                .peerRule(peer -> {
                    if (gateFails.getAndSet(false)) throw fault();
                    return true;
                }));
        fixture.sink.discardVideoFrames();
    }

    private static IllegalStateException fault() {
        return new IllegalStateException("a fault of the trial");
    }

    /** The log fails, once, on the thread that writes a line that starts with {@code start}. */
    private void theLogFailsAt(String start) {
        AtomicBoolean once = new AtomicBoolean(true);
        fixture.onLog(line -> {
            if (line.startsWith(start) && once.getAndSet(false)) throw fault();
        });
    }

    /** A sender that mirrors and plays sound without end, some of both already received. */
    private FakeSender flowingSender() throws Exception {
        FakeSender sender = fixture.streamingSender(new FakeSender.Options());
        sender.startScreen(TestClip.load(), 60, 100_000);
        sender.startAudio(100_000);
        assertTrue(fixture.sink.await(() -> fixture.sink.videoFrameCount() >= 5
                && fixture.sink.audioFrameCount() >= 5, 5_000));
        return sender;
    }

    private void assertTheSessionFellAndTheNextIsServed(FakeSender fallen, String thread)
            throws Exception {
        assertTrue("the sink hears the session end\n" + fixture.log(),
                fixture.sink.awaitEvent("closed Fake Sender", 5_000));
        assertTrue("the sender sees its connection close", fallen.awaitClosedByReceiver(5_000));
        assertTrue("the log names the thread\n" + fixture.log(), logged("! Thread " + thread
                + " failed: what it served is closed: java.lang.IllegalStateException: "
                + "a fault of the trial"));
        assertEquals("no thread of the session is left", new TreeSet<>(),
                ReceiverFixture.awaitOnlyThreads(5_000, "airplay-accept"));
        fallen.close();
        assertTheNextSenderIsServed();
    }

    /** True once the log holds {@code line}: a thread closes what it served before it writes. */
    private boolean logged(String line) throws InterruptedException {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!fixture.log().contains(line) && System.nanoTime() < deadline) Thread.sleep(5);
        return fixture.log().contains(line);
    }

    /** A whole session, pictures and sound, on the ports the receiver has for every session. */
    private void assertTheNextSenderIsServed() throws Exception {
        int pictures = fixture.sink.videoFrameCount();
        int sound = fixture.sink.audioFrameCount();
        FakeSender next = fixture.streamingSender(new FakeSender.Options().name("Next"));
        next.startScreen(TestClip.load(), 120, 30);
        next.startAudio(40);
        assertTrue("the next sender mirrors and is heard\n" + fixture.log(),
                fixture.sink.await(() -> fixture.sink.videoFrameCount() >= pictures + 30
                        && fixture.sink.audioFrameCount() >= sound + 40, 10_000));
        next.teardownStreams();
        assertTrue(next.teardownSession(5_000));
        assertTrue(fixture.sink.saw("closed Next"));
        assertEquals(1, ReceiverFixture.threadCount("airplay-accept"));
    }

    @Test public void aDecoderThatFailsOnAPictureCostsItsSessionAndNoOther() throws Exception {
        start();
        FakeSender sender = flowingSender();
        AtomicBoolean once = new AtomicBoolean(true);
        fixture.sink.videoHook((index, frame) -> {
            if (once.getAndSet(false)) throw fault();
        });

        assertTheSessionFellAndTheNextIsServed(sender, "airplay-video");
        assertTrue("the streams ended by their ordinary ends", fixture.sink.saw("videoClosed")
                && fixture.sink.saw("audioClosed"));
    }

    @Test public void anOutputThatFailsOnAFrameOfSoundCostsItsSessionAndNoOther()
            throws Exception {
        start();
        FakeSender sender = flowingSender();
        AtomicBoolean once = new AtomicBoolean(true);
        fixture.sink.audioHook(() -> {
            if (once.getAndSet(false)) throw fault();
        });

        assertTheSessionFellAndTheNextIsServed(sender, "airplay-audio");
        assertTrue(fixture.sink.saw("videoClosed") && fixture.sink.saw("audioClosed"));
    }

    @Test public void aFaultWhereTheClockOfTheSenderIsMeasuredCostsItsSessionAndNoOther()
            throws Exception {
        start();
        theLogFailsAt("Sender clock measured");
        FakeSender sender = fixture.sender(new FakeSender.Options());
        sender.connect();
        sender.info();
        sender.pair();
        try {
            sender.setupSession();
        } catch (IOException cut) {
            // The clock was measured, and the session fell, before the answer was written.
        }

        assertTheSessionFellAndTheNextIsServed(sender, "airplay-timing");
    }

    @Test public void aFaultWhileARequestIsServedCostsItsSessionAndNoOther() throws Exception {
        start();
        FakeSender sender = fixture.sender(new FakeSender.Options());
        sender.connect();
        sender.info();
        sender.pair();
        sender.setupSession();
        sender.setupScreen();
        sender.setupAudio();
        theLogFailsAt("Sender started streaming");

        assertThrows("the request is not answered", IOException.class, sender::record);

        assertTheSessionFellAndTheNextIsServed(sender, "airplay-control");
        assertTrue(fixture.sink.saw("videoClosed") && fixture.sink.saw("audioClosed"));
    }

    @Test public void aFaultWhereAConnectionIsAcceptedLeavesTheReceiverAccepting()
            throws Exception {
        start();
        gateFails.set(true);
        FakeSender unlucky = fixture.sender(new FakeSender.Options());
        // Connected as far as its system knows; the receiver closes it unread.
        assertThrows(IOException.class, () -> {
            unlucky.connect();
            unlucky.info();
        });
        assertTrue(fixture.log(), logged("! Thread airplay-accept failed: it goes on after a "
                + "pause: java.lang.IllegalStateException: a fault of the trial"));

        assertTheNextSenderIsServed();
    }
}
