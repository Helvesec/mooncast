package tv.mooncast.receiver.airplay;

import static org.junit.Assert.*;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.io.ByteArrayInputStream;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.net.HttpRequest;
import tv.mooncast.receiver.net.HttpRequestReader;

/** The fallback property can fail without disabling the sender's playback controls. */
public final class PositionFallbackTest {
    @Rule public final Timeout limit = Timeout.seconds(10);

    @Test public void first400StopsOnlyPositionsUntilTheSessionEnds() throws Exception {
        try (Fixture f = new Fixture()) {
            assertEquals(MusicCommand.Result.REJECTED, f.exchange(MusicCommand.position(20_000), 400));
            for (int i = 0; i < 3; i++) {
                assertEquals(MusicCommand.Result.REJECTED,
                        f.submit(MusicCommand.position(30_000 + i)).get(1, TimeUnit.SECONDS));
                f.noConnection();
                assertEquals(1, f.journal.count("DACP position stopped reason=status_400"));
                assertEquals(i + 1, f.journal.count("skipped reason=position_stopped"));
                assertEquals(1, f.journal.count("DACP sent POSITION"));
                assertEquals(1, f.journal.count(" ms REJECTED"));
            }
            for (MusicCommand command : new MusicCommand[] {MusicCommand.PLAY, MusicCommand.PAUSE,
                    MusicCommand.PLAY_PAUSE, MusicCommand.NEXT, MusicCommand.PREVIOUS}) {
                assertEquals(MusicCommand.Result.ACCEPTED, f.exchange(command, 200));
            }
            f.commands.close();
            assertEquals(MusicCommand.Result.CLOSED,
                    f.submit(MusicCommand.position(40_000)).get(1, TimeUnit.SECONDS));
            f.openSession();
            assertEquals(MusicCommand.Result.ACKNOWLEDGED,
                    f.exchange(MusicCommand.position(50_000), 200));
        }
    }

    @Test public void aDifferentRefusalDoesNotDisableTheProperty() throws Exception {
        try (Fixture f = new Fixture()) {
            assertEquals(MusicCommand.Result.REJECTED, f.exchange(MusicCommand.position(20_000), 403));
            assertEquals(MusicCommand.Result.ACKNOWLEDGED,
                    f.exchange(MusicCommand.position(30_000), 204));
        }
    }

    @Test public void anEventListenerWithoutAConnectionStillUsesDacp() throws Exception {
        try (Fixture f = new Fixture()) {
            f.commands.events(new EventCommands(new ReceiverInfo(f.config), ReceiverLog.NONE));
            assertEquals(MusicCommand.Result.ACKNOWLEDGED,
                    f.exchange(MusicCommand.position(0), 200));
            assertEquals(MusicCommand.Result.REJECTED, f.exchange(MusicCommand.position(10_000), 400));
            assertEquals(MusicCommand.Result.REJECTED,
                    f.submit(MusicCommand.position(20_000)).get(1, TimeUnit.SECONDS));
            f.noConnection();
        }
    }

    private static final class Fixture implements AutoCloseable {
        final InetAddress peer = InetAddress.getLoopbackAddress();
        final ServerSocket listener;
        final ReceiverConfig config;
        SessionCommands commands;
        final EventCommandsTest.Journal journal = new EventCommandsTest.Journal();

        Fixture() throws Exception {
            listener = new ServerSocket(0, 4, peer);
            config = ReceiverConfig.builder("fixture", ReceiverIdentity.generate())
                    .dacpDiscovery((instance, answer) -> {
                        answer.accept(new InetSocketAddress(peer, listener.getLocalPort()));
                        return () -> {};
                    }).build();
            openSession();
        }

        void openSession() throws Exception {
            commands = new SessionCommands();
            commands.dacp(new DacpRemote(config, peer, journal));
            commands.headers(new HttpRequestReader(new ByteArrayInputStream(
                    ("OPTIONS * RTSP/1.0\r\nDACP-ID: 1234\r\nActive-Remote: 7654321\r\n\r\n")
                            .getBytes(StandardCharsets.US_ASCII)), 0).read());
        }

        CompletableFuture<MusicCommand.Result> submit(MusicCommand command) {
            CompletableFuture<MusicCommand.Result> answer = new CompletableFuture<>();
            commands.submit(command, answer::complete);
            return answer;
        }

        MusicCommand.Result exchange(MusicCommand command, int status) throws Exception {
            listener.setSoTimeout(2_000);
            CompletableFuture<MusicCommand.Result> answer = submit(command);
            try (Socket socket = listener.accept()) {
                socket.setSoTimeout(2_000);
                HttpRequest request = new HttpRequestReader(socket.getInputStream(), 0).read();
                assertNotNull(request);
                if (command.movesPosition()) {
                    assertEquals("/ctrl-int/1/setproperty", request.path());
                    assertEquals("dacp.playingtime=" + command.positionMs(), request.query());
                } else assertEquals("/ctrl-int/1/" + command.request(), request.path());
                socket.getOutputStream().write(("HTTP/1.1 " + status + " Reply\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
            }
            return answer.get(2, TimeUnit.SECONDS);
        }

        void noConnection() throws Exception {
            listener.setSoTimeout(100);
            assertThrows(SocketTimeoutException.class, listener::accept);
        }

        @Override public void close() throws Exception {
            commands.close();
            listener.close();
        }
    }
}
