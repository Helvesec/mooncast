package tv.mooncast.receiver.airplay;

import static org.junit.Assert.*;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.net.HttpRequest;
import tv.mooncast.receiver.net.HttpRequestReader;
import tv.mooncast.receiver.protocol.BplistCodec;

public final class SessionDacpTest {
    @Rule public final Timeout limit = Timeout.seconds(15);
    private static final String HEADERS = "DACP-ID: 1234\r\nActive-Remote: 7654321\r\n";

    @Test public void headersBeforeSetupTransferOnceAndSessionEndReleasesThem() throws Exception {
        AtomicInteger lookups = new AtomicInteger();
        AtomicInteger closed = new AtomicInteger();
        try (ServerSocket listener = new ServerSocket(0, 2, TestReceiver.LOOPBACK);
                TestReceiver receiver = new TestReceiver(config -> config.dacpDiscovery((id, answer) -> {
                    lookups.incrementAndGet();
                    answer.accept(new InetSocketAddress(TestReceiver.LOOPBACK, listener.getLocalPort()));
                    return closed::incrementAndGet;
                }))) {
            CompletableFuture<HttpRequest> got = answerDacp(listener);
            SessionInfo old;
            try (Socket control = receiver.connect(3000)) {
                assertEquals(200, TestReceiver.exchange(control,
                        "OPTIONS * RTSP/1.0\r\n" + HEADERS, new byte[0]));
                setup(control);
                old = receiver.session;
                LinkedBlockingQueue<MusicCommand.Result> results = new LinkedBlockingQueue<>();
                old.musicCommand(MusicCommand.PAUSE, results::add);
                assertEquals(MusicCommand.Result.ACCEPTED, results.poll(2, TimeUnit.SECONDS));
                assertEquals("/ctrl-int/1/pause", got.get(2, TimeUnit.SECONDS).path());
                assertEquals(1, lookups.get());
            }
            long until = System.nanoTime() + 2_000_000_000L;
            while (closed.get() == 0 && System.nanoTime() < until) Thread.sleep(5);
            assertTrue(old.over());
            assertEquals(1, closed.get());
            try (Socket next = receiver.connect(3000)) {
                setup(next);
                LinkedBlockingQueue<MusicCommand.Result> results = new LinkedBlockingQueue<>();
                old.musicCommand(MusicCommand.PLAY, results::add);
                assertEquals(MusicCommand.Result.CLOSED, results.poll(1, TimeUnit.SECONDS));
                receiver.session.musicCommand(MusicCommand.PAUSE, results::add);
                assertEquals(MusicCommand.Result.UNAVAILABLE, results.poll(1, TimeUnit.SECONDS));
                assertEquals(1, lookups.get());
            }
        }
    }

    @Test public void headersAfterSetupBelongToThatSession() throws Exception {
        AtomicInteger closed = new AtomicInteger();
        try (ServerSocket listener = new ServerSocket(0, 2, TestReceiver.LOOPBACK);
                TestReceiver receiver = new TestReceiver(config -> config.dacpDiscovery((id, answer) -> {
                    answer.accept(new InetSocketAddress(TestReceiver.LOOPBACK, listener.getLocalPort()));
                    return closed::incrementAndGet;
                })); Socket control = receiver.connect(3000)) {
            CompletableFuture<HttpRequest> got = answerDacp(listener);
            setup(control);
            assertEquals(200, TestReceiver.exchange(control,
                    "OPTIONS * RTSP/1.0\r\n" + HEADERS, new byte[0]));
            LinkedBlockingQueue<MusicCommand.Result> results = new LinkedBlockingQueue<>();
            receiver.session.musicCommand(MusicCommand.PLAY, results::add);
            assertEquals(MusicCommand.Result.ACCEPTED, results.poll(2, TimeUnit.SECONDS));
            assertEquals("/ctrl-int/1/play", got.get(2, TimeUnit.SECONDS).path());
        }
    }

    @Test public void anUnpairedAllowedOptionsRequestCannotStartDiscovery() throws Exception {
        AtomicInteger lookups = new AtomicInteger();
        try (TestReceiver receiver = new TestReceiver(config -> config.requirePairingCode(true)
                .pairingCodes(new tv.mooncast.receiver.protocol.PairingCodeListener() {
                    public void onCodeShown(String code) {}
                    public void onCodeHidden() {}
                }).dacpDiscovery((id, answer) -> { lookups.incrementAndGet(); return () -> {}; }));
                Socket control = receiver.connect(3000)) {
            assertEquals(200, TestReceiver.exchange(control,
                    "OPTIONS * RTSP/1.0\r\n" + HEADERS, new byte[0]));
            assertEquals(0, lookups.get());
        }
    }

    private static void setup(Socket control) throws Exception {
        assertEquals(200, TestReceiver.exchange(control,
                "SETUP rtsp://192.0.2.1/1 RTSP/1.0\r\n", BplistCodec.write(Map.of())));
    }

    private static CompletableFuture<HttpRequest> answerDacp(ServerSocket listener) {
        CompletableFuture<HttpRequest> result = new CompletableFuture<>();
        Thread peer = new Thread(() -> {
            try (Socket socket = listener.accept()) {
                HttpRequest request = new HttpRequestReader(socket.getInputStream(), 0).read();
                socket.getOutputStream().write("HTTP/1.1 204 OK\r\n\r\n"
                        .getBytes(StandardCharsets.US_ASCII));
                result.complete(request);
            } catch (Exception failure) { result.completeExceptionally(failure); }
        }, "test-session-dacp");
        peer.setDaemon(true);
        peer.start();
        return result;
    }
}
