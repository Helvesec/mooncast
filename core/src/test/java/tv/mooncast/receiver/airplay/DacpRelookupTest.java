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
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import tv.mooncast.receiver.net.HttpRequest;
import tv.mooncast.receiver.net.HttpRequestReader;

/** A sender may publish a new port after the first resolved service stops listening. */
public class DacpRelookupTest {
    private static final InetAddress PEER = InetAddress.getLoopbackAddress();
    private static final String IDENTIFIER = "0123456789ABCDEF";
    private static final String TOKEN = "1876543210";
    private static final String RETRY = "Music remote: DACP connection failed; "
            + "looking for the sender's service once more";

    @Test public void aMovedPortIsLookedUpOnceAndOnlyTheNextPressUsesIt() throws Exception {
        try (Fixture f = new Fixture(); Sender moved = new Sender("HTTP/1.1 204\r\n\r\n")) {
            f.headers();
            f.answers.get(0).accept(stoppedService());
            // Repeated headers do not start a search. The refused connection does.
            f.headers();
            assertEquals(1, f.answers.size());
            assertEquals(MusicCommand.Result.UNAVAILABLE, f.command(MusicCommand.PAUSE));
            assertEquals(2, f.answers.size());
            assertEquals(List.of("iTunes_Ctrl_" + IDENTIFIER, "iTunes_Ctrl_" + IDENTIFIER),
                    f.instances);
            assertEquals(1, f.closedLookups.get());
            assertEquals(1, f.log.stream().filter(RETRY::equals).count());
            assertEquals(MusicCommand.Result.UNAVAILABLE, f.command(MusicCommand.PLAY));
            assertTrue(f.log.contains("Music remote: DACP sender service lookup "
                    + "is still in progress"));
            f.answers.get(1).accept(moved.endpoint());
            try {
                moved.request.get(100, TimeUnit.MILLISECONDS);
                fail("A new endpoint must not replay the failed viewer command");
            } catch (TimeoutException expected) { }
            assertEquals(MusicCommand.Result.ACCEPTED, f.command(MusicCommand.PLAY));
            HttpRequest sent = moved.request.get(2, TimeUnit.SECONDS);
            assertEquals("/ctrl-int/1/play", sent.path());
            assertEquals(TOKEN, sent.header("Active-Remote"));
            assertEquals(2, f.answers.size());
            assertFalse(f.log.toString().contains(IDENTIFIER));
            assertFalse(f.log.toString().contains(TOKEN));
            assertFalse(f.log.toString().contains(PEER.getHostAddress()));
        }
    }

    @Test public void aSecondUnavailablePortDoesNotStartAThirdSearch() throws Exception {
        try (Fixture f = new Fixture()) {
            f.headers();
            f.answers.get(0).accept(stoppedService());
            assertEquals(MusicCommand.Result.UNAVAILABLE, f.command(MusicCommand.PAUSE));
            assertEquals(2, f.answers.size());
            f.answers.get(1).accept(stoppedService());
            for (int press = 0; press < 3; press++) {
                f.headers();
                assertEquals(MusicCommand.Result.UNAVAILABLE, f.command(MusicCommand.PAUSE));
            }
            assertEquals(2, f.answers.size());
            assertEquals(1, f.log.stream().filter(RETRY::equals).count());
            assertFalse(f.log.toString().contains("DACP sent"));
        }
    }

    @Test public void aFailedSecondLookupKeepsThePortThatAnswersAgain() throws Exception {
        for (int failure = 0; failure < 3; failure++) {
            try (Fixture f = new Fixture()) {
                f.headers();
                InetSocketAddress oldPort = stoppedService();
                f.answers.get(0).accept(oldPort);
                if (failure == 2) f.onRelookup = () -> { throw new IllegalStateException(); };
                assertEquals(MusicCommand.Result.UNAVAILABLE, f.command(MusicCommand.PAUSE));
                assertEquals(2, f.answers.size());
                if (failure == 0) f.answers.get(1).failed(DacpDiscovery.Failure.NOT_SEEN);
                if (failure == 1) f.answers.get(1).accept(new InetSocketAddress(PEER, 0));
                try (Sender back = new Sender("HTTP/1.1 204\r\n\r\n", oldPort.getPort())) {
                    assertEquals(MusicCommand.Result.ACCEPTED, f.command(MusicCommand.PLAY));
                    assertEquals("/ctrl-int/1/play", back.request.get(2, TimeUnit.SECONDS).path());
                }
                assertEquals(2, f.answers.size());
                assertEquals(1, f.log.stream().filter(RETRY::equals).count());
            }
        }
    }

    @Test public void retiredLookupAnswersCannotReplaceTheNewPort() throws Exception {
        try (Fixture f = new Fixture(); Sender moved = new Sender("HTTP/1.1 204\r\n\r\n")) {
            f.headers();
            InetSocketAddress oldPort = stoppedService();
            DacpDiscovery.Answer retired = f.answers.get(0);
            retired.accept(oldPort);
            assertEquals(MusicCommand.Result.UNAVAILABLE, f.command(MusicCommand.PAUSE));
            assertEquals(2, f.answers.size());
            retired.accept(oldPort);
            retired.failed(DacpDiscovery.Failure.NOT_SEEN);
            assertEquals(MusicCommand.Result.UNAVAILABLE, f.command(MusicCommand.NEXT));
            assertTrue(f.log.contains("Music remote: DACP sender service lookup "
                    + "is still in progress"));
            f.answers.get(1).accept(moved.endpoint());
            retired.accept(oldPort);
            retired.failed(DacpDiscovery.Failure.NOT_SEEN);
            assertEquals(MusicCommand.Result.ACCEPTED, f.command(MusicCommand.NEXT));
            assertEquals("/ctrl-int/1/nextitem", moved.request.get(2, TimeUnit.SECONDS).path());
        }
    }

    @Test public void closeCancelsTheNewSearchAndRejectsLateAnswers() throws Exception {
        try (Fixture f = new Fixture()) {
            f.headers();
            f.answers.get(0).accept(stoppedService());
            assertEquals(MusicCommand.Result.UNAVAILABLE, f.command(MusicCommand.PAUSE));
            assertEquals(2, f.answers.size());
            f.remote.close();
            assertEquals(2, f.closedLookups.get());
            int logged = f.log.size();
            f.answers.get(1).accept(new InetSocketAddress(PEER, 3000));
            f.answers.get(1).failed(DacpDiscovery.Failure.NOT_SEEN);
            assertEquals(logged, f.log.size());
            f.headers();
            assertEquals(MusicCommand.Result.CLOSED, f.command(MusicCommand.PLAY));
            assertEquals(2, f.answers.size());
            assertEquals(2, f.closedLookups.get());
        }
    }

    @Test public void aSynchronousCloseWhileRelookingUpClosesTheReturnedHandle() throws Exception {
        try (Fixture f = new Fixture()) {
            f.headers();
            f.answers.get(0).accept(stoppedService());
            f.onRelookup = f.remote::close;
            assertEquals(MusicCommand.Result.CLOSED, f.command(MusicCommand.PAUSE));
            assertEquals(2, f.answers.size());
            assertEquals(2, f.closedLookups.get());
            assertEquals(MusicCommand.Result.CLOSED, f.command(MusicCommand.PLAY));
        }
    }

    @Test public void aConnectedFailureOrRefusalDoesNotRelookupOrRepeatTheCommand()
            throws Exception {
        String[] responses = {null, "HTTP/1.1 bad\r\n\r\n", "HTTP/1.1 403\r\n\r\n"};
        for (String response : responses) {
            try (Fixture f = new Fixture(); Sender sender = new Sender(response)) {
                f.headers();
                f.answers.get(0).accept(sender.endpoint());
                MusicCommand.Result expected = response != null && response.contains("403")
                        ? MusicCommand.Result.REJECTED : MusicCommand.Result.TIMED_OUT;
                assertEquals(expected, f.command(MusicCommand.PAUSE));
                assertEquals("/ctrl-int/1/pause", sender.request.get(2, TimeUnit.SECONDS).path());
                assertEquals(1, f.answers.size());
                assertFalse(f.log.contains(RETRY));
            }
        }
    }

    private static InetSocketAddress stoppedService() throws Exception {
        try (ServerSocket listener = new ServerSocket(0, 1, PEER)) {
            return new InetSocketAddress(PEER, listener.getLocalPort());
        }
    }

    private static final class Fixture implements AutoCloseable {
        final List<DacpDiscovery.Answer> answers = new CopyOnWriteArrayList<>();
        final List<String> instances = new CopyOnWriteArrayList<>();
        final List<String> log = new CopyOnWriteArrayList<>();
        final AtomicInteger closedLookups = new AtomicInteger();
        volatile Runnable onRelookup = () -> { };
        final DacpRemote remote = new DacpRemote(ReceiverConfig.builder("Receiver",
                ReceiverIdentity.generate()).dacpDiscovery((instance, answer) -> {
                    instances.add(instance);
                    answers.add(answer);
                    if (answers.size() == 2) onRelookup.run();
                    return closedLookups::incrementAndGet;
                }).build(), PEER, new ReceiverLog() {
                    @Override public void info(String message) { log.add(message); }
                    @Override public void warn(String message, Throwable cause) {
                        log.add(message);
                    }
                });
        void headers() throws Exception {
            String text = "OPTIONS * RTSP/1.0\r\nDACP-ID: " + IDENTIFIER
                    + "\r\nActive-Remote: " + TOKEN + "\r\n\r\n";
            remote.accept(new HttpRequestReader(new ByteArrayInputStream(
                    text.getBytes(StandardCharsets.US_ASCII)), 0).read());
        }
        MusicCommand.Result command(MusicCommand command) throws Exception {
            CompletableFuture<MusicCommand.Result> result = new CompletableFuture<>();
            remote.submit(command, result::complete);
            return result.get(3, TimeUnit.SECONDS);
        }
        @Override public void close() { remote.close(); }
    }

    private static final class Sender implements AutoCloseable {
        final ServerSocket listener;
        final CompletableFuture<HttpRequest> request = new CompletableFuture<>();
        final CompletableFuture<Void> stop = new CompletableFuture<>();
        volatile Socket socket;
        final Thread worker;
        Sender(String response) throws Exception { this(response, 0); }
        Sender(String response, int port) throws Exception {
            listener = new ServerSocket(port, 1, PEER);
            worker = new Thread(() -> {
                try (Socket accepted = listener.accept()) {
                    socket = accepted;
                    request.complete(new HttpRequestReader(accepted.getInputStream(), 0).read());
                    if (response == null) stop.get(3, TimeUnit.SECONDS);
                    else accepted.getOutputStream().write(
                            response.getBytes(StandardCharsets.US_ASCII));
                } catch (Exception failure) {
                    if (!listener.isClosed()) request.completeExceptionally(failure);
                }
            }, "test-dacp-new-port");
            worker.setDaemon(true);
            worker.start();
        }
        InetSocketAddress endpoint() {
            return new InetSocketAddress(PEER, listener.getLocalPort());
        }
        @Override public void close() throws Exception {
            stop.complete(null);
            listener.close();
            if (socket != null) socket.close();
            worker.join(3_000);
            assertFalse(worker.isAlive());
        }
    }
}
