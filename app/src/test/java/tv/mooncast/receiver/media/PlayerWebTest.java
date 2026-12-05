package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.internal.platform.Platform;
import org.junit.After;
import org.junit.Test;

public final class PlayerWebTest {
    private final List<Server> servers = new ArrayList<>();

    @After public void stopServers() throws IOException {
        for (Server server : servers) server.close();
    }

    @Test public void thePlayerDoesNotLogOkHttpConnectionDetails() {
        assertNoConnectionDetails(PlayerWeb::player);
    }

    @Test public void theRelayDoesNotLogOkHttpConnectionDetails() {
        assertNoConnectionDetails(PlayerWeb::relay);
    }

    private static void assertNoConnectionDetails(Supplier<OkHttpClient> client) {
        List<Logger> loggers = List.of(Logger.getLogger("okhttp3"),
                Logger.getLogger(OkHttpClient.class.getName()),
                Logger.getLogger("okhttp3.internal.http2.Http2"),
                Logger.getLogger("okhttp3.internal.concurrent.TaskRunner"));
        List<Level> levels = new ArrayList<>();
        List<Boolean> useParents = new ArrayList<>();
        AtomicInteger entries = new AtomicInteger();
        Handler receiver = new Handler() {
            @Override public void publish(LogRecord record) { entries.incrementAndGet(); }
            @Override public void flush() {}
            @Override public void close() {}
        };
        for (Logger logger : loggers) {
            levels.add(logger.getLevel());
            useParents.add(logger.getUseParentHandlers());
            logger.setLevel(Level.FINE);
            logger.setUseParentHandlers(false);
            logger.addHandler(receiver);
        }
        try {
            client.get();
            Platform.Companion.get().log("A connection to https://media.example/ was leaked", 5,
                    new ConnectException("Failed to connect to media.example/192.0.2.11"));
            for (Logger logger : loggers) logger.fine("connection for media.example");
            assertEquals("OkHttp's unfiltered output bypasses the receiver journal",
                    0, entries.get());
        } finally {
            for (int i = 0; i < loggers.size(); i++) {
                Logger logger = loggers.get(i);
                logger.removeHandler(receiver);
                logger.setLevel(levels.get(i));
                logger.setUseParentHandlers(useParents.get(i));
            }
        }
    }

    private static InetSocketAddress at(String address) throws Exception {
        return new InetSocketAddress(InetAddress.getByName(address), 80);
    }

    private static InetSocketAddress mapped(int a, int b, int c, int d) throws Exception {
        return new InetSocketAddress(mappedAddress(a, b, c, d), 80);
    }

    /** An IPv4 address written in IPv6, as a resolver may return it. */
    private static InetAddress mappedAddress(int a, int b, int c, int d) throws Exception {
        byte[] mapped = new byte[16];
        mapped[10] = (byte) 0xff;
        mapped[11] = (byte) 0xff;
        mapped[12] = (byte) a;
        mapped[13] = (byte) b;
        mapped[14] = (byte) c;
        mapped[15] = (byte) d;
        return Inet6Address.getByAddress(null, mapped, -1);
    }

    @Test public void onlyTheDestinationsOfThisDeviceAndOfItsLinkAreRefused() throws Exception {
        // The forms mapped into IPv6 are built below: InetAddress reads "::ffff:127.0.0.1"
        // as the IPv4 address itself.
        for (String address : List.of("127.0.0.1", "127.1.2.3", "0.0.0.0", "0.1.2.3", "::1",
                "::")) {
            assertTrue(address, PlayerWeb.isThisDevice(at(address)));
            assertFalse(address, PlayerWeb.isLinkLocal(at(address)));
            assertTrue(address, PlayerWeb.refused(at(address)));
        }
        for (String address : List.of("169.254.0.0", "169.254.7.20", "169.254.169.254",
                "169.254.255.255", "fe80::", "fe80::20", "fe80::20%1",
                "febf:ffff:ffff:ffff:ffff:ffff:ffff:ffff")) {
            assertTrue(address, PlayerWeb.isLinkLocal(at(address)));
            assertFalse(address, PlayerWeb.isThisDevice(at(address)));
            assertTrue(address, PlayerWeb.refused(at(address)));
        }
        // The machines of the local network are reached: a sender serves its own files
        // from its address, and so do the media servers of a home. So is the web, and so
        // are the addresses on either side of the link-local blocks.
        for (String address : List.of("192.168.7.20", "10.0.0.1", "172.16.0.1", "100.64.0.1",
                "fd00::20", "8.8.8.8", "2606:4700:4700::1111", "169.253.255.255",
                "169.255.0.0", "fe7f:ffff::1", "fec0::1")) {
            assertFalse(address, PlayerWeb.refused(at(address)));
        }
        // An IPv4 address in IPv6 form is judged as itself.
        assertTrue(PlayerWeb.refused(mapped(127, 0, 0, 1)));
        assertTrue(PlayerWeb.refused(mapped(169, 254, 7, 20)));
        assertTrue(PlayerWeb.isLinkLocal(mapped(169, 254, 7, 20)));
        assertFalse(PlayerWeb.refused(mapped(192, 168, 7, 20)));
    }

    @Test public void aNameThatLeadsToTheLinkIsRefusedWhenItConnects() throws Exception {
        for (InetAddress resolved : List.of(InetAddress.getByName("169.254.7.20"),
                InetAddress.getByName("fe80::20"), mappedAddress(169, 254, 7, 20),
                InetAddress.getByName("febf::1"))) {
            OkHttpClient player = PlayerWeb.player().newBuilder()
                    .dns(name -> List.of(resolved))
                    .connectTimeout(1, TimeUnit.SECONDS)
                    .build();
            IOException failed = assertThrows(IOException.class,
                    () -> get(player, "http://media.example/film.mp4"));
            assertTrue(resolved + ": " + failed, refusedByTheCheck(failed));
        }
    }

    @Test public void aNameThatGivesBothLinkLocalAddressesIsRefusedAtEach() throws Exception {
        OkHttpClient player = PlayerWeb.player().newBuilder()
                .dns(name -> List.of(InetAddress.getByName("169.254.7.20"),
                        InetAddress.getByName("fe80::20")))
                .connectTimeout(1, TimeUnit.SECONDS)
                .build();
        IOException failed = assertThrows(IOException.class,
                () -> get(player, "http://media.example/film.mp4"));
        // One failure per address the name gave, each the refusal of the check.
        List<Throwable> failures = new ArrayList<>(List.of(failed.getSuppressed()));
        failures.add(failed);
        assertEquals(failures.toString(), 2, failures.size());
        for (Throwable failure : failures) {
            assertTrue(failures.toString(), refusedByTheCheck(failure));
        }
    }

    @Test public void aRedirectToTheLinkIsRefusedWhenItConnects() throws Exception {
        for (String target : List.of("http://169.254.7.20/film.mp4", "http://[fe80::1]/film.mp4")) {
            Server first = serve(302, target);
            // The server of this test listens on the loopback address, as the relay does.
            InetSocketAddress endpoint =
                    new InetSocketAddress(InetAddress.getByName("127.0.0.1"), first.port());
            PlayerWeb.relayOpened(endpoint);
            try {
                OkHttpClient player = PlayerWeb.player().newBuilder()
                        .connectTimeout(1, TimeUnit.SECONDS)
                        .build();
                IOException failed = assertThrows(IOException.class,
                        () -> get(player, "http://127.0.0.1:" + first.port() + "/"));
                assertTrue(target + ": " + failed, refusedByTheCheck(failed));
            } finally {
                PlayerWeb.relayClosed(endpoint);
            }
            assertEquals(target, 1, first.accepted.get());
        }
    }

    @Test public void aNameThatAlsoLeadsElsewhereIsReachedThere() throws Exception {
        Server server = serve(200, null);
        // The server of this test listens on the loopback address, as the relay does.
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        InetSocketAddress endpoint = new InetSocketAddress(loopback, server.port());
        PlayerWeb.relayOpened(endpoint);
        try {
            // A name of the local network may give a link-local address first, as well as
            // the one the player reaches: the refused one is passed over.
            OkHttpClient player = PlayerWeb.player().newBuilder()
                    .dns(name -> List.of(InetAddress.getByName("169.254.7.20"), loopback))
                    .connectTimeout(1, TimeUnit.SECONDS)
                    .build();
            assertEquals(200, get(player, "http://media.example:" + server.port() + "/"));
        } finally {
            PlayerWeb.relayClosed(endpoint);
        }
        assertEquals(1, server.accepted.get());
    }

    /** True when the check of the player's sockets refused the connection, not the network. */
    private static boolean refusedByTheCheck(Throwable failed) {
        for (Throwable cause = failed; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConnectException
                    && PlayerWeb.REFUSAL.equals(cause.getMessage())) {
                return true;
            }
        }
        return false;
    }

    @Test public void neitherThePlayerNorTheRelayConnectsToThisDevice() throws Exception {
        Server server = serve(200, null);
        for (OkHttpClient client : List.of(PlayerWeb.player(), PlayerWeb.relay())) {
            for (String host : List.of("127.0.0.1", "localhost")) {
                assertThrows(host, IOException.class,
                        () -> get(client, "http://" + host + ":" + server.port() + "/"));
            }
        }
        assertEquals("not one connection reached the server", 0, server.accepted.get());
    }

    @Test public void theRelayOfTheAppIsReachedWhileItIsOpenAndOnlyThen() throws Exception {
        Server relay = serve(200, null);
        Server other = serve(200, null);
        InetSocketAddress endpoint =
                new InetSocketAddress(InetAddress.getByName("127.0.0.1"), relay.port());
        PlayerWeb.relayOpened(endpoint);
        try {
            assertEquals(200, get(PlayerWeb.player(), "http://127.0.0.1:" + relay.port() + "/"));
            // Another service of this device stays out of reach meanwhile.
            assertThrows(IOException.class,
                    () -> get(PlayerWeb.player(), "http://127.0.0.1:" + other.port() + "/"));
        } finally {
            PlayerWeb.relayClosed(endpoint);
        }
        assertThrows(IOException.class,
                () -> get(PlayerWeb.player(), "http://127.0.0.1:" + relay.port() + "/"));
        assertEquals(1, relay.accepted.get());
        assertEquals(0, other.accepted.get());
    }

    @Test public void everyRedirectIsCheckedWhenItConnects() throws Exception {
        Server elsewhere = serve(200, null);
        Server first = serve(302, "http://127.0.0.1:" + elsewhere.port() + "/film.mp4");
        OkHttpClient refusingElsewhere =
                PlayerWeb.refusing(destination -> destination.getPort() == elsewhere.port());
        assertThrows(IOException.class,
                () -> get(refusingElsewhere, "http://127.0.0.1:" + first.port() + "/"));
        assertEquals(1, first.accepted.get());
        assertEquals("the redirect never reached its target", 0, elsewhere.accepted.get());

        // Without that refusal the same redirect is followed: only the check stopped it.
        OkHttpClient refusingNothing = PlayerWeb.refusing(destination -> false);
        assertEquals(200, get(refusingNothing, "http://127.0.0.1:" + first.port() + "/"));
        assertEquals(1, elsewhere.accepted.get());
    }

    @Test public void thePlayerKeepsTheWaitsOfThePlatformClient() {
        OkHttpClient player = PlayerWeb.player();
        assertEquals(8_000, player.connectTimeoutMillis());
        assertEquals(8_000, player.readTimeoutMillis());
        assertTrue(player.followRedirects());
        assertTrue(player.followSslRedirects());
        OkHttpClient relay = PlayerWeb.relay();
        assertEquals(5_000, relay.connectTimeoutMillis());
        assertEquals(8_000, relay.readTimeoutMillis());
        assertFalse(relay.followRedirects());
    }

    @Test public void serversSeeTheNameOfThePlatformClient() throws Exception {
        String before = System.getProperty("http.agent");
        System.setProperty("http.agent", "Dalvik/2.1.0 (Linux; U; Android 11)");
        try {
            Server server = serve(200, null);
            assertEquals(200, get(PlayerWeb.forTests(), "http://127.0.0.1:" + server.port() + "/"));
            assertTrue(server.head, server.head.contains(
                    "\r\nUser-Agent: Dalvik/2.1.0 (Linux; U; Android 11)\r\n"));
        } finally {
            if (before == null) System.clearProperty("http.agent");
            else System.setProperty("http.agent", before);
        }
    }

    @Test public void aNameWithLettersAHeaderCannotCarryIsWrittenAsThePlatformWroteIt()
            throws Exception {
        String before = System.getProperty("http.agent");
        System.setProperty("http.agent",
                "Dalvik/2.1.0 (Linux; U; Android 11; T\u00e9l\u00e9viseur \ud83d\ude00 Build/X)");
        try {
            Server server = serve(200, null);
            assertEquals(200, get(PlayerWeb.forTests(), "http://127.0.0.1:" + server.port() + "/"));
            assertTrue(server.head, server.head.contains(
                    "\r\nUser-Agent: Dalvik/2.1.0 (Linux; U; Android 11; T?l?viseur ? Build/X)\r\n"));
        } finally {
            if (before == null) System.clearProperty("http.agent");
            else System.setProperty("http.agent", before);
        }
        assertEquals(null, PlayerWeb.printable(""));
        assertEquals("a?b", PlayerWeb.printable("a\tb"));
    }

    @Test public void aCookieAServerGivesIsGivenBackToIt() throws Exception {
        Server server = serve(200, null, "Set-Cookie: session=abc; Path=/");
        // The server of this test listens on the loopback address, as the relay does.
        InetSocketAddress endpoint =
                new InetSocketAddress(InetAddress.getByName("127.0.0.1"), server.port());
        PlayerWeb.relayOpened(endpoint);
        try {
            // The relay's client is given the cookie, and the player's gives it back: the
            // two keep them together, for the whole process.
            String address = "http://127.0.0.1:" + server.port() + "/master.m3u8";
            assertEquals(200, get(PlayerWeb.relay(), address));
            assertEquals(200, get(PlayerWeb.player(), address));
        } finally {
            PlayerWeb.relayClosed(endpoint);
        }
        assertTrue(server.head, server.head.contains("\r\nCookie: session=abc\r\n"));
    }

    private static int get(OkHttpClient client, String address) throws IOException {
        try (Response response = client.newCall(new Request.Builder().url(address).build())
                .execute()) {
            return response.code();
        }
    }

    private Server serve(int status, String location) throws IOException {
        return serve(status, location, null);
    }

    private Server serve(int status, String location, String header) throws IOException {
        Server server = new Server(status, location, header);
        servers.add(server);
        return server;
    }

    /** A server on the loopback address that answers each request alike and counts them. */
    private static final class Server implements AutoCloseable {
        final AtomicInteger accepted = new AtomicInteger();
        /** The head of the last request, kept before it is answered. */
        volatile String head = "";
        private final ServerSocket socket =
                new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        private final Thread thread;

        Server(int status, String location, String header) throws IOException {
            thread = new Thread(() -> {
                while (!socket.isClosed()) {
                    try (Socket client = socket.accept()) {
                        accepted.incrementAndGet();
                        // Kept before the answer leaves, so that a test that has it reads it.
                        head = readHead(client.getInputStream());
                        answer(client, status, location, header);
                    } catch (IOException closed) {
                        return;
                    }
                }
            });
            thread.setDaemon(true);
            thread.start();
        }

        int port() {
            return socket.getLocalPort();
        }

        private static String readHead(InputStream in) throws IOException {
            StringBuilder request = new StringBuilder();
            // The request ends with an empty line: its last four bytes are \r\n\r\n.
            int lastFour = 0;
            while (lastFour != 0x0d0a0d0a) {
                int c = in.read();
                if (c < 0) break;
                request.append((char) c);
                lastFour = (lastFour << 8) | c;
            }
            return request.toString();
        }

        private static void answer(Socket client, int status, String location, String header)
                throws IOException {
            String reply = "HTTP/1.1 " + status + " X\r\nContent-Length: 0\r\nConnection: close\r\n"
                    + (location == null ? "" : "Location: " + location + "\r\n")
                    + (header == null ? "" : header + "\r\n") + "\r\n";
            OutputStream out = client.getOutputStream();
            out.write(reply.getBytes(StandardCharsets.US_ASCII));
            out.flush();
        }

        @Override public void close() throws IOException {
            socket.close();
        }
    }
}
