package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.net.PeerGate;
import tv.mooncast.receiver.net.PeerRule;

/** Whose connection a screen stream takes, by the address it comes from. */
public final class VideoSourceTest {
    private static final String SENDER = "2001:db8:1:2::37";
    private static final String SAME_PREFIX = "2001:db8:1:2:a8bb:ccff:fedd:eeff";
    private static final String OTHER_PREFIX = "2001:db8:1:3::37";

    @Rule public final Timeout limit = Timeout.seconds(20);

    private final List<String> events = new CopyOnWriteArrayList<>();
    private final CountDownLatch ended = new CountDownLatch(1);
    private AutoCloseable open;

    @After public void stop() throws Exception {
        if (open != null) open.close();
    }

    @Test public void theScreenMayComeFromAnotherAddressOfTheSender() throws Exception {
        stream(new GivenListener(SAME_PREFIX, OTHER_PREFIX));
        assertTrue(ended.await(5, TimeUnit.SECONDS));
        assertEquals(List.of("frame from " + SAME_PREFIX, "ended null"), events);
    }

    @Test public void aConnectionFromElsewhereIsRefusedAndTheStreamStaysForTheSender()
            throws Exception {
        stream(new GivenListener(OTHER_PREFIX, "192.168.7.37", "fe80::1:2:3:4", SENDER));
        assertTrue(ended.await(5, TimeUnit.SECONDS));
        assertEquals("told once, however many were refused",
                List.of("refused", "frame from " + SENDER, "ended null"), events);
    }

    @Test public void theNetworkIsAskedFirst() throws Exception {
        List<String> log = new CopyOnWriteArrayList<>();
        stream(new GivenListener(SAME_PREFIX, SENDER), new PeerGate(
                peer -> peer.getHostAddress().endsWith(":37"), log::add));
        assertTrue(ended.await(5, TimeUnit.SECONDS));
        assertEquals(List.of("frame from " + SENDER, "ended null"), events);
        assertEquals(1, log.size());
    }

    @Test public void theSessionLogsARefusedConnectionWithoutItsAddress() throws Exception {
        InetAddress loopback = InetAddress.getLoopbackAddress();
        List<String> log = new CopyOnWriteArrayList<>();
        ReceiverConfig config = ReceiverConfig.builder("Test", ReceiverIdentity.generate())
                .bindAddress(loopback).log(new ReceiverLog() {
                    @Override public void info(String message) { log.add(message); }
                    @Override public void warn(String message, Throwable cause) {
                        log.add(message + ": " + cause);
                    }
                }).build();
        MirrorSession session = new MirrorSession(new AirPlayReceiver(config, new Deaf()),
                InetAddress.getByName(SENDER), loopback, null, new byte[16], "Sender", "Model",
                null, () -> { });
        open = session;
        session.open(0);
        int port = ((Long) session.setupStream(Map.of("type", 110L)).get("dataPort")).intValue();
        for (int i = 0; i < 2; i++) {
            try (Socket stranger = new Socket(loopback, port)) {
                stranger.setSoTimeout(5_000);
                assertEquals("closed", -1, stranger.getInputStream().read());
            }
        }
        assertEquals(1, log.stream().filter(line -> line.equals("Screen stream: a connection "
                + "refused, not from an address of the sender")).count());
    }

    private void stream(ServerSocket listener) {
        stream(listener, new PeerGate(PeerRule.ANYONE, line -> { }));
    }

    private void stream(ServerSocket listener, PeerGate gate) {
        try {
            VideoStreamReceiver receiver = new VideoStreamReceiver(listener, gate,
                    InetAddress.getByName(SENDER), null, new Heard(), () -> { },
                    TestThreads.printing());
            open = receiver;
            receiver.start();
        } catch (IOException malformed) {
            throw new AssertionError(malformed);
        }
    }

    private final class Heard implements VideoStreamReceiver.Listener {
        @Override public void onVideoConfiguration(byte[] record) { }

        @Override public void onVideoPayload(byte[] accessUnit, long senderTimeNs,
                long arrivalNanoTime) {
            events.add("frame from " + new String(accessUnit,
                    java.nio.charset.StandardCharsets.US_ASCII));
        }

        @Override public void onVideoConnectionRefused() { events.add("refused"); }

        @Override public void onVideoEnded(IOException failure) {
            events.add("ended " + failure);
            ended.countDown();
        }
    }

    /** A host that shows nothing. */
    private static final class Deaf implements MediaSink {
        @Override public void onSessionOpened(SessionInfo session) { }
        @Override public void onVideoFormat(VideoFormat format) { }
        @Override public void onVideoFrame(VideoFrame frame) { }
        @Override public void onVideoClosed() { }
        @Override public void onAudioFormat(AudioFormat format) { }
        @Override public void onAudioFrame(AudioFrame frame) { }
        @Override public void onAudioFlush() { }
        @Override public void onAudioClosed() { }
        @Override public void onVolume(double decibels) { }
        @Override public void onSessionClosed(SessionInfo session) { }
    }

    /** A listener the connections of the given addresses come to, in order, and no other. */
    private static final class GivenListener extends ServerSocket {
        private final LinkedBlockingQueue<String> sources;

        GivenListener(String... sources) throws IOException {
            this.sources = new LinkedBlockingQueue<>(List.of(sources));
        }

        @Override public Socket accept() throws IOException {
            String source = sources.poll();
            if (source == null || isClosed()) throw new SocketException("closed");
            return new GivenSocket(source);
        }
    }

    /** A connection from {@code source}, which sends one frame that names it and ends. */
    private static final class GivenSocket extends Socket {
        private final String source;

        GivenSocket(String source) { this.source = source; }

        @Override public InetAddress getInetAddress() {
            try {
                return InetAddress.getByName(source);
            } catch (IOException malformed) {
                throw new AssertionError(malformed);
            }
        }

        @Override public void setTcpNoDelay(boolean on) { }

        @Override public InputStream getInputStream() {
            byte[] packet = new byte[VideoStreamReceiver.HEADER_BYTES + source.length()];
            packet[0] = (byte) source.length();
            for (int i = 0; i < source.length(); i++) {
                packet[VideoStreamReceiver.HEADER_BYTES + i] = (byte) source.charAt(i);
            }
            return new ByteArrayInputStream(packet);
        }
    }
}
