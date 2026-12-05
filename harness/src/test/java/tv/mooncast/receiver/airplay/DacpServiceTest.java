package tv.mooncast.receiver.airplay;

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.net.HttpRequest;
import tv.mooncast.receiver.net.HttpRequestReader;

/** A synthetic sender's DNS-SD resolution and HTTP DACP service, over real loopback sockets. */
public class DacpServiceTest {
    @Rule public final Timeout limit = Timeout.seconds(10);

    @Test public void android11ResolutionReachesTheServiceAndAllFourMusicCommands() throws Exception {
        try (Sender sender = new Sender()) {
            InetAddress resolved = InetAddress.getByName("fe80::1234");
            DacpDiscovery discovery = (instance, answer) -> {
                assertTrue(DacpDiscovery.sameType("._dacp._tcp"));
                assertTrue(DacpDiscovery.sameInstance(instance, "iTunes_Ctrl_00000abc"));
                answer.accept(new InetSocketAddress(
                        resolved, sender.port()));
                return () -> {};
            };
            ReceiverConfig config = ReceiverConfig.builder("Receiver", ReceiverIdentity.generate())
                    .dacpDiscovery(discovery).build();
            // Android may omit the IPv6 scope; only its port is used with the control peer.
            try (DacpRemote remote = new DacpRemote(config,
                    InetAddress.getLoopbackAddress(), ReceiverLog.NONE)) {
                remote.accept(headers());
                List<MusicCommand> commands = List.of(MusicCommand.PAUSE, MusicCommand.PLAY,
                        MusicCommand.NEXT, MusicCommand.PREVIOUS);
                List<String> paths = List.of("pause", "play", "nextitem", "previtem");
                for (int i = 0; i < commands.size(); i++) {
                    CompletableFuture<MusicCommand.Result> result = new CompletableFuture<>();
                    remote.submit(commands.get(i), result::complete);
                    assertEquals(MusicCommand.Result.ACCEPTED, result.get(2, TimeUnit.SECONDS));
                    HttpRequest request = sender.seen.poll(2, TimeUnit.SECONDS);
                    assertNotNull(request);
                    assertEquals("/ctrl-int/1/" + paths.get(i), request.path());
                    assertEquals("2468", request.header("Active-Remote"));
                }
                assertFalse(sender.failed.isCompletedExceptionally());
            }
        }
    }

    private static HttpRequest headers() throws Exception {
        return new HttpRequestReader(new ByteArrayInputStream(("OPTIONS * RTSP/1.0\r\n"
                + "DACP-ID: ABC\r\nActive-Remote: 2468\r\n\r\n")
                .getBytes(StandardCharsets.US_ASCII)), 0).read();
    }

    private static final class Sender implements AutoCloseable {
        final ServerSocket listener = new ServerSocket(0, 2, InetAddress.getLoopbackAddress());
        final LinkedBlockingQueue<HttpRequest> seen = new LinkedBlockingQueue<>();
        final CompletableFuture<Void> failed = new CompletableFuture<>();
        final Thread worker;
        Sender() throws Exception {
            worker = new Thread(() -> {
                try {
                    for (int i = 0; i < 4; i++) {
                        try (Socket socket = listener.accept()) {
                            socket.setSoTimeout(2_000);
                            seen.add(new HttpRequestReader(socket.getInputStream(), 0).read());
                            socket.getOutputStream().write("HTTP/1.1 204 No Content\r\n\r\n"
                                    .getBytes(StandardCharsets.US_ASCII));
                        }
                    }
                    failed.complete(null);
                } catch (Exception failure) {
                    if (!listener.isClosed()) failed.completeExceptionally(failure);
                }
            }, "test-dacp-service");
            worker.setDaemon(true);
            worker.start();
        }
        int port() { return listener.getLocalPort(); }
        @Override public void close() throws Exception {
            listener.close();
            worker.join(3_000);
            assertFalse(worker.isAlive());
        }
    }
}
