package tv.mooncast.receiver.airplay;

import static org.junit.Assert.*;
import java.io.ByteArrayInputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.net.HttpRequest;
import tv.mooncast.receiver.net.HttpRequestReader;

/** A remote transport is one cleanup step, never a prerequisite for releasing a session. */
public final class RemoteCleanupTest {
    @Rule public final Timeout limit = Timeout.seconds(15);
    private static final String HEADERS = "OPTIONS * RTSP/1.0\r\n"
            + "DACP-ID: 1234\r\nActive-Remote: 7654321\r\n";

    @Test public void failingRemoteCleanupStillReleasesAllSessionPorts() throws Exception {
        int[] ports = TestReceiver.freeSessionPorts();
        AtomicInteger ended = new AtomicInteger();
        try (TestReceiver receiver = new TestReceiver(config -> config
                .sessionPorts(ports[0], ports[1], ports[2], ports[3], ports[4])
                .dacpDiscovery((id, answer) -> () -> {
                    ended.incrementAndGet();
                    throw new OutOfMemoryError("fixture remote cleanup");
                })); TestSession first = new TestSession(receiver, false)) {
            assertEquals(200, TestReceiver.exchange(first.control, HEADERS, new byte[0]));
            SessionInfo former = receiver.session;
            receiver.receiver.closeSession(former);
            assertTrue(former.over());
            assertEquals(1, ended.get());
            assertTrue(first.closedByTheReceiver(2000));
            try (TestSession next = new TestSession(receiver, false)) {
                assertEquals(first.eventPort, next.eventPort);
                assertEquals(first.videoPort, next.videoPort);
                assertEquals(first.audioPort, next.audioPort);
                assertEquals(first.audioControlPort, next.audioControlPort);
            }
        }
    }

    @Test public void externalCloseDefersRemoteCleanupToTheProtectedControlThread() throws Exception {
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch ended = new CountDownLatch(1);
        try (TestReceiver receiver = new TestReceiver(config -> config
                .dacpDiscovery((id, answer) -> () -> {
                    ended.countDown();
                    throw new OutOfMemoryError("fixture pending cleanup");
                })); Socket control = receiver.connect(3000)) {
            assertEquals(200, TestReceiver.exchange(control, HEADERS, new byte[0]));
            receiver.logHook = line -> {
                if (!line.startsWith("SET_PARAMETER text/parameters")) return;
                inside.countDown();
                try { assertTrue(release.await(3, TimeUnit.SECONDS)); }
                catch (InterruptedException stop) { Thread.currentThread().interrupt(); }
            };
            TestReceiver.send(control, "SET_PARAMETER * RTSP/1.0\r\n"
                    + "Content-Type: text/parameters\r\n",
                    "volume: -10\r\n".getBytes(StandardCharsets.US_ASCII));
            assertTrue(inside.await(2, TimeUnit.SECONDS));
            try {
                receiver.receiver.close();
                assertEquals(1, ended.getCount());
            } finally { release.countDown(); }
            assertTrue(ended.await(2, TimeUnit.SECONDS));
            assertEquals(0, receiver.receiver.connections());
        } finally { release.countDown(); }
    }

    @Test public void aFailingDiscoveryCloseStillClosesTheCommandSocket() throws Exception {
        try (ServerSocket listener = new ServerSocket(0, 1, TestReceiver.LOOPBACK)) {
            ReceiverConfig config = ReceiverConfig.builder("fixture", ReceiverIdentity.generate())
                    .dacpDiscovery((id, answer) -> {
                        answer.accept(new InetSocketAddress(TestReceiver.LOOPBACK,
                                listener.getLocalPort()));
                        return () -> { throw new OutOfMemoryError("fixture lookup cleanup"); };
                    }).build();
            DacpRemote remote = new DacpRemote(config, TestReceiver.LOOPBACK, config.log);
            remote.accept(headers());
            CompletableFuture<MusicCommand.Result> result = new CompletableFuture<>();
            remote.submit(MusicCommand.PAUSE, result::complete);
            try (Socket peer = listener.accept()) {
                // Earlier than DACP's 1500 ms deadline: cleanup itself must close it.
                peer.setSoTimeout(300);
                assertNotNull(new HttpRequestReader(peer.getInputStream(), 0).read());
                try { remote.close(); fail("fixture must report its failure"); }
                catch (OutOfMemoryError expected) { }
                assertEquals(-1, peer.getInputStream().read());
                assertEquals(MusicCommand.Result.CLOSED, result.get(2, TimeUnit.SECONDS));
            }
        }
    }

    private static HttpRequest headers() throws Exception {
        return new HttpRequestReader(new ByteArrayInputStream((HEADERS + "\r\n")
                .getBytes(StandardCharsets.US_ASCII)), 0).read();
    }
}
