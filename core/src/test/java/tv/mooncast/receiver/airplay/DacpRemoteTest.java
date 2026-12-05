package tv.mooncast.receiver.airplay;

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.net.InetAddress;
import java.net.Inet6Address;
import java.net.SocketTimeoutException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import tv.mooncast.receiver.net.HttpRequest;
import tv.mooncast.receiver.net.HttpRequestReader;

public class DacpRemoteTest {
    private static final String IDENTIFIER = "0123456789ABCDEF";
    private static final String TOKEN = "1876543210";
    private static final InetAddress PEER = InetAddress.getLoopbackAddress();

    @Test public void bothValidHeadersAreRequiredBeforeAnyDiscovery() throws Exception {
        for (String[] headers : new String[][] {
                {null, TOKEN}, {IDENTIFIER, null}, {"not-a-hex-id", TOKEN},
                {"0123456789ABCDEF0", TOKEN}, {IDENTIFIER, "4294967296"},
                {IDENTIFIER, "-1"}, {IDENTIFIER, "123 x"}}) {
            try (Fixture f = new Fixture()) {
                f.remote.accept(request(headers[0], headers[1]));
                assertEquals(0, f.discovery.lookups);
                assertEquals(MusicCommand.Result.UNAVAILABLE, f.command(MusicCommand.PAUSE));
                assertTrue(f.log.contains("Music remote: DACP headers absent"));
            }
        }
    }

    @Test public void separateHeadersAreRetainedWithoutRestartingForRepeatedRequests()
            throws Exception {
        try (Fixture f = new Fixture()) {
            f.remote.accept(request(IDENTIFIER, null));
            f.remote.accept(request(null, TOKEN));
            f.remote.accept(request(IDENTIFIER, TOKEN));
            f.remote.accept(request("ABC", "123"));
            assertEquals(1, f.discovery.lookups);
            assertEquals("iTunes_Ctrl_" + IDENTIFIER, f.discovery.instance);
        }
    }

    @Test public void commandsDuringDiscoveryNameThePendingLookupWithoutIdentifiers()
            throws Exception {
        try (Fixture f = new Fixture()) {
            f.headers();
            assertEquals(MusicCommand.Result.UNAVAILABLE, f.command(MusicCommand.PAUSE));
            String pending = "Music remote: DACP sender service lookup is still in progress";
            assertTrue(f.log.contains(pending));
            assertFalse(f.log.toString().contains(IDENTIFIER));
            assertFalse(f.log.toString().contains(TOKEN));
            f.log.clear();
            f.discovery.answer.failed(DacpDiscovery.Failure.NOT_SEEN);
            assertEquals(MusicCommand.Result.UNAVAILABLE, f.command(MusicCommand.PLAY));
            assertFalse(f.log.contains(pending));
            assertTrue(f.log.contains("Music remote: DACP sender service not seen within 10 seconds"));
        }
    }

    @Test public void invalidResolvedEndpointsAreNotAccepted() throws Exception {
        for (InetSocketAddress target : new InetSocketAddress[] {
                new InetSocketAddress(PEER, 0), null}) {
            try (Fixture f = new Fixture()) {
                f.headers();
                f.discovery.answer.accept(target);
                assertEquals(MusicCommand.Result.UNAVAILABLE, f.command(MusicCommand.PLAY));
            }
        }
    }

    @Test public void everyResolvedHostSuppliesOnlyTheListeningControlPeersPort() throws Exception {
        for (int host = 0; host < 4; host++) {
            try (Fixture f = new Fixture(); Sender sender = new Sender("HTTP/1.1 204 OK\r\n\r\n")) {
                InetSocketAddress resolved = switch (host) {
                    case 0 -> InetSocketAddress.createUnresolved("sender.invalid", sender.port());
                    case 1 -> new InetSocketAddress((InetAddress) null, sender.port());
                    case 2 -> new InetSocketAddress(InetAddress.getByAddress(
                            new byte[] {0, 0, 0, 0}), sender.port());
                    default -> new InetSocketAddress(InetAddress.getByAddress(
                            new byte[] {(byte) 224, 0, 0, 1}), sender.port());
                };
                f.headers();
                f.discovery.answer.accept(resolved);
                assertEquals("host variant " + host, MusicCommand.Result.ACCEPTED,
                        f.command(MusicCommand.PLAY));
                HttpRequest request = sender.seen.get(2, TimeUnit.SECONDS);
                assertEquals("/ctrl-int/1/play", request.path());
                assertEquals(TOKEN, request.header("Active-Remote"));
                assertTrue(request.header("Host").endsWith(":" + sender.port()));
                assertTrue(f.log.contains("Music remote: DACP response 204"));
            }
        }
    }

    @Test public void aMatchingPeerReceivesEveryCommandWithTheReceivedCredential() throws Exception {
        java.util.Map<MusicCommand, String> paths = java.util.Map.of(
                MusicCommand.PLAY, "play", MusicCommand.PAUSE, "pause",
                MusicCommand.NEXT, "nextitem", MusicCommand.PREVIOUS, "previtem",
                MusicCommand.PLAY_PAUSE, "playpause");
        for (MusicCommand command : new MusicCommand[] {MusicCommand.PLAY, MusicCommand.PAUSE,
                MusicCommand.NEXT, MusicCommand.PREVIOUS, MusicCommand.PLAY_PAUSE}) {
            try (Fixture f = new Fixture(); Sender sender = new Sender("HTTP/1.1 204 OK\r\n\r\n")) {
                f.ready(sender);
                assertEquals(MusicCommand.Result.ACCEPTED, f.command(command));
                HttpRequest request = sender.seen.get(2, TimeUnit.SECONDS);
                assertEquals("GET", request.method());
                assertEquals("/ctrl-int/1/" + paths.get(command), request.path());
                assertEquals("", request.query());
                assertEquals(TOKEN, request.header("Active-Remote"));
                assertTrue(request.header("Host").endsWith(":" + sender.port()));
                assertEquals("close", request.header("Connection"));
                assertNull(request.header("DACP-ID"));
                assertTrue(f.log.toString().contains("response 204"));
                assertFalse(f.log.toString().contains(IDENTIFIER));
                assertFalse(f.log.toString().contains(TOKEN));
                assertFalse(f.log.toString().contains(PEER.getHostAddress()));
            }
        }
    }

    /**
     * A move of the track goes to the same endpoint with the same credential as the transport
     * requests, as DACP's playing time property in milliseconds; a refusal is told as one.
     */
    @Test public void aPositionIsAskedAsThePlayingTimePropertyAndMayBeRefused() throws Exception {
        for (String reply : new String[] {"HTTP/1.1 204 No Content\r\n\r\n",
                "HTTP/1.1 400 Bad Request\r\n\r\n"}) {
            try (Fixture f = new Fixture(); Sender sender = new Sender(reply)) {
                f.ready(sender);
                boolean refused = reply.contains("400");
                assertEquals(refused ? MusicCommand.Result.REJECTED
                        : MusicCommand.Result.ACKNOWLEDGED, f.command(MusicCommand.position(83_000)));
                HttpRequest request = sender.seen.get(2, TimeUnit.SECONDS);
                assertEquals("GET", request.method());
                assertEquals("/ctrl-int/1/setproperty", request.path());
                assertEquals("dacp.playingtime=83000", request.query());
                assertEquals(TOKEN, request.header("Active-Remote"));
                assertTrue(request.header("Host").endsWith(":" + sender.port()));
                assertTrue(f.log.contains("Music remote: DACP sent POSITION 83000 ms"));
                assertTrue(f.log.contains("Music remote: DACP POSITION 83000 ms "
                        + (refused ? "REJECTED" : "ACKNOWLEDGED")));
                assertFalse(f.log.toString().contains(TOKEN));
            }
        }
    }

    /** Without the sender's service, a move is not sent and says why, as every request. */
    @Test public void aPositionWithoutTheSendersServiceIsUnavailable() throws Exception {
        try (Fixture f = new Fixture()) {
            assertEquals(MusicCommand.Result.UNAVAILABLE, f.command(MusicCommand.position(5_000)));
            assertTrue(f.log.contains("Music remote: DACP headers absent"));
            assertTrue(f.log.contains("Music remote: DACP POSITION 5000 ms UNAVAILABLE"));
        }
    }

    @Test public void aResolvedServiceThatStopsListeningAllowsLocalFallback() throws Exception {
        try (Fixture f = new Fixture(); ServerSocket listener = new ServerSocket(0, 1, PEER)) {
            f.headers();
            f.discovery.answer.accept(new InetSocketAddress(PEER, listener.getLocalPort()));
            listener.close();
            assertEquals(MusicCommand.Result.UNAVAILABLE, f.command(MusicCommand.PAUSE));
            assertTrue(f.log.contains("Music remote: DACP connection failed before sending"));
            assertFalse(f.log.toString().contains("DACP sent"));
            assertFalse(f.log.toString().contains("timed out"));
            assertFalse(f.log.toString().contains(IDENTIFIER));
            assertFalse(f.log.toString().contains(TOKEN));
            assertFalse(f.log.toString().contains(PEER.getHostAddress()));
        }
    }

    @Test public void refusalAndUncertainRepliesAreNotReportedAsUnavailable() throws Exception {
        String[] replies = {"HTTP/1.1 403 secret-text\r\n\r\n", "HTTP/1.1 bad secret\r\n\r\n",
                "X".repeat(513)};
        for (int i = 0; i < replies.length; i++) {
            try (Fixture f = new Fixture(); Sender sender = new Sender(replies[i])) {
                f.ready(sender);
                assertEquals(i == 0 ? MusicCommand.Result.REJECTED : MusicCommand.Result.TIMED_OUT,
                        f.command(MusicCommand.PAUSE));
                assertFalse(f.log.toString().contains("secret"));
            }
        }
    }

    @Test public void conciseAndLfOnlyResponsesCompleteTheCommand() throws Exception {
        for (String status : new String[] {"HTTP/1.1 204\r\n\r\n",
                "HTTP/1.1 204 No Content\n\n", "HTTP/1.1 204\n\n"}) {
            try (Fixture f = new Fixture(); Sender sender = new Sender(status)) {
                f.ready(sender);
                assertEquals(MusicCommand.Result.ACCEPTED, f.command(MusicCommand.PAUSE));
                assertTrue(f.log.contains("Music remote: DACP response 204"));
                assertFalse(f.log.toString().contains("timed out"));
            }
        }
    }

    @Test public void silentRepliesHaveABoundedDeadlineAndCommandsAreNeverQueued()
            throws Exception {
        try (Fixture f = new Fixture(); Sender sender = new Sender(null)) {
            f.ready(sender);
            long before = System.nanoTime();
            CompletableFuture<MusicCommand.Result> first = f.start(MusicCommand.PAUSE);
            sender.seen.get(2, TimeUnit.SECONDS);
            assertEquals(MusicCommand.Result.BUSY, f.command(MusicCommand.PLAY));
            assertEquals(MusicCommand.Result.TIMED_OUT, first.get(3, TimeUnit.SECONDS));
            assertTrue(f.log.contains("Music remote: DACP response timed out or incomplete"));
            assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - before) < 2_500);
        }
    }

    @Test public void aTrickledStatusCannotExtendTheAbsoluteDeadline() throws Exception {
        try (Fixture f = new Fixture(); Sender sender = new Sender(
                "HTTP/1.1 204 OK\r\n\r\n", 150)) {
            f.ready(sender);
            long before = System.nanoTime();
            assertEquals(MusicCommand.Result.TIMED_OUT, f.command(MusicCommand.PAUSE));
            assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - before) < 2_500);
        }
    }

    @Test public void sessionEndClosesLookupAndInFlightSocketAndRejectsLateDiscovery()
            throws Exception {
        try (Fixture f = new Fixture(); Sender sender = new Sender(null)) {
            f.ready(sender);
            CompletableFuture<MusicCommand.Result> first = f.start(MusicCommand.PLAY);
            sender.seen.get(2, TimeUnit.SECONDS);
            f.remote.close();
            assertEquals(MusicCommand.Result.CLOSED, first.get(2, TimeUnit.SECONDS));
            f.discovery.answer.accept(new InetSocketAddress(PEER, sender.port()));
            assertEquals(MusicCommand.Result.CLOSED, f.command(MusicCommand.PAUSE));
            assertEquals(1, f.discovery.closed);
            f.remote.close();
            assertEquals(1, f.discovery.closed);
        }
    }

    @Test public void synchronousDiscoveryCanEndTheSessionWithoutLeakingItsHandle()
            throws Exception {
        AtomicReference<DacpRemote> remote = new AtomicReference<>();
        int[] closed = {0};
        DacpDiscovery discovery = (instance, answer) -> {
            remote.get().close();
            answer.accept(new InetSocketAddress(PEER, 3000));
            return () -> closed[0]++;
        };
        remote.set(new DacpRemote(config(discovery), PEER, ReceiverLog.NONE));
        remote.get().accept(request(IDENTIFIER, TOKEN));
        assertEquals(1, closed[0]);
        List<MusicCommand.Result> result = new ArrayList<>();
        remote.get().submit(MusicCommand.PLAY, result::add);
        assertEquals(List.of(MusicCommand.Result.CLOSED), result);
    }

    @Test public void unavailableCallbackCanReenterAndCloseTheSession() throws Exception {
        try (Fixture f = new Fixture()) {
            f.remote.submit(MusicCommand.PAUSE, result -> {
                assertEquals(MusicCommand.Result.UNAVAILABLE, result);
                f.remote.close();
            });
            assertEquals(MusicCommand.Result.CLOSED, f.command(MusicCommand.PLAY));
        }
    }

    @Test public void namesMatchOnlyTheDacpPrefixAndTheWholeHexadecimalIdentity() {
        assertTrue(DacpDiscovery.sameInstance("iTunes_Ctrl_A1", "itunes_ctrl_000000A1"));
        assertFalse(DacpDiscovery.sameInstance("iTunes_Ctrl_A1", "other_iTunes_Ctrl_A1"));
        assertFalse(DacpDiscovery.sameInstance("iTunes_Ctrl_A1", "iTunes_Ctrl_A10"));
        assertFalse(DacpDiscovery.sameInstance("iTunes_Ctrl_A1", "iTunes_Ctrl_+A1"));
        assertFalse(DacpDiscovery.sameInstance("iTunes_Ctrl_A1", "iTunes_Ctrl_A1.local"));
    }

    @Test public void anUnscopedIpv6AnswerSuppliesOnlyThePort() throws Exception {
        try (Fixture f = new Fixture(); Sender sender = new Sender("HTTP/1.1 204 OK\r\n\r\n")) {
            f.headers();
            InetAddress resolved = InetAddress.getByName("fe80::1234");
            assertEquals(0, ((Inet6Address) resolved).getScopeId());
            f.discovery.answer.accept(new InetSocketAddress(resolved, sender.port()));
            assertEquals(MusicCommand.Result.ACCEPTED, f.command(MusicCommand.NEXT));
            assertEquals("/ctrl-int/1/nextitem", sender.seen.get(2, TimeUnit.SECONDS).path());
        }
    }

    @Test public void discoveryCannotRedirectTheCredentialToAnotherHost() throws Exception {
        InetAddress control = InetAddress.getByName("::1");
        try (Fixture f = new Fixture(control); ServerSocket other = new ServerSocket(0, 1, PEER)) {
            f.headers();
            f.discovery.answer.accept(new InetSocketAddress(PEER, other.getLocalPort()));
            assertEquals(MusicCommand.Result.UNAVAILABLE, f.command(MusicCommand.PLAY));
            other.setSoTimeout(100);
            try (Socket unexpected = other.accept()) {
                fail("The DNS-SD host must receive no connection or credential");
            } catch (SocketTimeoutException expected) { }
            assertTrue(f.log.contains("Music remote: DACP connection failed before sending"));
            assertFalse(f.log.toString().contains("DACP sent"));
        }
    }

    @Test public void theControlPeersIpv6ScopeIsKeptInTheEndpoint() throws Exception {
        byte[] address = InetAddress.getByName("fe80::1234").getAddress();
        Inet6Address control = Inet6Address.getByAddress(null, address, 7);
        Inet6Address resolved = Inet6Address.getByAddress(null, address, 0);
        try (Fixture f = new Fixture(control)) {
            f.headers();
            f.discovery.answer.accept(new InetSocketAddress(resolved, 3000));
            var field = DacpRemote.class.getDeclaredField("endpoint");
            field.setAccessible(true);
            InetSocketAddress endpoint = (InetSocketAddress) field.get(f.remote);
            assertSame(control, endpoint.getAddress());
            assertEquals(7, ((Inet6Address) endpoint.getAddress()).getScopeId());
            assertEquals(3000, endpoint.getPort());
        }
    }

    @Test public void discoveryFailuresHaveDistinctFixedJournalLines() throws Exception {
        for (DacpDiscovery.Failure failure : DacpDiscovery.Failure.values()) {
            try (Fixture f = new Fixture()) {
                f.headers();
                f.discovery.answer.failed(failure);
                assertEquals(MusicCommand.Result.UNAVAILABLE, f.command(MusicCommand.PLAY));
                String expected = switch (failure) {
                    case NOT_SEEN -> "sender service not seen within 10 seconds";
                    case DISCOVERY_FAILED -> "discovery failed";
                    case RESOLUTION_FAILED -> "resolution failed";
                    case TYPE_MISMATCH -> "resolved service type differs";
                    case NAME_MISMATCH -> "resolved service name differs";
                    case INVALID_PORT -> "resolved service port is invalid";
                };
                assertTrue(f.log.contains("Music remote: DACP " + expected));
                assertFalse(f.log.toString().contains(IDENTIFIER));
                assertFalse(f.log.toString().contains(TOKEN));
            }
        }
    }

    private static ReceiverConfig config(DacpDiscovery discovery) {
        return ReceiverConfig.builder("Receiver", ReceiverIdentity.generate())
                .dacpDiscovery(discovery).build();
    }

    private static HttpRequest request(String id, String token) throws Exception {
        String text = "OPTIONS * RTSP/1.0\r\n";
        if (id != null) text += "DACP-ID: " + id + "\r\n";
        if (token != null) text += "Active-Remote: " + token + "\r\n";
        return new HttpRequestReader(new ByteArrayInputStream(
                (text + "\r\n").getBytes(StandardCharsets.US_ASCII)), 0).read();
    }

    private static final class Lookup implements DacpDiscovery {
        int lookups;
        int closed;
        String instance;
        DacpDiscovery.Answer answer;
        @Override public Registration find(String instance, DacpDiscovery.Answer answer) {
            lookups++;
            this.instance = instance;
            this.answer = answer;
            return () -> closed++;
        }
    }

    private static final class Fixture implements AutoCloseable {
        final Lookup discovery = new Lookup();
        final List<String> log = Collections.synchronizedList(new ArrayList<>());
        final DacpRemote remote;
        Fixture() { this(PEER); }
        Fixture(InetAddress controlAddress) {
            remote = new DacpRemote(config(discovery), controlAddress, new ReceiverLog() {
            @Override public void info(String message) { log.add(message); }
            @Override public void warn(String message, Throwable cause) {
                log.add(message + cause);
            }
            });
        }
        void headers() throws Exception { remote.accept(request(IDENTIFIER, TOKEN)); }
        void ready(Sender sender) throws Exception {
            headers();
            discovery.answer.accept(new InetSocketAddress(PEER, sender.port()));
        }
        CompletableFuture<MusicCommand.Result> start(MusicCommand command) {
            CompletableFuture<MusicCommand.Result> result = new CompletableFuture<>();
            remote.submit(command, result::complete);
            return result;
        }
        MusicCommand.Result command(MusicCommand command) throws Exception {
            return start(command).get(3, TimeUnit.SECONDS);
        }
        @Override public void close() { remote.close(); }
    }

    private static final class Sender implements AutoCloseable {
        final ServerSocket listener = new ServerSocket(0, 1, PEER);
        final CompletableFuture<HttpRequest> seen = new CompletableFuture<>();
        final CountDownLatch done = new CountDownLatch(1);
        volatile Socket socket;
        final Thread worker;
        Sender(String response) throws Exception { this(response, 0); }
        Sender(String response, long byteDelay) throws Exception {
            worker = new Thread(() -> {
                try (Socket accepted = listener.accept()) {
                    socket = accepted;
                    seen.complete(new HttpRequestReader(accepted.getInputStream(), 0).read());
                    if (response == null) done.await(3, TimeUnit.SECONDS);
                    else if (byteDelay == 0) {
                        accepted.getOutputStream().write(response.getBytes(StandardCharsets.US_ASCII));
                    } else {
                        for (byte value : response.getBytes(StandardCharsets.US_ASCII)) {
                            accepted.getOutputStream().write(value);
                            accepted.getOutputStream().flush();
                            if (done.await(byteDelay, TimeUnit.MILLISECONDS)) break;
                        }
                    }
                } catch (Exception ended) {
                    if (!listener.isClosed()) seen.completeExceptionally(ended);
                }
            }, "test-dacp-peer");
            worker.setDaemon(true);
            worker.start();
        }
        int port() { return listener.getLocalPort(); }
        @Override public void close() throws Exception {
            done.countDown();
            listener.close();
            if (socket != null) socket.close();
            worker.join(3_000);
            assertFalse(worker.isAlive());
        }
    }
}
