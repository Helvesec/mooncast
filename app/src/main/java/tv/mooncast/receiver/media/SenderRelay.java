package tv.mooncast.receiver.media;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderResources;

/**
 * Stands between the player of the platform and the sender of one video that the player
 * cannot fetch by itself: a video handed over under an address only its sender reads, or
 * whose playlists name such addresses. The player knows how to fetch from the web and
 * nothing else, so it is given an address of this device, {@code http://127.0.0.1:port/...},
 * where a small HTTP server answers it:
 * <ul>
 * <li>a playlist is read here, through the sender or from the web according to its address,
 * and given to the player with other names for what it names ({@link HlsPlaylist#rewrite}):
 * a piece of the video with an ordinary web address keeps it, and the player fetches it
 * by itself; everything else is asked for here again;
 * <li>a piece only the sender reads is asked from the sender whole and given as it came.
 * </ul>
 *
 * <p>It also stands in for a playlist of the web that the player does not take for one:
 * the player tells a playlist by its address, and the relay gives every playlist a name
 * that ends as one does.
 *
 * <p>A sender may answer that a resource is elsewhere, with a status of HTTP that says so
 * and the address in a header {@code Location}. That is no refusal: the relay goes where
 * it is sent ({@link #read}). When the address is one of the web, a piece is left to the
 * player, which is answered that it is there and fetches it by itself, and a playlist is
 * read there by the relay, its names being relative to that address from then on. When it
 * is another address only the sender reads, the sender is asked for that one in its turn.
 * In a YouTube handoff, each playlist was returned with status 0; each piece that
 * was asked for is answered within 3 ms with the status 302, no data and an https address
 * of 1198 to 1256 characters, and the player of the platform, answered 302 with that
 * address, fetches the piece and plays.
 * <b>Not measured</b>, and done all the same: a playlist that is elsewhere, an address
 * only the sender reads given for another, several such answers in a row, and the other
 * statuses of HTTP that say the same.
 *
 * <p>When the sender gives nothing, says no, or a playlist names a key of protected content,
 * the player is answered with an error and the host is told why, so that the video is
 * given up and its sender takes it back. No key of protected content is ever asked for.
 *
 * <p>The server listens on the loopback address only, and every name it serves starts with
 * a number drawn for this video: another app of the device cannot ask for what it cannot
 * guess. It lives for one video, on threads of its own.
 */
final class SenderRelay implements Relays.Relay {
    /** How long the sender may take to give one resource. */
    static final long WAIT_MS = 10_000;
    /**
     * The largest playlist read, wherever it comes from. A sender gives a resource whole
     * and as large as a request may be, which a piece of the video can be; a playlist that
     * large is not one, and to read it as text takes several times its size.
     */
    static final int MAX_PLAYLIST_BYTES = 4 * 1024 * 1024;
    /**
     * How many times in a row a sender may say that one resource is elsewhere. The sender
     * that was measured says so once, for a piece, and names the web. One that names an
     * address of its own which then names the web says so twice. Five is where the fetch
     * of this relay stops on the web ({@link WebFetch.OverHttp}) and where clients of HTTP
     * were long told to stop: room for any honest chain, and a sender that sends in a
     * circle is asked six times and no more. The time is bounded besides: after its
     * first answer the sender has {@link #WAIT_MS} in all, however many answers follow.
     */
    static final int MAX_TURNS = 5;
    private static final int MAX_SERVING = 8;
    /**
     * How long the first request waits for a sender that has not turned a connection
     * around yet. Safari was seen to open its channel before it asks for its video;
     * whether every sender does is not known, and one that asks first is not refused
     * for the order of its requests.
     */
    static final long CHANNEL_WAIT_MS = 3_000;
    /**
     * How many of the playlists a web playlist names are looked into, at the most: more
     * than a video names, its sound and its subtitles counted. The player chooses the one
     * it plays and nothing here knows which, so none is left out below that number.
     */
    static final int MAX_LOOKS = 64;
    private static final String PLAYLIST_TYPE = "application/vnd.apple.mpegurl";

    /** The relays of the app, which report on {@code main}. */
    static Relays relays(MainThread main, ReceiverLog log) {
        return new Relays() {
            @Override public Relay open(String address, SenderResources sender, Host host) {
                SenderRelay relay = new SenderRelay(sender, new WebFetch.OverHttp(), log,
                        onMain(main, host));
                relay.start(address, false);
                return relay;
            }

            @Override public Relay look(String address, SenderResources sender, Host host) {
                SenderRelay relay = new SenderRelay(sender, new WebFetch.OverHttp(), log,
                        onMain(main, host));
                relay.start(address, true);
                return relay;
            }
        };
    }

    private static Relays.Host onMain(MainThread main, Relays.Host host) {
        return new Relays.Host() {
            @Override public void onRelayReady(String localAddress) {
                main.post(() -> host.onRelayReady(localAddress));
            }

            @Override public void onRelayFailed(FailureCause cause, String why) {
                main.post(() -> host.onRelayFailed(cause, why));
            }

            @Override public void onNotOnTheWeb(FailureCause cause, String why) {
                main.post(() -> host.onNotOnTheWeb(cause, why));
            }
        };
    }

    /** One resource of the video, under the name the player asks for it by. */
    private static final class Named {
        final int number;
        final String address;
        final String local;
        /** What the playlist that names it names it for; null for the video itself. */
        final HlsPlaylist.Kind kind;
        /**
         * Named by a playlist read through the sender at an address the sender gave, or
         * by one that was itself named so: its address is beside that one and has its
         * path, of which the log is to say no more than of the address the sender gave.
         */
        volatile boolean besideWhereSent;
        /** What was read of it before the player asked; given once, or each time. */
        byte[] kept;
        String keptType;
        boolean keptForGood;

        Named(int number, String address, String suffix, HlsPlaylist.Kind kind) {
            this.number = number;
            this.address = address;
            this.local = number + suffix;
            this.kind = kind;
        }
    }

    private final ReceiverLog log;
    private final RelayFetch fetch;
    private final PlaylistLook playlists;
    private final Relays.Host host;
    private final String token;
    private final RelayNames<Named> names;
    private final Set<Socket> serving = Collections.synchronizedSet(new HashSet<>());
    private final AtomicBoolean failed = new AtomicBoolean();
    private final ExecutorService workers = new ThreadPoolExecutor(0, MAX_SERVING, 30,
            TimeUnit.SECONDS, new SynchronousQueue<>(), task -> {
                Thread thread = new Thread(task, "relay-serve");
                thread.setDaemon(true);
                return thread;
            });
    private ServerSocket server;
    /** Where {@link #server} listens, while the player may reach it. */
    private InetSocketAddress endpoint;
    private Thread opener;
    private volatile boolean closed;

    /** {@code host} is called on the threads of the relay. */
    SenderRelay(SenderResources sender, WebFetch web, ReceiverLog log, Relays.Host host) {
        this(sender, web, log, host, () -> System.nanoTime() / 1_000_000L);
    }

    /** With the clock {@code clockMs} for how long names last ({@link RelayNames}). */
    SenderRelay(SenderResources sender, WebFetch web, ReceiverLog log, Relays.Host host,
            LongSupplier clockMs) {
        this.names = new RelayNames<>(clockMs);
        this.log = log;
        this.fetch = new RelayFetch(sender, web, log);
        this.playlists = new PlaylistLook(web, log);
        this.host = host;
        byte[] drawn = new byte[16];
        new SecureRandom().nextBytes(drawn);
        StringBuilder hex = new StringBuilder();
        for (byte value : drawn) hex.append(String.format(Locale.ROOT, "%02x", value));
        this.token = hex.toString();
    }

    /**
     * Reads what is at {@code address} and then tells the host, from a thread of its own:
     * ready with the address to give the player, or failed. With {@code look} the address
     * is one of the web that the player could not load, and the relay is ready only if
     * it can give the player what the player could not load by itself: its playlists
     * name what only the sender reads, or it is a playlist under an address that does
     * not say so ({@link HlsPlaylist#saysItIsOne}), which the relay gives under a name
     * that does.
     */
    synchronized void start(String address, boolean look) {
        opener = new Thread(() -> open(address, look), "relay-open");
        opener.setDaemon(true);
        opener.start();
    }

    private void open(String address, boolean look) {
        try {
            // Of no kind yet: what it is is told by what comes.
            RelayFetch.Found first = read(new Named(0, address, "", null), true);
            byte[] body = first.body;
            boolean playlist = HlsPlaylist.looksLikeOne(body);
            if (look && playlist && !HlsPlaylist.saysItIsOne(address)) {
                log.info("Relay: a playlist under an address that does not say it is one; "
                        + "the player is given it under one that does");
            } else if (look && !(playlist && playlists.needsSender(
                    new String(body, StandardCharsets.UTF_8), first.at))) {
                throw new RelayFailure(502, "its playlists name nothing only its sender reads");
            }
            Named top = new Named(0, address, playlist ? ".m3u8" : suffix(address), null);
            if (playlist) {
                top.kept = rewritten(top, first);
                top.keptType = PLAYLIST_TYPE;
            } else {
                top.kept = body;
                top.keptType = first.type;
                top.keptForGood = true;
            }
            int port;
            synchronized (this) {
                if (closed) return;
                names.first(address, top);
                server = new ServerSocket(0, 16, InetAddress.getByAddress(
                        new byte[] {127, 0, 0, 1}));
                port = server.getLocalPort();
                endpoint = new InetSocketAddress(server.getInetAddress(), port);
                PlayerWeb.relayOpened(endpoint);
                Thread acceptor = new Thread(this::accept, "relay-accept");
                acceptor.setDaemon(true);
                acceptor.start();
            }
            log.info("Relay: " + (playlist ? "playlist" : "file of " + body.length + " bytes")
                    + " served to the player on port " + port);
            host.onRelayReady("http://127.0.0.1:" + port + "/" + token + "/" + top.local);
        } catch (RelayFailure failure) {
            if (look && failure.notOnTheWeb) {
                // What the player would learn only by asking until it tires of it.
                if (closed || !failed.compareAndSet(false, true)) return;
                log.info("Relay: " + failure.getMessage());
                host.onNotOnTheWeb(failure.cause, failure.getMessage());
            } else {
                fail(failure.cause, failure.getMessage());
            }
        } catch (IOException failure) {
            fail(FailureCause.OTHER, "the relay cannot listen: " + failure.getMessage());
        }
    }

    /** The address the server listens on, or null before the relay is ready: for the tests. */
    synchronized InetAddress listensOn() {
        return server == null ? null : server.getInetAddress();
    }

    private void accept() {
        ServerSocket listening;
        synchronized (this) {
            listening = server;
        }
        while (!closed) {
            Socket socket;
            try {
                socket = listening.accept();
            } catch (IOException over) {
                break;
            }
            serving.add(socket);
            try {
                workers.execute(() -> serve(socket));
            } catch (RejectedExecutionException busy) {
                // The player asks for a handful of things at a time; more is not a player.
                serving.remove(socket);
                closeQuietly(socket);
            }
        }
    }

    private void serve(Socket socket) {
        try {
            socket.setSoTimeout(15_000);
            socket.setTcpNoDelay(true);
            String head = RelayHttp.readHead(socket.getInputStream());
            OutputStream out = socket.getOutputStream();
            if (head == null) return;
            RelayHttp.Request request = RelayHttp.request(head);
            if (!request.get && !request.headOnly) {
                log.info("Relay: refused to its player with 405: a request that is no GET");
                RelayHttp.respond(out, 405, "Method Not Allowed", null, new byte[0], null, true);
                return;
            }
            Named named = named(request.target);
            if (named == null) named = readAgain(request.target);
            if (named == null) {
                log.info("Relay: refused to its player with 404: it asked for "
                        + RequestShapes.relayTarget(request.target, token)
                        + ", which it does not hold");
                RelayHttp.respond(out, 404, "Not Found", null, new byte[0], null,
                        request.headOnly);
                return;
            }
            names.asked(named.number);
            byte[] body;
            String type;
            try {
                byte[] kept;
                synchronized (this) {
                    kept = named.kept;
                    if (!named.keptForGood) named.kept = null;
                }
                if (kept != null) {
                    body = kept;
                    type = named.keptType;
                } else {
                    RelayFetch.Found found = read(named, false);
                    if (found.body == null) {
                        RelayHttp.sendElsewhere(out, found.at);
                        return;
                    }
                    body = found.body;
                    type = found.type;
                    if (HlsPlaylist.looksLikeOne(body)) {
                        body = rewritten(named, found);
                        type = PLAYLIST_TYPE;
                    } else {
                        log.info("Relay: piece " + named.number + " given by the sender: "
                                + body.length + " bytes");
                    }
                }
            } catch (RelayFailure failure) {
                log.info("Relay: refused to its player with " + failure.status + ": resource "
                        + named.number + ", " + failure.getMessage());
                RelayHttp.respond(out, failure.status, "Not Given", null, new byte[0], null,
                        request.headOnly);
                fail(failure.cause, failure.getMessage());
                return;
            }
            // It gives again: a failure after this is news, and is told.
            failed.set(false);
            RelayHttp.respond(out, 200, "OK", type, body, request.range, request.headOnly);
        } catch (IOException gone) {
            // The player dropped the connection: it moved elsewhere, or it is over.
        } finally {
            serving.remove(socket);
            closeQuietly(socket);
        }
    }

    /** The resource the player asks for with {@code target}, or null when it names none. */
    private Named named(String target) {
        int number = number(target);
        return number < 0 ? null : names.get(number);
    }

    /** The name the player asks for with {@code target}, or -1 when it asks for none. */
    private int number(String target) {
        String prefix = "/" + token + "/";
        if (!target.startsWith(prefix)) return -1;
        int end = prefix.length();
        while (end < target.length() && target.charAt(end) >= '0' && target.charAt(end) <= '9') {
            end++;
        }
        if (end == prefix.length() || end - prefix.length() > 9) return -1;
        return Integer.parseInt(target.substring(prefix.length(), end));
    }

    /**
     * The resource the player asks for with {@code target} when its name was let go to make
     * room ({@link RelayNames}): the playlist that named it is read again, which gives it its
     * name back. Null when no playlist let it go, or when it is no longer where it was.
     */
    private Named readAgain(String target) {
        int number = number(target);
        int playlist = number < 0 ? -1 : names.letGoBy(number);
        Named named = playlist < 0 ? null : names.get(playlist);
        if (named == null) return null;
        try {
            log.info("Relay: playlist " + playlist + " is read again for resource " + number
                    + ", one of the names it let go");
            rewritten(named, read(named, false));
        } catch (RelayFailure failure) {
            log.info("Relay: playlist " + playlist + " cannot be read again: "
                    + failure.getMessage());
            return null;
        }
        return names.get(number);
    }

    /**
     * The name the player is given, in {@code reading}, for what is at {@code address};
     * with {@code besideWhereSent}, an address named beside one the sender gave.
     */
    private static String name(RelayNames<Named>.Reading reading, String address,
            HlsPlaylist.Kind kind, boolean besideWhereSent) {
        Named named = reading.name(address, number -> new Named(number, address,
                kind == HlsPlaylist.Kind.PLAYLIST ? ".m3u8" : suffix(address), kind));
        // Once and for good, should another playlist name the same address.
        if (besideWhereSent) named.besideWhereSent = true;
        return named.local;
    }

    /**
     * The end of the path of {@code address} when it looks like the kind of a file, which
     * a player may tell a piece by; empty otherwise.
     */
    static String suffix(String address) {
        int end = address.length();
        for (int i = 0; i < address.length(); i++) {
            char c = address.charAt(i);
            if (c == '?' || c == '#') {
                end = i;
                break;
            }
        }
        int dot = address.lastIndexOf('.', end - 1);
        if (dot < 0 || dot < address.lastIndexOf('/', end - 1) || end - dot > 6
                || end - dot < 2) {
            return "";
        }
        for (int i = dot + 1; i < end; i++) {
            char c = address.charAt(i);
            boolean plain = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9');
            if (!plain) return "";
        }
        return address.substring(dot, end);
    }

    /** What {@code named} stands for, read by {@link RelayFetch#read}. */
    private RelayFetch.Found read(Named named, boolean first) throws RelayFailure {
        return fetch.read(named.number, named.address, named.kind, named.besideWhereSent,
                first);
    }

    /**
     * The playlist {@code found} of {@code named} as the player is given it. What it
     * names is beside the address it was read at, which is not the one {@code named} has
     * when its sender said it is elsewhere, or when the server of its address sent the
     * fetch elsewhere: a link that leads to another server. Read through the sender
     * where the sender sent, it names what is beside an address the sender gave.
     */
    private byte[] rewritten(Named named, RelayFetch.Found found) throws RelayFailure {
        byte[] body = found.body;
        // Before it is made a text: the web is read no further than that, and a sender
        // gives up to a whole request.
        if (body.length > MAX_PLAYLIST_BYTES) {
            throw new RelayFailure(502, "playlist " + named.number + " is larger than a playlist "
                    + "may be: " + body.length + " bytes");
        }
        int[] through = new int[2];
        RelayNames<Named>.Reading reading = names.reading(named.number);
        try {
            String given = HlsPlaylist.rewrite(new String(body, StandardCharsets.UTF_8),
                    found.at, (address, kind) -> {
                        through[kind == HlsPlaylist.Kind.PLAYLIST ? 0 : 1]++;
                        return name(reading, address, kind, found.whereItsSenderSent);
                    });
            reading.done();
            sayMadeRoom(reading);
            log.info("Relay: playlist " + named.number + " read "
                    + (found.throughSender ? "through the sender" : found.whereItsServerSent
                            ? "from the web, where its server sent" : "from the web")
                    + ": " + body.length
                    + " bytes, " + through[0] + " playlists and " + through[1]
                    + " pieces to ask for here");
            return given.getBytes(StandardCharsets.UTF_8);
        } catch (RelayNames.FullException full) {
            reading.abandoned();
            sayMadeRoom(reading);
            throw new RelayFailure(502, "playlist " + named.number + " cannot be given: "
                    + full.getMessage());
        } catch (HlsPlaylist.ProtectedException locked) {
            reading.abandoned();
            sayMadeRoom(reading);
            throw new RelayFailure(403, "its content is protected (" + locked.getMessage()
                    + "): it plays on its sender only", FailureCause.PROTECTED, false);
        }
    }

    /**
     * Says which playlists were let go to make room for {@code reading}, given or refused:
     * a name asked for later is not held because of it.
     */
    private void sayMadeRoom(RelayNames<Named>.Reading reading) {
        for (String letGo : reading.madeRoom()) {
            log.info("Relay: to stay within " + RelayNames.MAX_NAMES + " names, the names of "
                    + letGo + " were let go; asked for again, it is read again");
        }
    }

    /** Tells the host, once for as long as nothing is given: see {@link Relays.Host}. */
    private void fail(FailureCause cause, String why) {
        if (closed || !failed.compareAndSet(false, true)) return;
        log.info("Relay: " + why);
        host.onRelayFailed(cause, why);
    }

    @Override public void close() {
        ServerSocket listening;
        synchronized (this) {
            if (closed) return;
            closed = true;
            listening = server;
            if (endpoint != null) PlayerWeb.relayClosed(endpoint);
            if (opener != null) opener.interrupt();
        }
        closeQuietly(listening);
        Socket[] open;
        synchronized (serving) {
            open = serving.toArray(new Socket[0]);
        }
        for (Socket socket : open) closeQuietly(socket);
        // Whoever waits for the sender waits no more.
        workers.shutdownNow();
    }

    private static void closeQuietly(java.io.Closeable resource) {
        if (resource == null) return;
        try {
            resource.close();
        } catch (IOException ignored) {
            // Closing is best effort.
        }
    }
}
