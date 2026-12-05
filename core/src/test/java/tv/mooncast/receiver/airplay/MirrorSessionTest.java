package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.net.BindException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

public final class MirrorSessionTest {
    private static final InetAddress LOOPBACK = InetAddress.getLoopbackAddress();

    @Rule public final Timeout limit = Timeout.seconds(20);

    private final Events sink = new Events();
    private MirrorSession session;

    @After public void stop() throws InterruptedException {
        sink.releaseAudio.countDown();
        if (session != null) session.close();
        // A thread released just now must be gone before the next test counts threads.
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!streamThreads().isEmpty() && System.nanoTime() < deadline) Thread.sleep(2);
    }

    @Test public void playerStatesReachOnlyTheSessionThatOwnsTheSink() throws Exception {
        session = session(ReceiverConfig.builder("Test", ReceiverIdentity.generate())
                .bindAddress(LOOPBACK).build());
        session.tellTrackPlaybackState(TrackPlaybackState.PAUSED);
        assertTrue(sink.events.isEmpty());
        session.open(0);
        session.tellTrackPlaybackState(TrackPlaybackState.PAUSED);
        session.tellTrackPlaybackState(TrackPlaybackState.STOPPED);
        session.tellTrackPlaybackState(TrackPlaybackState.PLAYING);
        session.close();
        session.tellTrackPlaybackState(TrackPlaybackState.PAUSED);
        assertEquals(List.of("opened", "state PAUSED", "state STOPPED", "state PLAYING",
                "closed"), sink.events());
    }

    @Test public void aStreamSetUpAfterTheSessionClosedIsRefusedAndOpensNothing() throws Exception {
        session = session(ReceiverConfig.builder("Test", ReceiverIdentity.generate())
                .bindAddress(LOOPBACK).build());
        session.open(0);
        // The watchdog, or a sender taking over, closes the session while its own control
        // thread is about to handle a stream SETUP.
        session.close();
        assertEquals(List.of("opened", "closed"), sink.events);

        assertThrows(IOException.class, () -> session.setupStream(offer("type", 110L)));
        assertThrows(IOException.class,
                () -> session.setupStream(offer("type", 96L, "ct", 1L)));

        assertEquals("the sink hears nothing of a session that no longer holds it",
                List.of("opened", "closed"), sink.events);
        assertEquals("no stream thread is left waiting for a sender", new TreeSet<>(),
                streamThreads());
    }

    @Test public void anAudioStreamWhoseOutputIsStuckIsClosedAndFlushedInBoundedTime()
            throws Exception {
        session = session(ReceiverConfig.builder("Test", ReceiverIdentity.generate())
                .bindAddress(LOOPBACK).build());
        session.open(0);
        Map<String, Object> reply = session.setupStream(offer("type", 96L, "ct", 1L));
        // An output that keeps a frame for eight seconds whatever happens, as a blocking
        // write to a paused audio track does.
        sink.audioStuckMs = 8_000;
        try (DatagramSocket sender = new DatagramSocket(new InetSocketAddress(LOOPBACK, 0))) {
            // The sender says when its samples are due, then sends one frame.
            byte[] sync = new byte[20];
            sync[0] = (byte) 0x80;
            sync[1] = (byte) 0xd4;
            sync[11] = 1;
            sender.send(new DatagramPacket(sync, sync.length,
                    new InetSocketAddress(LOOPBACK, ((Long) reply.get("controlPort")).intValue())));
            Thread.sleep(200);
            byte[] frame = new byte[12 + 4];
            frame[0] = (byte) 0x80;
            frame[1] = 0x60;
            sender.send(new DatagramPacket(frame, frame.length,
                    new InetSocketAddress(LOOPBACK, ((Long) reply.get("dataPort")).intValue())));
        }
        assertTrue(sink.audioEntered.await(5, TimeUnit.SECONDS));

        long start = System.nanoTime();
        session.flushAudio(null);
        long flushMs = (System.nanoTime() - start) / 1_000_000L;
        start = System.nanoTime();
        session.teardownStreams(List.of(96L));
        long closeMs = (System.nanoTime() - start) / 1_000_000L;

        assertTrue("FLUSH waited " + flushMs + " ms for the output", flushMs < 1_000);
        assertTrue("TEARDOWN waited " + closeMs + " ms for the output", closeMs < 4_000);
        assertEquals(List.of("opened", "audioFormat", "audioFlush", "audioClosed"), sink.events());
    }

    /**
     * The first frame after a FLUSH that names its point goes out as soon as it confirms the
     * packet before the FLUSH. The output must hear of the FLUSH before that frame reaches it,
     * or its own flush, which takes a while here, throws the frame away with the sound of before.
     */
    @Test public void theOutputHearsOfAFlushBeforeTheFirstFrameThatFollowsIt() throws Exception {
        session = session(ReceiverConfig.builder("Test", ReceiverIdentity.generate())
                .bindAddress(LOOPBACK).build());
        session.open(0);
        Map<String, Object> reply = session.setupStream(offer("type", 96L, "ct", 1L));
        InetSocketAddress data = new InetSocketAddress(LOOPBACK,
                ((Long) reply.get("dataPort")).intValue());
        sink.audioFlushMs = 50;
        Thread flushing;
        try (DatagramSocket sender = new DatagramSocket(new InetSocketAddress(LOOPBACK, 0))) {
            // Sample 0 is due at 1 s; the sender sends sample 1000 next.
            byte[] sync = new byte[20];
            sync[0] = (byte) 0x80;
            sync[1] = (byte) 0xd4;
            sync[11] = 1;
            sync[18] = 0x03;
            sync[19] = (byte) 0xe8;
            sender.send(new DatagramPacket(sync, sync.length,
                    new InetSocketAddress(LOOPBACK, ((Long) reply.get("controlPort")).intValue())));
            Thread.sleep(20);
            sender.send(new DatagramPacket(frame(1, 1_000), 16, data));
            assertTrue(sink.audioEntered.await(5, TimeUnit.SECONDS));
            // The sender goes on where it went on counting its samples, some 30 ms later.
            long next = 1_000 + 30 * 44_100 / 1_000;
            flushing = new Thread(() -> session.flushAudio(FlushPoint.at(next)));
            flushing.start();
            assertTrue(sink.flushEntered.await(5, TimeUnit.SECONDS));
            sender.send(new DatagramPacket(frame(2, next), 16, data));
        }
        flushing.join(5_000);
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (sink.events().lastIndexOf("audioFrame") == sink.events().indexOf("audioFrame")
                && System.nanoTime() < deadline) {
            Thread.sleep(5);
        }
        assertEquals(List.of("opened", "audioFormat", "audioFrame", "audioFlush", "audioFrame"),
                sink.events());
    }

    /** A frame in clear of four bytes: sequence number and timestamp. */
    private static byte[] frame(int sequence, long timestamp) {
        byte[] frame = new byte[12 + 4];
        frame[0] = (byte) 0x80;
        frame[1] = 0x60;
        frame[2] = (byte) (sequence >> 8);
        frame[3] = (byte) sequence;
        for (int i = 0; i < 4; i++) frame[4 + i] = (byte) (timestamp >> (24 - 8 * i));
        return frame;
    }

    @Test public void anAudioOfferThatCannotBeServedLeavesNoPortBehind() throws Exception {
        int dataPort;
        int controlPort;
        try (DatagramSocket data = new DatagramSocket(new InetSocketAddress(LOOPBACK, 0));
                DatagramSocket control = new DatagramSocket(new InetSocketAddress(LOOPBACK, 0))) {
            dataPort = data.getLocalPort();
            controlPort = control.getLocalPort();
        }
        ReceiverConfig config = ReceiverConfig.builder("Test", ReceiverIdentity.generate())
                .bindAddress(LOOPBACK).sessionPorts(0, 0, dataPort, controlPort, 0).build();
        // A sender that encrypts and offers a vector of the wrong size.
        session = new MirrorSession(new AirPlayReceiver(config, sink), LOOPBACK, LOOPBACK,
                new StreamKeys(new byte[16], null), new byte[8], "Sender", "Model", null,
                () -> { });
        session.open(0);

        assertThrows(GeneralSecurityException.class,
                () -> session.setupStream(offer("type", 96L, "ct", 1L)));
        // The same two ports then go to a session that does not encrypt, whose offer names
        session.close();
        session = session(config);
        session.open(0);

        // a control port no datagram can be sent to.
        assertThrows(IllegalArgumentException.class, () -> session.setupStream(
                offer("type", 96L, "ct", 1L, "controlPort", 70_000L)));

        // Bound without address reuse: a socket the session left open would refuse these.
        try (DatagramSocket data = new DatagramSocket(null);
                DatagramSocket control = new DatagramSocket(null)) {
            data.bind(new InetSocketAddress(LOOPBACK, dataPort));
            control.bind(new InetSocketAddress(LOOPBACK, controlPort));
        }
        assertFalse(sink.events().contains("audioFormat"));
    }

    /**
     * A session says it is over from the moment it begins to end, before its streams close:
     * the sink hears of its end only after them, and may still have to act, on another
     * thread, on what it was told before.
     */
    @Test public void aSessionIsOverAsSoonAsItBeginsToEnd() throws Exception {
        session = session(ReceiverConfig.builder("Test", ReceiverIdentity.generate())
                .bindAddress(LOOPBACK).build());
        session.open(0);
        session.setupStream(offer("type", 96L, "ct", 1L));
        assertFalse("open", sink.opened.over());

        session.close();

        assertEquals(List.of("audioClosed over", "closed over"), sink.overAt());
    }

    @Test public void aVideoSessionIsOverBeforeItsVideoClosedCallback() throws Exception {
        session = session(ReceiverConfig.builder("Test", ReceiverIdentity.generate())
                .bindAddress(LOOPBACK).build());
        session.open(0);
        session.setupStream(offer("type", 110L));
        assertFalse("open", sink.opened.over());

        session.close();

        assertEquals(List.of("videoClosed over", "closed over"), sink.overAt());
    }

    @Test public void aSessionClosedBeforeItOpensStaysClosed() throws Exception {
        AirPlayReceiver receiver = new AirPlayReceiver(ReceiverConfig
                .builder("Test", ReceiverIdentity.generate()).bindAddress(LOOPBACK).build(), sink);
        session = new MirrorSession(receiver, LOOPBACK, LOOPBACK, null, new byte[16], "Sender",
                "Model", null, () -> { });
        // The host or another session's watchdog closes the connection between the moment
        // its SETUP creates the session and the moment it opens it.
        session.close();

        assertThrows(SessionClosedException.class, () -> session.open(0));

        assertEquals("the sink never hears of it", List.of(), sink.events());
        assertFalse("it does not hold the screen", receiver.release(session));
        assertEquals("it listens for no event connection", new TreeSet<>(),
                threads("airplay-events", "airplay-session"));
    }

    private MirrorSession session(ReceiverConfig config) {
        AirPlayReceiver receiver = new AirPlayReceiver(config, sink);
        return new MirrorSession(receiver, LOOPBACK, LOOPBACK, null, new byte[16], "Sender",
                "Model", null, () -> { });
    }

    private static Map<String, Object> offer(Object... keysAndValues) {
        Map<String, Object> offer = new HashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            offer.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return offer;
    }

    private static TreeSet<String> streamThreads() {
        return threads("airplay-video", "airplay-audio", "airplay-audio-control");
    }

    /** Which of the threads so named are alive. */
    private static TreeSet<String> threads(String... wanted) {
        TreeSet<String> names = new TreeSet<>();
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.isAlive() && List.of(wanted).contains(thread.getName())) {
                names.add(thread.getName());
            }
        }
        return names;
    }

    /** Records which callbacks the session makes, in order. */
    private static final class Events implements MediaSink {
        final List<String> events = new ArrayList<>();
        /** How long {@code onAudioFrame} keeps a frame, deaf to interrupts, unless released. */
        volatile long audioStuckMs;
        final CountDownLatch audioEntered = new CountDownLatch(1);
        final CountDownLatch releaseAudio = new CountDownLatch(1);
        /** How long {@code onAudioFlush} takes before the flush is done. */
        volatile long audioFlushMs;
        final CountDownLatch flushEntered = new CountDownLatch(1);
        /** The session the sink heard of last. */
        volatile SessionInfo opened;
        /** Whether that session said it was over, at each step of its end the sink heard. */
        private final List<String> overAt = new ArrayList<>();

        synchronized List<String> events() { return new ArrayList<>(events); }

        synchronized List<String> overAt() { return new ArrayList<>(overAt); }

        private void noteWhetherOver(String step, SessionInfo session) {
            overAt.add(step + (session != null && session.over() ? " over" : " not over"));
        }

        @Override public synchronized void onSessionOpened(SessionInfo session) {
            opened = session;
            events.add("opened");
        }
        @Override public synchronized void onVideoFormat(VideoFormat format) { events.add("videoFormat"); }
        @Override public synchronized void onVideoFrame(VideoFrame frame) { events.add("videoFrame"); }
        @Override public synchronized void onVideoClosed() {
            noteWhetherOver("videoClosed", opened);
            events.add("videoClosed");
        }
        @Override public synchronized void onAudioFormat(AudioFormat format) { events.add("audioFormat"); }
        @Override public void onAudioFrame(AudioFrame frame) {
            audioEntered.countDown();
            long deadline = System.nanoTime() + audioStuckMs * 1_000_000L;
            long left;
            while (releaseAudio.getCount() > 0 && (left = deadline - System.nanoTime()) > 0) {
                try {
                    releaseAudio.await(left, TimeUnit.NANOSECONDS);
                } catch (InterruptedException ignored) {
                    // Stuck means stuck.
                }
            }
            synchronized (this) {
                events.add("audioFrame");
            }
        }
        @Override public void onAudioFlush() {
            flushEntered.countDown();
            try {
                Thread.sleep(audioFlushMs);
            } catch (InterruptedException ignored) {
                // The flush is over early.
            }
            synchronized (this) {
                events.add("audioFlush");
            }
        }
        @Override public synchronized void onAudioClosed() {
            noteWhetherOver("audioClosed", opened);
            events.add("audioClosed");
        }
        @Override public synchronized void onTrackPlaybackState(TrackPlaybackState state) {
            events.add("state " + state);
        }
        @Override public synchronized void onVolume(double decibels) { events.add("volume"); }
        @Override public synchronized void onSessionClosed(SessionInfo session) {
            noteWhetherOver("closed", session);
            events.add("closed");
        }
    }
    @Test public void anAudioStreamThatCannotOpenLeavesNoPortBehind() throws Exception {
        try (DatagramSocket probe = new DatagramSocket(new InetSocketAddress(LOOPBACK, 0));
                DatagramSocket taken = new DatagramSocket(null)) {
            int dataPort = probe.getLocalPort();
            probe.close();
            // Bound without address reuse, so the session cannot share the control port.
            taken.bind(new InetSocketAddress(LOOPBACK, 0));
            session = session(ReceiverConfig.builder("Test", ReceiverIdentity.generate())
                    .bindAddress(LOOPBACK)
                    .sessionPorts(0, 0, dataPort, taken.getLocalPort(), 0).build());
            session.open(0);

            assertThrows(IOException.class,
                    () -> session.setupStream(offer("type", 96L, "ct", 1L)));

            try (DatagramSocket again = new DatagramSocket(null)) {
                again.bind(new InetSocketAddress(LOOPBACK, dataPort));
                assertTrue("the data port is free again", again.isBound());
            }
            assertFalse(sink.events.contains("audioFormat"));
        }
    }

    /**
     * The ports the system gives the datagrams of a session are the session's alone: no
     * other socket can be bound there, even one that asks to share. On Linux, a port bound
     * with SO_REUSEADDR could be given again to a bind to port 0 that asked for it too, the
     * session's own among them, and the datagrams of that port all went to the socket bound
     * last: the control socket of the sound, bound after the data socket, took the frames.
     */
    @Test public void theDatagramPortsTheSystemGivesASessionAreNotShared() throws Exception {
        session = session(ReceiverConfig.builder("Test", ReceiverIdentity.generate())
                .bindAddress(LOOPBACK).build());
        try (DatagramSocket senderTiming = new DatagramSocket(new InetSocketAddress(LOOPBACK, 0))) {
            Map<String, Object> opened = session.open(senderTiming.getLocalPort());
            Map<String, Object> audio = session.setupStream(offer("type", 96L, "ct", 1L));
            for (Object port : List.of(opened.get("timingPort"), audio.get("dataPort"),
                    audio.get("controlPort"))) {
                InetSocketAddress given = new InetSocketAddress(LOOPBACK, ((Long) port).intValue());
                try (DatagramSocket other = new DatagramSocket(null)) {
                    other.setReuseAddress(true);
                    assertThrows("port " + port + " is shared", BindException.class,
                            () -> other.bind(given));
                }
            }
        }
    }

}
