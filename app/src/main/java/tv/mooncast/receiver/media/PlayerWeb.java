package tv.mooncast.receiver.media;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.SocketAddress;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.net.SocketFactory;
import okhttp3.JavaNetCookieJar;
import okhttp3.OkHttpClient;

/**
 * The HTTP clients of media3, the player of the app, and of the relay; the player of the
 * platform, which a bench may choose instead, fetches with its own. A sender hands over the
 * address of a video, on the web
 * or on its own network, and a server may send the player on to another address. Machines
 * of the local network are reached as any other: a sender serves its own files from its
 * address, and so do the media servers of a home. Two kinds of destination are never
 * reached: a service that listens on this device alone, on its loopback address, save the
 * relay of the app while it is open; and a link-local address, which MediaAddress refuses
 * already when a sender hands it over in numbers. Every connection is checked at the moment
 * it is made, once its name is resolved and after each redirect, so that neither a name nor
 * a redirect leads there. What the device offers on its address of the local network, any
 * machine of that network reaches already.
 */
final class PlayerWeb {
    /** The waits of the player: those it had with the HTTP client of the platform. */
    private static final int PLAYER_CONNECT_SECONDS = 8;
    private static final int PLAYER_READ_SECONDS = 8;
    /** The waits of the fetches of the relay. */
    private static final int RELAY_CONNECT_SECONDS = 5;
    private static final int RELAY_READ_SECONDS = 8;

    /** What a refused connection says. */
    static final String REFUSAL = "Refused: a destination on this device or its link";

    /** The relays of the app that listen on this device now: the player reaches those. */
    private static final Set<InetSocketAddress> OPEN_RELAYS = ConcurrentHashMap.newKeySet();

    private PlayerWeb() {}

    /** Lets the player reach a relay of the app on this device, until it is closed. */
    static void relayOpened(InetSocketAddress endpoint) {
        OPEN_RELAYS.add(endpoint);
    }

    /** Called before the relay stops listening, so its port is never left open to others. */
    static void relayClosed(InetSocketAddress endpoint) {
        OPEN_RELAYS.remove(endpoint);
    }

    /** A client for the player, which follows redirects itself. */
    static OkHttpClient player() {
        return client(PlayerWeb::refused, true, PLAYER_CONNECT_SECONDS,
                PLAYER_READ_SECONDS);
    }

    /** A client for a relay that handles and bounds redirects itself. */
    static OkHttpClient relay() {
        return client(PlayerWeb::refused, false, RELAY_CONNECT_SECONDS,
                RELAY_READ_SECONDS);
    }

    /** A client for loopback servers owned by unit tests. */
    static OkHttpClient forTests() {
        return client(destination -> false, false, RELAY_CONNECT_SECONDS, RELAY_READ_SECONDS);
    }

    /** A client of tests that refuses the destinations they name, as the player's does. */
    static OkHttpClient refusing(Predicate<InetSocketAddress> refused) {
        return client(refused, true, RELAY_CONNECT_SECONDS, RELAY_READ_SECONDS);
    }

    private static OkHttpClient client(Predicate<InetSocketAddress> refused, boolean redirects,
            int connectSeconds, int readSeconds) {
        OkHttpClient.Builder builder = new OkHttpClient.Builder()
                .proxy(Proxy.NO_PROXY)
                .socketFactory(new CheckedSockets(refused))
                .cookieJar(new JavaNetCookieJar(PlayerCookies.keep()))
                .connectTimeout(connectSeconds, TimeUnit.SECONDS)
                .readTimeout(readSeconds, TimeUnit.SECONDS)
                .followRedirects(redirects)
                .followSslRedirects(redirects);
        // The name the HTTP client of the platform gave: servers keep seeing the same one.
        String agent = printable(System.getProperty("http.agent"));
        if (agent != null) {
            builder.addInterceptor(chain -> chain.request().header("User-Agent") != null
                    ? chain.proceed(chain.request())
                    : chain.proceed(chain.request().newBuilder()
                            .header("User-Agent", agent).build()));
        }
        OkHttpClient client = builder.build();
        // OkHttp initializes these Android loggers on the first build. Its internal
        // messages can include URLs and destinations, so turn them off before any calls.
        Logger.getLogger("okhttp3").setLevel(Level.OFF);
        Logger.getLogger(OkHttpClient.class.getName()).setLevel(Level.OFF);
        Logger.getLogger("okhttp3.internal.http2.Http2").setLevel(Level.OFF);
        Logger.getLogger("okhttp3.internal.concurrent.TaskRunner").setLevel(Level.OFF);
        return client;
    }

    /**
     * The name of a client as a header can carry it, written as the client of the platform
     * wrote it: every character outside the printable ASCII range becomes a question mark.
     * The platform puts the name of the device's model in it, which may hold any letter,
     * and a header that holds one is refused before any request leaves.
     */
    static String printable(String agent) {
        if (agent == null || agent.isEmpty()) return null;
        StringBuilder printable = new StringBuilder(agent.length());
        agent.codePoints().forEach(c -> printable.append(c > 0x1f && c < 0x7f ? (char) c : '?'));
        return printable.toString();
    }

    /** True for what the player and the relay may not connect to. */
    static boolean refused(InetSocketAddress destination) {
        return isLinkLocal(destination)
                || (isThisDevice(destination) && !OPEN_RELAYS.contains(destination));
    }

    /**
     * True for a destination on this device alone: a loopback address, or the unspecified
     * one, which a connection takes for this device (0.0.0.0 and the block it opens, ::).
     * An IPv4 address mapped into IPv6 (::ffff:a.b.c.d) is judged as itself.
     */
    static boolean isThisDevice(InetSocketAddress destination) {
        byte[] bytes = plainBytes(destination);
        if (bytes == null) return true;
        if (bytes.length == 4) {
            int first = bytes[0] & 0xff;
            return first == 127 || first == 0;
        }
        InetAddress address = destination.getAddress();
        return address.isLoopbackAddress() || address.isAnyLocalAddress();
    }

    /**
     * True for a link-local destination: 169.254.0.0/16, or fe80::/10. An IPv4 address
     * mapped into IPv6 (::ffff:a.b.c.d) is judged as itself.
     */
    static boolean isLinkLocal(InetSocketAddress destination) {
        byte[] bytes = plainBytes(destination);
        if (bytes == null) return false;
        if (bytes.length == 4) return (bytes[0] & 0xff) == 169 && (bytes[1] & 0xff) == 254;
        return (bytes[0] & 0xff) == 0xfe && (bytes[1] & 0xc0) == 0x80;
    }

    /** The bytes of a resolved destination, an IPv4 address mapped into IPv6 as itself. */
    private static byte[] plainBytes(InetSocketAddress destination) {
        InetAddress address = destination.getAddress();
        if (address == null) return null;
        byte[] bytes = address.getAddress();
        if (bytes.length == 16 && mappedV4(bytes)) {
            bytes = new byte[] {bytes[12], bytes[13], bytes[14], bytes[15]};
        }
        return bytes;
    }

    private static boolean mappedV4(byte[] address) {
        for (int i = 0; i < 10; i++) if (address[i] != 0) return false;
        return address[10] == (byte) 0xff && address[11] == (byte) 0xff;
    }

    /** Sockets that refuse to connect to the destinations given, whatever led there. */
    static final class CheckedSockets extends SocketFactory {
        private final Predicate<InetSocketAddress> refused;

        CheckedSockets(Predicate<InetSocketAddress> refused) {
            this.refused = refused;
        }

        @Override public Socket createSocket() {
            return new CheckedSocket(refused);
        }

        @Override public Socket createSocket(String host, int port) throws IOException {
            return connected(new InetSocketAddress(host, port), null);
        }

        @Override public Socket createSocket(String host, int port, InetAddress localHost,
                int localPort) throws IOException {
            return connected(new InetSocketAddress(host, port),
                    new InetSocketAddress(localHost, localPort));
        }

        @Override public Socket createSocket(InetAddress host, int port) throws IOException {
            return connected(new InetSocketAddress(host, port), null);
        }

        @Override public Socket createSocket(InetAddress address, int port,
                InetAddress localAddress, int localPort) throws IOException {
            return connected(new InetSocketAddress(address, port),
                    new InetSocketAddress(localAddress, localPort));
        }

        private Socket connected(InetSocketAddress destination, InetSocketAddress local)
                throws IOException {
            Socket socket = createSocket();
            try {
                if (local != null) socket.bind(local);
                socket.connect(destination);
                return socket;
            } catch (IOException | RuntimeException failed) {
                socket.close();
                throw failed;
            }
        }
    }

    private static final class CheckedSocket extends Socket {
        private final Predicate<InetSocketAddress> refused;

        CheckedSocket(Predicate<InetSocketAddress> refused) {
            this.refused = refused;
        }

        /** {@link Socket#connect(SocketAddress)} comes here too, with no limit of time. */
        @Override public void connect(SocketAddress endpoint, int timeout) throws IOException {
            if (!(endpoint instanceof InetSocketAddress)
                    || ((InetSocketAddress) endpoint).isUnresolved()
                    || refused.test((InetSocketAddress) endpoint)) {
                throw new ConnectException(REFUSAL);
            }
            super.connect(endpoint, timeout);
        }
    }
}
