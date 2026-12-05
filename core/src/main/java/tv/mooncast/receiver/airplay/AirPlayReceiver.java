package tv.mooncast.receiver.airplay;

import java.io.Closeable;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.SecureRandom;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import tv.mooncast.receiver.net.BodyBudget;
import tv.mooncast.receiver.net.PeerGate;
import tv.mooncast.receiver.net.ServingLoop;
import tv.mooncast.receiver.net.WaitedCloses;
import tv.mooncast.receiver.protocol.PinPairingDesk;

/**
 * An AirPlay receiver: it accepts control connections from senders and gives the screen and
 * the audio output, through one {@link MediaSink}, to the session opened last. With a
 * {@link PlaybackSink} it also plays the video or shows the photo a sender hands over, which
 * shares the screen and the sound with the sessions by the same rule: the last to ask has
 * them, each for what it uses. A video uses both, a photo the screen alone, and a session
 * the sound from the moment it sets up an audio stream and the screen from the moment it
 * sets up a screen stream. One case is apart: the video or the photo a sender hands over while
 * its own session mirrors does not close that session, which stays open under it and has the
 * screen and the sound back when it is over ({@link #takeScreenForPlayback}). Discovery is not
 * done here; publish {@link #info()} with the DNS-SD service of the platform.
 */
public final class AirPlayReceiver implements Closeable {
    /**
     * The memory the bodies of requests and of replies take while they are received and
     * handled, all connections together: two of the largest, which are photos.
     */
    static final long BODIES_IN_FLIGHT_BYTES = 2L * ReverseChannel.MAX_REPLY_BODY_BYTES;

    /**
     * {@link #BODIES_IN_FLIGHT_BYTES} for a runtime that may take {@code maxMemory} bytes:
     * a quarter of that at the most. The bodies in flight are not all a sender has the
     * receiver hold: there are the photos kept ahead ({@link PhotoCache}) and those the
     * host shows and decodes. Each had its own fixed bound, and together they were more
     * than the 192 MiB a television gives an application.
     */
    static long bodiesInFlightBytes(long maxMemory) {
        return Math.min(BODIES_IN_FLIGHT_BYTES, maxMemory / 4);
    }
    /**
     * How many control connections are open at a time. A sender that mirrors holds one, and
     * one that hands a video over a handful; each costs the receiver a thread and its
     * buffer, and any device of the network opens as many as it likes.
     */
    static final int MAX_CONNECTIONS = 64;

    private final ReceiverConfig config;
    private final MediaSink sink;
    private final ReceiverInfo info;
    /** Null for a receiver that only mirrors. */
    private final MediaPlayback playback;
    /** Null for a host that shows no pairing code. */
    private final PinPairingDesk codePairing;
    private final Set<ControlConnection> connections = ConcurrentHashMap.newKeySet();
    private final BodyBudget bodies =
            new BodyBudget(bodiesInFlightBytes(Runtime.getRuntime().maxMemory()));
    /** Refuses, at every listener, the connections that do not come from the local network. */
    private final PeerGate gate;
    /** Held while the sink passes from one session to the next, so that two cannot take it at once. */
    private final Object takeover = new Object();
    /** How many connections were closed or refused for another; the accepting thread's. */
    private long crowdedOut;
    private ServerSocket listener;
    private Thread acceptor;
    private MirrorSession active;
    /** True once {@link #active} set up a screen stream: it then shows the screen as well. */
    private boolean activeShowsScreen;
    /** True once {@link #active} set up an audio stream: only then does it play sound. */
    private boolean activePlaysSound;
    /**
     * Stands for the video or the photo that covers {@link #active}, which its own sender
     * handed over and under which the session stays open; null when nothing covers it.
     * One object for each time the screen is taken so: what ends gives the screen back
     * with the one it took it with, and a video that reports its end late does not give
     * back the screen of the one that replaced it.
     */
    private Object cover;
    /** The number of {@link #cover} as its sink heard it; guarded as {@link #cover}. */
    private long coverNumber;
    /** How many times a session was covered, to number each for the sink; under the takeover. */
    private long covers;
    private volatile boolean closed;

    /** A receiver that mirrors and serves no media request. */
    public AirPlayReceiver(ReceiverConfig config, MediaSink sink) {
        this(config, sink, null);
    }

    /**
     * A receiver that also serves the media requests when {@code playbackSink} is not null.
     * Whether senders are told so is the choice of {@link ReceiverConfig#mediaPlayback};
     * telling them without a sink to serve them is refused here.
     */
    public AirPlayReceiver(ReceiverConfig config, MediaSink sink, PlaybackSink playbackSink) {
        if (config.mediaPlayback && playbackSink == null) {
            throw new IllegalArgumentException(
                    "Media playback is announced but no PlaybackSink is given to serve it");
        }
        this.config = config;
        this.sink = sink;
        this.info = new ReceiverInfo(config);
        this.gate = new PeerGate(config.peerRule, config.log::info);
        this.playback = playbackSink == null ? null
                : new MediaPlayback(this, playbackSink, config.log);
        this.codePairing = config.pairingCodes == null ? null
                : new PinPairingDesk(config.identity.pairingIdentity(), config.pairedSenders,
                        config.pairingCodes, config.pairingClock, new SecureRandom(),
                        config.log::info);
    }

    public synchronized void start() throws IOException {
        if (listener != null) throw new IllegalStateException("Already started");
        // Before any session: the first close of a socket waited on is made with memory.
        WaitedCloses.makeOnce();
        listener = new ServerSocket();
        listener.setReuseAddress(true);
        listener.bind(new InetSocketAddress(config.bindAddress, config.controlPort), 8);
        acceptor = new Thread(this::accept, "airplay-accept");
        acceptor.setDaemon(true);
        acceptor.start();
        config.log.info("Receiver listening on port " + port());
        gate.started();
    }

    /** The control port senders connect to; valid once started. */
    public synchronized int port() { return listener.getLocalPort(); }

    public ReceiverInfo info() { return info; }

    /**
     * How many senders are connected right now, whether or not they have opened a session:
     * for a host that must not close the receiver under one of them.
     */
    public int connectedSenders() { return connections.size(); }

    ReceiverConfig config() { return config; }

    MediaSink sink() { return sink; }

    /** What every listener asks before it serves a connection it accepted. */
    PeerGate gate() { return gate; }

    /** Where every connection takes room for a body before it reads it. */
    BodyBudget bodies() { return bodies; }

    /** What serves the media requests, or null for a receiver that only mirrors. */
    MediaPlayback playback() { return playback; }

    /**
     * The host no longer shows the pairing code {@code shown}: its viewer sent it away. The
     * code pairs nobody from then on.
     */
    public void dismissPairingCode(String shown) {
        if (codePairing != null) codePairing.dismiss(shown);
    }

    /** What pairs a sender by a code on screen, or null for a host that shows none. */
    PinPairingDesk codePairing() { return codePairing; }

    /**
     * Accepts connections until the receiver closes. A turn that fails, at the accept or
     * between it and the thread of the connection, costs the connection it was about and
     * a pause: see {@link ServingLoop}.
     */
    private void accept() {
        new ServingLoop("airplay-accept", config.log::warn, () -> closed).run(() -> {
            Socket socket = listener.accept();
            try {
                serve(socket);
            } catch (Throwable fault) {
                try {
                    socket.close();
                } catch (IOException ignored) {
                    // Closing is best effort.
                }
                throw fault;
            }
        });
    }

    /** Serves one accepted connection, or refuses it; the accepting thread's. */
    void serve(Socket socket) throws IOException {
        // Before room is made for it: a connection that is refused anyway must not
        // have that of a sender closed for it.
        if (!gate.admits(socket, "control port")) return;
        if (!makeRoom()) {
            socket.close();
            return;
        }
        ControlConnection connection = new ControlConnection(this, socket);
        connections.add(connection);
        try {
            // The sender already counted among the connected, before its thread runs.
            tellOfSender();
            connection.start();
        } catch (Throwable fault) {
            // Without its thread nothing would ever release it.
            connection.close();
            throw fault;
        }
        // close() may have gone through the connections between the accept and the
        // add: this one would then stay open, with its thread, until it had been
        // idle for long enough. Started first, so that its own thread releases it.
        if (closed) connection.close();
    }

    /** Tells the host that a sender connected; what the host throws stops no accepting. */
    private void tellOfSender() {
        try {
            config.senderConnected.run();
        } catch (RuntimeException failure) {
            config.log.warn("The host failed when told that a sender connected", failure);
        }
    }

    void forget(ControlConnection connection) {
        connections.remove(connection);
    }

    /** How many control connections are open. */
    int connections() { return connections.size(); }

    /**
     * Sees to it that one more connection may be open; false when it may not. With
     * {@link #MAX_CONNECTIONS} open, the one that goes is the one that asked nothing for the
     * longest among those that hold nothing: a sender that left without a word, or one
     * that connects and says nothing, goes before a sender that asks. A connection that
     * holds a session, serves as a channel or put on screen what is there is never closed
     * for another; should every one hold something, it is the newcomer that is refused.
     */
    private boolean makeRoom() {
        if (connections.size() < MAX_CONNECTIONS) return true;
        ControlConnection quietest = null;
        for (ControlConnection connection : connections) {
            if (connection.holdsSomething()) continue;
            if (quietest == null || connection.quietSinceNs() - quietest.quietSinceNs() < 0) {
                quietest = connection;
            }
        }
        // Not one line for each: whoever opens connections without end must not fill the
        // log as well.
        long count = ++crowdedOut;
        if ((count & (count - 1)) == 0) {
            config.log.info("Too many control connections (" + MAX_CONNECTIONS + "): "
                    + (quietest == null ? "a new one is refused"
                            : "the one that asked nothing for the longest is closed")
                    + " (" + count + " so far)");
        }
        if (quietest == null) return false;
        quietest.close();
        return true;
    }

    /**
     * Gives the sink to {@code session}. The session that held it is closed first, and it
     * still holds the sink while it closes: the sink hears that the old session is over
     * before anything of the new one.
     */
    void activate(MirrorSession session) {
        synchronized (takeover) {
            MirrorSession previous;
            synchronized (this) {
                previous = active;
            }
            if (previous != null && previous != session) {
                config.log.info("A new sender takes over the screen");
                previous.close();
            }
            // Before the session is told to its sink: a session brings sound, and a video
            // that plays has its own. A photo stays: this session has not asked for the
            // screen, and may never, as one that only plays music.
            if (playback != null) playback.yieldSound();
            synchronized (this) {
                active = session;
                activeShowsScreen = false;
                activePlaysSound = false;
                cover = null;
            }
        }
    }

    /**
     * {@code session} sets up its audio stream: from here on it plays sound, and a video,
     * which is heard, cannot live beside it. Called without the lock of the session, as
     * {@link #claimScreen} is.
     */
    void claimSound(MirrorSession session) {
        synchronized (takeover) {
            synchronized (this) {
                if (active != session) return;
                activePlaysSound = true;
            }
            if (playback != null) playback.yieldSound();
        }
    }

    /**
     * {@code session} sets up its screen stream, and so asks for the screen: the video or
     * the photo that has it ends first. Called without the lock of the session, which
     * whoever holds the takeover may be waiting for to close that session.
     */
    void claimScreen(MirrorSession session) {
        synchronized (takeover) {
            synchronized (this) {
                // Closed meanwhile: its stream will be refused, and the screen is not its own.
                if (active != session) return;
                activeShowsScreen = true;
            }
            if (playback != null) playback.yieldScreen();
        }
    }

    /**
     * Runs {@code show}, which puts a video or a photo on screen, once the session it
     * cannot live with is out of its way and its sink has heard so. A video, which is
     * heard ({@code withSound}), cannot live with a session that shows the screen or plays
     * sound; a photo only with one that shows the screen, and it leaves alone the one that
     * only plays sound. A session that set up no stream uses neither and is left alone by
     * both: Safari opens one, and keeps it, before it hands a video over on other
     * connections. No session can open or set up a stream meanwhile: it would wait here,
     * then take the screen back in its turn.
     *
     * <p>A session of another sender is closed. The session of the sender that asks
     * ({@code device} names it, as {@link SenderDevice} reads it; null when the request
     * named none) is not: an iPhone ends everything when the receiver closes its session
     * for the video it hands over, whether that session mirrors its screen or plays music
     * before the sender switches to a clip.
     * The session stays open under what covers it, if the host knows how to keep it there
     * ({@link MediaSink#onSessionCovered}), and has the screen and the sound back when that
     * is over: {@code show} is given what to say so with ({@link #giveScreenBack}), or null
     * when it covers no session.
     */
    void takeScreenForPlayback(boolean withSound, String device, Consumer<Object> show) {
        takeScreenForPlayback(withSound, device, () -> true, show);
    }

    /** A queued replacement may become stale before it gets the screen takeover. */
    void takeScreenForPlayback(boolean withSound, String device,
            java.util.function.BooleanSupplier wanted, Consumer<Object> show) {
        synchronized (takeover) {
            if (!wanted.getAsBoolean()) return;
            MirrorSession inTheWay;
            Object covering;
            synchronized (this) {
                inTheWay = activeShowsScreen || (withSound && activePlaysSound) ? active : null;
                covering = cover;
            }
            Object taken = null;
            if (inTheWay != null) {
                if (inTheWay.isOf(device)) taken = cover(inTheWay, withSound);
                if (taken == null) {
                    config.log.info("A media request takes the screen from mirroring");
                    inTheWay.close();
                }
            }
            show.accept(taken);
            // What covered the session is replaced by something the session lives beside:
            // a photo, after a video over a session that only plays sound.
            if (inTheWay == null) giveScreenBack(covering);
        }
    }

    /**
     * Puts {@code session} under what its sender hands over; returns what stands for that
     * cover, or null when the session is not kept: its host does not know how, or it
     * closed by itself meanwhile. Called with the takeover held.
     */
    private Object cover(MirrorSession session, boolean withSound) {
        long number = ++covers;
        if (!sink.onSessionCovered(session.info(), withSound, number)) return null;
        Object taken = new Object();
        synchronized (this) {
            if (active != session) return null;
            cover = taken;
            coverNumber = number;
        }
        config.log.info("The session stays open under the " + (withSound ? "video" : "photo")
                + " its own sender hands over");
        return taken;
    }

    /**
     * What took the screen with {@code taken} is over: the session it covered, if it is
     * still there and nothing else covers it since, has the screen and the sound back.
     * Called from the thread that ended the video or the photo, which may be one of the
     * host: it takes no lock but that of the receiver, and not while the sink is told. The
     * session may be covered again meanwhile, by a video played again or another one, and
     * its sink hear of that first: the number of the cover that ended tells it this end is
     * not the one of what covers the session now.
     */
    void giveScreenBack(Object taken) {
        if (taken == null) return;
        MirrorSession under;
        long number;
        synchronized (this) {
            if (cover != taken) return;
            cover = null;
            number = coverNumber;
            under = active;
        }
        config.log.info("The screen returns to the session");
        sink.onSessionUncovered(under.info(), number);
    }

    /**
     * The volume the sender that says it is {@code device} last set on the session it has
     * open, in decibels; null when it has none open, set none on it, or one of the two
     * names no device ({@link SenderDevice}). A sender sets its volume once, and does not
     * say it again for each video it hands over.
     */
    Double sessionVolume(String device) {
        MirrorSession session;
        synchronized (this) {
            session = active;
        }
        return session == null ? null : session.volumeFor(device);
    }

    /** Only the session kept under this particular video may give it a description. */
    synchronized MirrorSession coveredSession(Object taken) {
        return taken != null && cover == taken ? active : null;
    }

    /** Orders the musical delivery of a DMAP with any video that claims it. */
    void sessionTrack(MirrorSession session, TrackInfoReader.Reading reading) {
        if (playback == null) {
            session.tellMusicTrack(reading, false);
            return;
        }
        synchronized (takeover) {
            if (!playback.sessionTrack(session.videoMetadataSource(), reading)) {
                session.tellMusicTrack(reading, true);
            }
        }
    }

    /** Returns true when {@code session} held the sink, which it then no longer does. */
    synchronized boolean release(MirrorSession session) {
        if (active != session) return false;
        active = null;
        activeShowsScreen = false;
        activePlaysSound = false;
        cover = null;
        return true;
    }

    /**
     * Ends the session that holds the sink, if any: for a host whose screen went away. The
     * sender sees its connection close, as when the receiver is switched off.
     */
    public void closeActiveSession() {
        MirrorSession current;
        synchronized (this) {
            current = active;
        }
        if (current != null) current.close();
    }

    /** Ends only the captured session, if it still holds the sink; null ends none. */
    public void closeSession(SessionInfo expected) {
        MirrorSession current;
        synchronized (this) {
            current = active != null && active.info() == expected ? active : null;
        }
        if (current != null) current.close();
    }

    /**
     * A delayed stop belongs to the session seen by its caller. Check under the takeover
     * lock before stopping media or closing an idle session. Null requires no session.
     */
    public void stopPlayback(SessionInfo expected) { stopPlayback(expected, null); }

    /** Ends a retained clip's sender too, even when its last player has already ended. */
    public void stopPlayback(SessionInfo expected, String keptDevice) {
        synchronized (takeover) {
            synchronized (this) {
                if (active == null ? expected != null : active.info() != expected) return;
            }
            stopPlaybackFor(keptDevice);
        }
    }

    /**
     * Ends the video or the photo on screen, if any: for a host whose viewer dismissed it.
     * Its sender is told that it stopped.
     *
     * <p>A video ends with the session its sender opened for it alone: one of the same
     * device that set up no stream, of screen or sound. That session carries nothing any
     * more, and a phone stays on a receiver that keeps it open, and sends there what it
     * plays next (the sound of a video of its gallery, 18 November 2026): it sees the
     * receiver go, as when it is switched off. A session that set up a stream, even one
     * closed since, stays: it has the screen back. A video that ends by itself or that its
     * sender stops does not come here, and its session stays for the next one.
     */
    public void stopPlayback() { stopPlaybackFor(null); }

    private void stopPlaybackFor(String keptDevice) {
        if (playback == null) return;
        // The locks in the order of takeScreenForPlayback: the takeover, then the playback.
        synchronized (takeover) {
            String device = playback.stopByHost(keptDevice);
            MirrorSession idle;
            synchronized (this) {
                idle = active != null && !activeShowsScreen
                        && (keptDevice != null || !activePlaysSound) ? active : null;
            }
            if (idle == null || device == null || !idle.isOf(device)) return;
            if (keptDevice != null) config.log.info("The viewer ended the retained clip:"
                    + " its sender session ends as well");
            else config.log.info("The session carried nothing but the video its viewer left:"
                    + " it ends as well");
            idle.close();
        }
    }

    /**
     * Lets go of the photos senders gave ahead of showing them: for a host whose system
     * runs short of memory. Nothing that is shown or played is touched, and no session
     * ends: a sender that asks for a photo that is gone is told so, and sends it again,
     * which costs the next swipe the time of that sending. May be called from any thread,
     * and does not wait.
     *
     * @return how many bytes were let go
     */
    public long forgetPhotosKeptAhead() {
        return playback == null ? 0 : playback.forgetCachedPhotos();
    }

    @Override public void close() {
        closed = true;
        synchronized (this) {
            if (listener != null) {
                try {
                    listener.close();
                } catch (IOException ignored) {
                    // Closing is best effort.
                }
            }
        }
        for (ControlConnection connection : connections) connection.close();
        if (codePairing != null) codePairing.close();
        if (playback != null) playback.close();
    }
}
