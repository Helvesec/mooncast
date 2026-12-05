package tv.mooncast.receiver.airplay;

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import tv.mooncast.receiver.MirrorMediaKeyExchange;
import tv.mooncast.receiver.net.BodyTooLargeException;
import tv.mooncast.receiver.net.HttpRequest;
import tv.mooncast.receiver.net.HttpRequestReader;
import tv.mooncast.receiver.net.HttpResponse;
import tv.mooncast.receiver.net.ServingThreads;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.BplistException;
import tv.mooncast.receiver.protocol.LegacyPairingException;
import tv.mooncast.receiver.protocol.LegacyTransientPairing;
import tv.mooncast.receiver.protocol.OpenPhairPlayMediaKeyExchange;
import tv.mooncast.receiver.protocol.PinPairingDesk;
import tv.mooncast.receiver.protocol.PinPairingException;

/**
 * One control connection: the sender pairs, proves it may wrap a media key, then sets up,
 * runs and tears down a session with RTSP requests. Every request gets exactly one response,
 * in order.
 */
final class ControlConnection implements Closeable, SenderParameters.Listener {
    private static final int MAX_BODY_BYTES = 32 * 1024 * 1024;
    /**
     * How many streams one SETUP may name. A sender names one, its screen or its sound; a
     * session has two.
     */
    static final int MAX_STREAMS_PER_SETUP = 8;
    private static final String PLIST = "application/x-apple-binary-plist";
    private static final String OCTETS = "application/octet-stream";
    private static final String PARAMETERS = "text/parameters";
    /**
     * The methods {@link #handle} serves, as the answer to OPTIONS names them. ANNOUNCE and
     * PAUSE, with which an audio sender of the older kind opens and suspends its stream,
     * are not among them: they get the 501 of any request that is not served.
     */
    private static final String METHODS = "SETUP, RECORD, FLUSH, TEARDOWN, "
            + "OPTIONS, GET_PARAMETER, SET_PARAMETER, POST, GET";

    private final AirPlayReceiver receiver;
    private final ReceiverConfig config;
    private final ReceiverLog log;
    /** Where a fault of this connection is told. */
    private final ServingThreads.Journal faults;
    private final Socket socket;
    private final Thread thread;
    /**
     * The steps of the end of the connection, in their order, made with the connection:
     * its end then makes nothing by itself, and is taken to its end by a thread that
     * found no memory left for the smallest object. They release what the requests of
     * the connection built up. Only the control thread takes them, at its end: close()
     * can come from any thread while a request is being handled, and what that request
     * then opens (a session, a pairing, a key exchange) must not outlive the connection.
     * What close() does is among them, each thing a step of its own: a close that failed
     * half way, on whatever thread, says the connection closed and is not made twice.
     */
    private final Runnable[] endSteps;
    /**
     * What the journal names the end of a connection by. The text of a literal is made the
     * first time it is read: read here, it is made with the first connection and not by a
     * thread that failed for want of memory.
     */
    private final String ending = "Control connection close";
    /** Reads the requests; null until the control thread has made it. Its thread only. */
    private HttpRequestReader reader;
    private final SecureRandom random = new SecureRandom();
    /** Tells the log what the sender says and asks beside its streams. */
    private final SenderJournal journal;
    private final SenderParameters parameters;
    private final ConnectionMusicRemote musicRemote;
    /** Null for a receiver that only mirrors: media requests are then not served. */
    private final PlaybackRequests playbackRequests;
    /** Null for a host that shows no pairing code: pairing by code is then not served. */
    private final PinPairingDesk codePairing;
    /** This connection verified a key that paired by code. Control thread only. */
    private boolean pairedByCode;
    private LegacyTransientPairing pairing;
    private MirrorMediaKeyExchange mediaKeys;
    /** Written by the control thread only; close() reads it from any thread. */
    private volatile MirrorSession session;
    private InetAddress senderAddress;
    private double volume;
    /** The sender set a volume on this connection; a session that opens later starts with it. */
    private boolean volumeSet;
    private volatile boolean closed;
    /** When the last request of this connection was read; when it was accepted, before any. */
    private volatile long quietSinceNs = System.nanoTime();
    /** True once the connection was turned around and carries a channel. */
    private volatile boolean channel;
    /** The channel it then carries, for the end of the connection. Control thread only. */
    private ReverseChannel carried;

    ControlConnection(AirPlayReceiver receiver, Socket socket) {
        this.receiver = receiver;
        this.config = receiver.config();
        this.log = config.log;
        this.faults = log::warn;
        this.journal = new SenderJournal(log);
        this.parameters = new SenderParameters(journal, this);
        this.musicRemote = new ConnectionMusicRemote(config);
        this.socket = socket;
        this.senderAddress = socket.getInetAddress();
        this.pairing = new LegacyTransientPairing(config.identity.pairingIdentity(), random);
        this.playbackRequests = receiver.playback() == null ? null
                : new PlaybackRequests(receiver.playback(), receiver.info(), log, this::close);
        this.codePairing = receiver.codePairing();
        // Its end closes the connection and releases the rest: a fault only has to be told.
        this.thread = new ServingThreads(faults, this::close)
                .daemon("airplay-control", this::run);
        this.endSteps = new Runnable[] {
            // First, as when it followed the channel at once. A step, and not what a
            // finally around the channel does: its fault would take the place of the
            // one that ended the channel, and the log would name the thread with it.
            () -> {
                if (carried != null) receiver.playback().channelClosed(carried);
            },
            () -> {
                if (reader != null) reader.release();
            },
            this::cut,
            () -> {
                MirrorSession open = session;
                if (open != null) open.close();
            },
            () -> receiver.forget(this),
            musicRemote::close,
            () -> pairing.close(),
            () -> {
                if (codePairing != null) codePairing.release(this);
            },
            () -> {
                if (mediaKeys != null) mediaKeys.close();
            },
            () -> {
                if (playbackRequests != null) playbackRequests.connectionClosed();
            },
        };
    }

    void start() { thread.start(); }

    /** Since when this connection asked nothing: see {@link AirPlayReceiver#MAX_CONNECTIONS}. */
    long quietSinceNs() { return quietSinceNs; }

    /**
     * True for a connection that is not closed to make room for another: it holds a
     * session, carries a channel, put on screen what is there for a sender that is, or
     * has its pairing code on screen, which its user is typing while it says nothing.
     */
    boolean holdsSomething() {
        return session != null || channel
                || (playbackRequests != null && playbackRequests.senderIsPresent())
                || (codePairing != null && codePairing.isHeldBy(this));
    }

    private void run() {
        String serverName = "AirTunes/" + config.sourceVersion;
        try {
            socket.setTcpNoDelay(true);
            socket.setKeepAlive(true);
            int idleLimit = (int) Math.min(config.idleLimitMs, Integer.MAX_VALUE);
            socket.setSoTimeout(idleLimit);
            BufferedInputStream in = new BufferedInputStream(socket.getInputStream(), 64 * 1024);
            if (config.trustProxyHeader) readProxyHeader(in);
            reader = new HttpRequestReader(in, MAX_BODY_BYTES, receiver.bodies(),
                    this::tooSlow);
            OutputStream out = socket.getOutputStream();
            while (!closed) {
                // A session has its watchdog, which its media feed as well as its requests.
                // Without one only requests show that the sender is still there, and a
                // connection that asks nothing must not keep its thread for ever.
                socket.setSoTimeout(session == null ? idleLimit : 0);
                awaitRequest(in);
                // Closed while it waited, and still it has a request to read: the socket
                // could not be closed, which happens when no memory is left to close it
                // with. What the connection held is released, its session is over and
                // the sink may be another's: the request is not served.
                if (closed) break;
                HttpRequest request;
                try {
                    request = reader.read();
                } catch (BodyTooLargeException refused) {
                    // Answered on its head alone, and closed: the body is not read. The
                    // answer is written and sent first, and a sender reads it though the
                    // connection is then closed over what it still sends.
                    log.info("Control request -> 413: a body of " + refused.announced()
                            + " bytes, " + MAX_BODY_BYTES + " at the most");
                    out.write(HttpResponse.status(413, "Request Entity Too Large")
                            .header("Connection", "close").encode(refused.head(), serverName));
                    out.flush();
                    break;
                }
                if (request == null) break;
                quietSinceNs = System.nanoTime();
                if (session != null) session.touch();
                HttpResponse response;
                try {
                    response = handle(request);
                } catch (BplistException | LegacyPairingException | GeneralSecurityException
                        | IllegalArgumentException refused) {
                    log.info("Request refused: " + refused.getClass().getSimpleName());
                    response = HttpResponse.status(400, "Bad Request");
                }
                if (response.status() >= 400) log.info("Control request -> " + response.status());
                // Handled: return the room before any answer can reach the sender,
                // which may immediately send another body on any connection.
                reader.release();
                out.write(response.encode(request, serverName));
                out.flush();
                // Written: a sender that gave a resource in this request has its answer,
                // and may be asked for the next.
                if (playbackRequests != null) playbackRequests.answerWritten();
                ReverseChannel events = playbackRequests == null ? null
                        : playbackRequests.takeUpgrade();
                if (events != null) {
                    // The connection now belongs to the channel: the sender only answers
                    // on it, and says nothing for as long as nothing happens. After each
                    // idle limit of silence the channel is asked whether it is still wanted.
                    socket.setSoTimeout(idleLimit);
                    channel = true;
                    carried = events;
                    events.serve(in, out, () -> receiver.playback().keepsChannel(events));
                    break;
                }
                if (response.closesConnection()) break;
            }
        } catch (SocketTimeoutException idle) {
            log.info("Control connection closed: no request for " + config.idleLimitMs + " ms");
        } catch (IOException failure) {
            if (!closed) log.info("Control connection ended: " + failure.getClass().getSimpleName());
        } finally {
            // Each step is taken whatever became of those before it.
            for (Runnable step : endSteps) {
                ServingThreads.step(faults, ending, step);
            }
        }
    }

    /** The room of a body this sender is slow to send went to the body of another. */
    private void tooSlow() {
        log.info("Control connection closed: its body came too slowly to keep its room "
                + "from another");
        close();
    }

    /**
     * Waits for the first byte of the next request, and leaves it unread. Without a session
     * the wait ends, with the exception of the idle limit, when it lasted that long; except
     * on the one connection that put on screen what is there, while its sender keeps a
     * channel open, which shows it is still there: it looks at a photo, or watches a video,
     * and has nothing to ask meanwhile.
     */
    private void awaitRequest(BufferedInputStream in) throws IOException {
        while (true) {
            in.mark(1);
            try {
                in.read();
                in.reset();
                return;
            } catch (SocketTimeoutException idle) {
                // Nothing was read: the wait can start again without losing a byte. A sender
                // whose code is on screen says nothing while its user types the code.
                boolean present = playbackRequests != null && playbackRequests.senderIsPresent();
                boolean typing = codePairing != null && codePairing.isHeldBy(this);
                if (!present && !typing) throw idle;
            }
        }
    }

    private HttpResponse handle(HttpRequest request) throws IOException, BplistException,
            LegacyPairingException, GeneralSecurityException {
        String path = request.path();
        if (config.requirePairingCode && !pairedByCode && !BeforePairing.allows(request)) {
            log.info("Refused to a sender that has not paired by code");
            return unauthorized();
        }
        if (!config.requirePairingCode || pairedByCode) {
            if (session == null) musicRemote.accept(request, senderAddress);
            else session.remoteHeaders(request);
        }
        switch (request.method()) {
            case "OPTIONS":
                // PUT carries photos and properties: only a receiver that serves them
                // says so.
                return HttpResponse.ok().header("Public",
                        playbackRequests == null ? METHODS : METHODS + ", PUT");
            case "GET":
                if (path.equals("/info")) {
                    return HttpResponse.ok().body(PLIST,
                            receiver.info().infoDocument(request.body().length > 0));
                }
                break;
            case "POST":
                switch (path) {
                    case "/pair-setup":
                        pairing.close();
                        pairing = new LegacyTransientPairing(config.identity.pairingIdentity(),
                                random);
                        return HttpResponse.ok().body(OCTETS,
                                pairing.acceptPairSetup(request.body()));
                    case "/pair-verify":
                        return pairVerify(request.body());
                    case "/pair-pin-start":
                    case "/pair-setup-pin":
                        if (codePairing != null) return pairByCode(request);
                        break;
                    case "/fp-setup":
                        if (mediaKeys == null) mediaKeys = new OpenPhairPlayMediaKeyExchange();
                        return HttpResponse.ok().body(OCTETS,
                                mediaKeys.acceptFpSetup(request.body()));
                    case "/command":
                    case "/feedback":
                    case "/audioMode":
                        journal.command(request);
                        return HttpResponse.ok();
                    default:
                        break;
                }
                break;
            case "SETUP":
                return setup(request);
            case "RECORD":
                log.info("Sender started streaming");
                return HttpResponse.ok();
            case "FLUSH":
                journal.command(request);
                if (session != null) {
                    session.flushAudio(FlushPoint.parse(request.header("RTP-Info")));
                }
                return HttpResponse.ok();
            case "GET_PARAMETER":
                return getParameter(request);
            case "SET_PARAMETER":
                return setParameter(request);
            case "TEARDOWN":
                return teardown(request);
            default:
                break;
        }
        if (playbackRequests != null) {
            HttpResponse served = playbackRequests.handle(request);
            if (served != null) return served;
        }
        log.info("Not served: control request (" + request.body().length + " bytes)");
        return HttpResponse.status(501, "Not Implemented");
    }

    private HttpResponse pairVerify(byte[] body) throws LegacyPairingException {
        if (body.length > 0 && body[0] == 1) {
            if (config.requirePairingCode && !(body.length == 68 && config.pairedSenders
                    .contains(java.util.Arrays.copyOfRange(body, 36, 68)))) {
                log.info("Refused: pair-verify by a sender that has not paired by code");
                return unauthorized();
            }
            if (pairing.state() != LegacyTransientPairing.State.NEW
                    && pairing.state() != LegacyTransientPairing.State.PAIRED) {
                pairing.close();
                pairing = new LegacyTransientPairing(config.identity.pairingIdentity(), random);
            }
            return HttpResponse.ok().body(OCTETS, pairing.beginVerify(body));
        }
        pairing.completeVerify(body);
        // The sender proved it holds its key: when that key paired by code, it came back.
        pairedByCode = pairing.verifiedPeerPublicKey().map(config.pairedSenders::touch)
                .orElse(false);
        return HttpResponse.ok();
    }

    /** The requests of a pairing by a code on screen; see {@link PinPairingDesk}. */
    private HttpResponse pairByCode(HttpRequest request) {
        try {
            if (request.path().equals("/pair-pin-start")) {
                codePairing.showCode(this);
                return HttpResponse.ok();
            }
            return HttpResponse.ok().body(PLIST, codePairing.accept(this, request.body()));
        } catch (PinPairingException refused) {
            log.info("Code pairing refused: " + refused.reason());
            return refused.reason() == PinPairingException.Reason.MALFORMED
                    ? HttpResponse.status(400, "Bad Request") : unauthorized();
        }
    }

    /**
     * The one answer to whatever a pairing refuses. The status is supposed: the public
     * documentation of the protocol names none.
     */
    private static HttpResponse unauthorized() {
        return HttpResponse.status(470, "Connection Authorization Required");
    }

    private HttpResponse setup(HttpRequest request) throws IOException, BplistException,
            GeneralSecurityException {
        Map<String, Object> offer = BplistCodec.readTreeDictionary(request.body());
        // Before the session opens: an offer that is not served must change nothing. Each
        // stream named closes the one of its kind before it and opens another, with its
        // ports, its threads and the output of the host: a list may name a thousand.
        Object streams = offer.get("streams");
        int streamCount = streams instanceof List<?> list ? list.size() : 0;
        log.info("SETUP (" + request.body().length + " bytes, " + streamCount + " streams)");
        if (streamCount > MAX_STREAMS_PER_SETUP) {
            throw new IllegalArgumentException("A SETUP of " + streamCount + " streams");
        }
        Map<String, Object> reply = new LinkedHashMap<>();
        if (session == null) {
            StreamKeys keys = null;
            Object wrappedKey = offer.get("ekey");
            if (wrappedKey instanceof byte[]) {
                if (mediaKeys == null) {
                    return HttpResponse.status(403, "Forbidden").closeConnection();
                }
                byte[] mediaKey = mediaKeys.unwrapMediaKey((byte[]) wrappedKey);
                byte[] pairSecret = pairing.verifiedPairSecret().orElse(null);
                keys = new StreamKeys(mediaKey, pairSecret);
                java.util.Arrays.fill(mediaKey, (byte) 0);
                if (pairSecret != null) java.util.Arrays.fill(pairSecret, (byte) 0);
            }
            Object vector = offer.get("eiv");
            MirrorSession opening = new MirrorSession(receiver, socket.getInetAddress(),
                    senderAddress, keys, vector instanceof byte[] ? (byte[]) vector : new byte[16],
                    text(offer, "name"), text(offer, "model"),
                    SenderDevice.of(offer.get("deviceID")), this::onSessionClosed);
            opening.musicRemote(musicRemote.take(senderAddress));
            // Visible to close() before it opens: see release().
            session = opening;
            try {
                reply.putAll(opening.open((int) MirrorSession.number(offer, "timingPort", 0)));
            } catch (IOException | RuntimeException failure) {
                // The request is refused, and the connection may live on: the next request
                // must not find a session the sink never heard of.
                session = null;
                opening.close();
                throw failure;
            }
            log.info("Session opened");
            // A sender may set its volume before it opens the session, and does not say it
            // again: the sink, which hears of volumes only through a session, is told now.
            if (volumeSet) opening.setVolume(volume);
        }
        if (streams instanceof List<?> list) {
            List<Object> replies = new ArrayList<>();
            for (Object stream : list) {
                if (stream instanceof Map<?, ?>) {
                    replies.add(session.setupStream((Map<?, ?>) stream));
                }
            }
            reply.put("streams", replies);
        }
        return HttpResponse.ok().body(PLIST, BplistCodec.write(reply));
    }

    private HttpResponse getParameter(HttpRequest request) {
        journal.command(request);
        byte[] body = request.body();
        if (TextParameters.asksForVolume(body)) {
            return HttpResponse.ok().body(PARAMETERS,
                    String.format(Locale.ROOT, "volume: %.6f\r\n", volume)
                            .getBytes(StandardCharsets.US_ASCII));
        }
        return HttpResponse.ok();
    }

    private HttpResponse setParameter(HttpRequest request) {
        // What is read of it, and how much of it at the most: see SenderParameters.
        parameters.accept(request);
        return HttpResponse.ok();
    }

    @Override public void onVolume(double decibels) {
        volume = decibels;
        volumeSet = true;
        if (session != null) session.setVolume(volume);
    }

    /** A track is told to the session that plays it; without one there is nobody to tell. */
    @Override public void onTrackInfo(TrackInfoReader.Reading reading) {
        MirrorSession playing = session;
        if (playing != null) playing.tellTrackInfo(reading);
    }

    @Override public void onTrackPlaybackState(TrackPlaybackState state) {
        if (session != null) session.tellTrackPlaybackState(state);
    }

    @Override public void onTrackArtwork(byte[] image) {
        MirrorSession playing = session;
        if (playing != null) playing.tellTrackArtwork(image);
    }

    @Override public void onTrackProgress(long start, long current, long end, long timestamp) {
        MirrorSession playing = session;
        if (playing != null) playing.tellTrackProgress(start, current, end, timestamp);
    }

    private HttpResponse teardown(HttpRequest request) throws BplistException {
        List<Long> types = new ArrayList<>();
        if (request.body().length > 0) {
            types = MirrorSession.streamTypes(
                    BplistCodec.readTreeDictionary(request.body()).get("streams"));
        }
        if (session == null) return HttpResponse.ok();
        if (types.isEmpty()) {
            log.info("Sender ended the session");
            MirrorSession ended = session;
            session = null;
            ended.close();
            return HttpResponse.ok().closeConnection();
        }
        log.info("Sender closed streams " + types);
        session.teardownStreams(types);
        return HttpResponse.ok();
    }

    /**
     * The session of this connection ended. When something else ended it (the watchdog, a
     * sender taking over, the host) the sender must see its connection close. When a request
     * on this connection did, its response is still to be written: the request loop closes
     * the connection afterwards.
     */
    private void onSessionClosed() {
        if (Thread.currentThread() != thread) close();
    }

    /** Reads a PROXY protocol v1 line, written by a trusted relay in front of this receiver. */
    private void readProxyHeader(BufferedInputStream in) throws IOException {
        in.mark(8);
        byte[] start = new byte[6];
        int read = in.read(start);
        if (read != 6 || !new String(start, StandardCharsets.US_ASCII).equals("PROXY ")) {
            in.reset();
            return;
        }
        StringBuilder line = new StringBuilder();
        int next;
        while ((next = in.read()) >= 0 && next != '\n' && line.length() < 128) {
            line.append((char) next);
        }
        String[] fields = line.toString().trim().split(" ");
        if (fields.length >= 2) senderAddress = InetAddress.getByName(fields[1]);
    }

    private static String text(Map<String, Object> values, String key) {
        Object value = values.get(key);
        return value instanceof String ? (String) value : "";
    }

    /**
     * Cuts the connection: the sender sees it close, and the control thread, which then
     * fails to read or write, ends and releases the rest.
     */
    @Override public void close() {
        if (closed) return;
        cut();
        MirrorSession open = session;
        if (open != null) open.close();
        receiver.forget(this);
    }

    private void cut() {
        closed = true;
        try {
            socket.close();
        } catch (IOException ignored) {
            // Closing is best effort.
        }
    }
}
