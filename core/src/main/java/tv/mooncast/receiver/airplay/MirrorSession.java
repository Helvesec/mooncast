package tv.mooncast.receiver.airplay;

import java.io.Closeable;
import java.io.IOException;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.StandardSocketOptions;
import java.nio.channels.ServerSocketChannel;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.crypto.Cipher;
import tv.mooncast.receiver.media.AvcSpsDimensions;
import tv.mooncast.receiver.net.ServingThreads;
import tv.mooncast.receiver.protocol.AvcDecoderConfig;
import tv.mooncast.receiver.protocol.AvcParseException;
import tv.mooncast.receiver.protocol.AvccAccessUnit;

/**
 * One sender's session: its event channel, its clock, and the screen and audio streams it sets
 * up. The session owns the {@link MediaSink} from the moment it opens until it closes.
 */
final class MirrorSession implements Closeable, VideoStreamReceiver.Listener,
        AudioStreamReceiver.Listener {
    static final long STREAM_SCREEN = 110;
    static final long STREAM_AUDIO = 96;
    /** The rate of the sound a sender plays as music, for a progress told before a stream. */
    private static final int DEFAULT_SAMPLE_RATE = 44_100;
    /** The idle limit is checked at least this often, and four times per limit. */
    private static final long MAX_WATCH_PERIOD_MS = 2_000;

    private final AirPlayReceiver receiver;
    private final ReceiverConfig config;
    private final MediaSink sink;
    private final ReceiverLog log;
    /** Address the sender's connections arrive from. */
    private final InetAddress transportPeer;
    /** Address datagrams for the sender are sent to; differs behind a relay. */
    private final InetAddress senderAddress;
    private final StreamKeys keys;
    private final byte[] audioVector;
    private final Runnable onClosed;
    /** The device its sender says it is, or null when it said none: see {@link SenderDevice}. */
    private final String senderDevice;
    private final SenderClock clock = new SenderClock();
    /** The lead its sound shows, kept from one stream to the next. */
    private final SoundLead soundLead = new SoundLead();
    private final SessionInfo info;
    private final Runnable activity = () -> lastActivityNs = System.nanoTime();
    /** Where a fault of this session is told. */
    private final ServingThreads.Journal faults;
    /** Makes the threads of the session: one that fails closes the session, and it alone. */
    private final ServingThreads threads;
    /**
     * The steps of the end of the session, in their order, made with the session. Its end
     * then makes nothing by itself: it is taken to its end by a thread that found no
     * memory left for the smallest object, and nothing closes a session a second time.
     */
    private final Runnable[] endSteps;
    /**
     * What the journal names the end of a session by. The text of a literal is made the
     * first time it is read: read here, it is made with the first session and not by a
     * thread that failed for want of memory.
     */
    private final String closing = "Session close";

    private EventChannel events;
    private final SessionCommands commands;
    private TimingClient timing;
    private VideoStreamReceiver video;
    private AudioStreamReceiver audio;
    private volatile VideoMetadataSource metadataSource;
    private TrackInfo musicTrack;
    private Thread watchdog;
    private volatile AvcDecoderConfig videoConfig;
    private volatile long lastActivityNs = System.nanoTime();
    /** True from the stream's SETUP until the sink is told it closed, which happens once. */
    private final AtomicBoolean videoOpen = new AtomicBoolean();
    private boolean audioOpen;
    /** Samples per second of the last audio stream: what the positions of a track count. */
    private int audioSampleRate = DEFAULT_SAMPLE_RATE;
    /** Written under the lock of the session; a thread of it that failed reads it without. */
    private volatile boolean closed;
    /** True once the sink was told of this session; only then is it told of its end. */
    private boolean announced;
    private int rejectedFrames;
    private int unreadFrames;
    /** The volume its sender set last, in decibels; null before any. Read without a lock. */
    private volatile Double volume;

    /** {@code keys} is null for a sender that does not encrypt its streams. */
    MirrorSession(AirPlayReceiver receiver, InetAddress transportPeer, InetAddress senderAddress,
            StreamKeys keys, byte[] audioVector, String senderName, String senderModel,
            String senderDevice, Runnable onClosed) {
        this.receiver = receiver;
        this.config = receiver.config();
        this.sink = receiver.sink();
        this.log = config.log;
        this.transportPeer = transportPeer;
        this.senderAddress = senderAddress;
        this.keys = keys;
        this.audioVector = audioVector;
        this.onClosed = onClosed;
        this.senderDevice = senderDevice;
        this.info = new SessionInfo(senderName, senderModel, clock, senderDevice);
        this.commands = new SessionCommands();
        this.info.commands(commands);
        this.faults = log::warn;
        this.threads = new ServingThreads(faults, this::closeAfterAFault);
        this.endSteps = new Runnable[] {
            commands::close,
            this::stopVideo,
            this::tellVideoClosed,
            this::stopAudio,
            this::tellAudioClosed,
            () -> {
                if (timing != null) timing.close();
            },
            () -> {
                if (events != null) events.close();
            },
            () -> {
                if (watchdog != null && watchdog != Thread.currentThread()) watchdog.interrupt();
            },
            () -> {
                if (keys != null) keys.destroy();
            },
            // The last inside the lock: whoever waits to close this session, a new sender
            // taking the screen for one, goes on only once the sink has heard that this
            // one is over.
            () -> {
                if (receiver.release(this) && announced) sink.onSessionClosed(info);
            },
        };
    }

    void remoteHeaders(tv.mooncast.receiver.net.HttpRequest request) { commands.headers(request); }

    void musicRemote(DacpRemote remote) { commands.dacp(remote); }

    /** Opens the session channels and takes the screen. Returns the ports for the sender. */
    synchronized Map<String, Object> open(int senderTimingPort) throws IOException {
        // close() does nothing the second time: a session opened after it was closed would
        // keep the screen, its ports and its threads for ever.
        if (closed) throw new SessionClosedException();
        // Before the screen is taken: an offer that cannot be served must change nothing.
        InetSocketAddress senderTiming = senderTimingPort <= 0 ? null
                : new InetSocketAddress(senderAddress, senderTimingPort);
        // Before any port is bound: a host with fixed session ports has only one set, and the
        // session that holds the screen holds them until it is closed.
        receiver.activate(this);
        ServerSocket eventListener = listenOnAChannel(config.eventPort);
        try {
            EventCommands eventCommands = new EventCommands(receiver.info(), log);
            commands.events(eventCommands);
            events = new EventChannel(eventListener, receiver.gate(), threads, transportPeer,
                    eventCommands);
        } catch (Throwable failure) {
            closeQuietly(eventListener);
            throw failure;
        }
        events.start();
        DatagramSocket timingSocket = datagram(config.timingPort);
        if (senderTiming != null) {
            timing = new TimingClient(timingSocket, senderTiming, clock, activity, log,
                    threads);
            timing.start();
        }
        int timingPort = timingSocket.getLocalPort();
        if (timing == null) timingSocket.close();
        sink.onSessionOpened(info);
        announced = true;
        watchdog = threads.daemon("airplay-session", this::watch);
        watchdog.start();
        Map<String, Object> reply = new LinkedHashMap<>();
        reply.put("eventPort", (long) events.port());
        reply.put("timingPort", (long) timingPort);
        return reply;
    }

    /** Opens the stream described by one entry of a SETUP request and returns its reply entry. */
    Map<String, Object> setupStream(Map<?, ?> offer)
            throws IOException, GeneralSecurityException {
        // Only now does the session ask for the screen: one that plays sound alone never
        // does. Before the session lock, which a video or a photo taking the screen waits for.
        long type = number(offer, "type", -1);
        if (type == STREAM_SCREEN) receiver.claimScreen(this);
        // Likewise for the sound: a session with no stream at all is one a video lives with.
        if (type == STREAM_AUDIO) receiver.claimSound(this);
        return openStream(offer);
    }

    private synchronized Map<String, Object> openStream(Map<?, ?> offer)
            throws IOException, GeneralSecurityException {
        // Nothing would ever close a stream opened now, and the sink belongs to someone else.
        if (closed) throw new SessionClosedException();
        Map<String, Object> reply = new LinkedHashMap<>();
        long type = number(offer, "type", -1);
        reply.put("type", type);
        if (type == STREAM_SCREEN) {
            Cipher cipher = keys == null ? null
                    : keys.videoCipher(number(offer, "streamConnectionID", 0));
            closeVideo();
            videoConfig = null;
            ServerSocket videoListener = listenOnAChannel(config.videoPort);
            try {
                video = new VideoStreamReceiver(videoListener, receiver.gate(),
                        transportPeer, cipher, this, activity, threads);
            } catch (Throwable failure) {
                closeQuietly(videoListener);
                throw failure;
            }
            videoOpen.set(true);
            sink.onVideoOpened();
            video.start();
            reply.put("dataPort", (long) video.port());
        } else if (type == STREAM_AUDIO) {
            AudioFormat format = AudioFormats.fromOffer(offer);
            if (format == null) {
                log.info("Audio stream in an unsupported format refused");
                return reply;
            }
            // Before any port is bound: an offer that cannot be served must leave none open.
            StreamKeys.AudioCipher cipher = keys == null ? null : keys.audioCipher(audioVector);
            long senderControlPort = number(offer, "controlPort", 0);
            InetSocketAddress senderControl = senderControlPort <= 0 ? null
                    : new InetSocketAddress(senderAddress, (int) senderControlPort);
            ArrivalTiming arrivals = new ArrivalTiming(format, clock, soundLead,
                    SoundLead.offered(number(offer, "latencyMin", -1),
                            number(offer, "latencyMax", -1), format.sampleRate),
                    videoOpen::get, log);
            VideoMetadataSource source = new VideoMetadataSource();
            closeAudio();
            DatagramSocket dataSocket = datagram(config.audioDataPort);
            DatagramSocket controlSocket;
            try {
                controlSocket = datagram(config.audioControlPort);
            } catch (IOException failure) {
                dataSocket.close();
                throw failure;
            }
            audio = new AudioStreamReceiver(dataSocket, controlSocket, format, cipher,
                    transportPeer, senderControl, clock, arrivals, this, activity, log, threads,
                    System::nanoTime);
            metadataSource = source;
            audioOpen = true;
            if (format.sampleRate > 0) audioSampleRate = format.sampleRate;
            sink.onAudioFormat(format);
            audio.start();
            reply.put("dataPort", (long) audio.dataPort());
            reply.put("controlPort", (long) audio.controlPort());
            log.info("Audio stream: " + format);
        } else {
            log.info("Stream type " + type + " is not served");
        }
        return reply;
    }

    /** Closes the streams of the given types; an empty list closes nothing. */
    synchronized void teardownStreams(List<Long> types) {
        if (types.contains(STREAM_SCREEN)) closeVideo();
        if (types.contains(STREAM_AUDIO)) closeAudio();
    }

    /** {@code point} is where the sender says the sound that follows begins, or null. */
    synchronized void flushAudio(FlushPoint point) {
        if (audio != null) audio.flush(point);
    }

    void setVolume(double decibels) {
        // Kept first: a video that starts at this instant reads it, one that plays is told below.
        volume = decibels;
        sink.onVolume(decibels);
        // The video this same sender handed over, if one plays, follows as well.
        MediaPlayback playback = receiver.playback();
        if (playback != null && !closed) playback.sessionVolume(senderDevice, decibels);
    }

    /**
     * What the sender says of its track goes to the sink while the session holds it, and
     * nowhere afterwards: the sink then belongs to another session, whose track it is not.
     */
    void tellTrackInfo(TrackInfoReader.Reading reading) {
        receiver.sessionTrack(this, reading);
    }

    synchronized void tellMusicTrack(TrackInfoReader.Reading reading, boolean canHandOff) {
        if (!announced || closed) return;
        VideoMetadataSource source = canHandOff ? videoMetadataSource() : null;
        if (source != null) source.rememberForMusic(reading, System.nanoTime(), musicTrack);
        showMusicTrack(reading.track);
    }

    synchronized TrackInfo takeVideoHeading(VideoMetadataSource source, int replacedVideo) {
        if (source != videoMetadataSource()) return null;
        VideoMetadataSource.Heading heading = source.takeHeading(System.nanoTime(), replacedVideo);
        if (heading == null) return null;
        TrackInfo previous = heading.previousMusic();
        if (previous != null && !previous.equals(musicTrack)) showMusicTrack(previous);
        return heading.description();
    }

    private void showMusicTrack(TrackInfo track) {
        musicTrack = track;
        sink.onTrackInfo(track);
    }

    /** {@code image} is null when the sender says the track has no cover. */
    synchronized void tellTrackArtwork(byte[] image) {
        if (announced && !closed) sink.onTrackArtwork(image);
    }

    synchronized void tellTrackPlaybackState(TrackPlaybackState state) {
        if (announced && !closed) sink.onTrackPlaybackState(state);
    }

    /** The three positions are those of the audio stream, in samples. */
    synchronized void tellTrackProgress(long start, long current, long end) {
        tellTrackProgress(start, current, end, -1);
    }

    synchronized void tellTrackProgress(long start, long current, long end, long timestamp) {
        if (!announced || closed) return;
        TrackProgress progress = TrackProgress.fromStreamPositions(start, current, end,
                audioSampleRate, System.nanoTime(), timestamp);
        long past = TrackProgress.pastTheEndMs(start, current, end, audioSampleRate);
        if (past > 0) {
            log.info(String.format(Locale.ROOT, "The sender says its track is %.1f s past its"
                    + " end (%.1f s of %.1f s): not shown", past / 1000.0,
                    progress.positionMs / 1000.0, (progress.positionMs - past) / 1000.0));
        }
        sink.onTrackProgress(progress);
    }

    @Override public void onVideoConfiguration(byte[] record) {
        try {
            AvcDecoderConfig parsed = AvcDecoderConfig.parse(record);
            AvcSpsDimensions size = AvcSpsDimensions.parseCsd(parsed.spsCsd(), parsed.spsCount());
            videoConfig = parsed;
            log.info("Screen format: " + size.width + "x" + size.height);
            sink.onVideoFormat(new VideoFormat(parsed.spsCsd(), parsed.ppsCsd(), size.width,
                    size.height));
        } catch (AvcParseException | IllegalArgumentException malformed) {
            // A codec configuration carries no picture and no secret: its first bytes say
            // which codec and layout the sender chose, which is what is needed to serve it.
            log.warn("Screen format not understood (" + record.length + " bytes: "
                    + hex(record, 96) + ")", malformed);
            videoConfig = null;
            unreadFrames = 0;
        }
    }

    private static String hex(byte[] bytes, int limit) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < Math.min(bytes.length, limit); i++) {
            text.append(String.format("%02x", bytes[i]));
        }
        return bytes.length > limit ? text + "..." : text.toString();
    }

    @Override public void onVideoPayload(byte[] accessUnit, long senderTimeNs,
            long arrivalNanoTime) throws InterruptedException {
        AvcDecoderConfig current = videoConfig;
        if (current == null) {
            if (unreadFrames++ < 3) {
                log.info("Screen frame without a format understood (" + accessUnit.length
                        + " bytes, starts " + hex(accessUnit, 12) + ")");
            }
            return;
        }
        AvccAccessUnit.Result unit;
        try {
            unit = AvccAccessUnit.convert(accessUnit, current);
        } catch (AvcParseException malformed) {
            if (rejectedFrames++ < 5) log.warn("Screen frame not understood", malformed);
            return;
        }
        if (!unit.hasPictureData) return;
        clock.onArrival(senderTimeNs, arrivalNanoTime);
        sink.onVideoFrame(new VideoFrame(unit.annexB(), unit.hasIdr, senderTimeNs,
                arrivalNanoTime));
    }

    @Override public void onVideoEnded(IOException failure) {
        if (failure != null) log.warn("Screen stream broke", failure);
        // Without the session lock: closeVideo() holds it while it waits for this thread.
        if (!videoOpen.compareAndSet(true, false)) return;
        log.info("Screen stream ended");
        sink.onVideoClosed();
    }

    @Override public void onVideoConnectionRefused() {
        log.info("Screen stream: a connection refused, not from an address of the sender");
    }

    @Override public void onAudioFrame(AudioFrame frame) {
        sink.onAudioFrame(frame);
    }

    @Override public void onAudioFlush() {
        sink.onAudioFlush();
    }

    private void watch() {
        long limitNs = config.idleLimitMs * 1_000_000L;
        long periodMs = Math.max(1, Math.min(MAX_WATCH_PERIOD_MS, config.idleLimitMs / 4));
        try {
            while (true) {
                Thread.sleep(periodMs);
                synchronized (this) {
                    if (closed) return;
                }
                if (System.nanoTime() - lastActivityNs > limitNs) {
                    log.info("Session closed: nothing received from the sender for "
                            + config.idleLimitMs + " ms");
                    close();
                    return;
                }
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    /** Called for every request on the control connection of this session. */
    void touch() { activity.run(); }

    SessionInfo info() { return info; }

    /** True when {@code device} is the one the sender of this session said it is. */
    boolean isOf(String device) { return SenderDevice.same(senderDevice, device); }

    /** Only the current sound-only stream can supply metadata to a handed-over video. */
    VideoMetadataSource videoMetadataSource() {
        return closed || videoOpen.get() ? null : metadataSource;
    }

    /**
     * The volume the sender of this session set on it, when that sender says it is
     * {@code device} and the session is still open; null otherwise, and before any volume.
     */
    Double volumeFor(String device) {
        return !closed && isOf(device) ? volume : null;
    }

    private void closeVideo() {
        stopVideo();
        tellVideoClosed();
    }

    private void stopVideo() {
        if (video != null) {
            video.close();
            video = null;
        }
    }

    /**
     * A step of its own at the end of the session, as {@link #tellAudioClosed} is: taken
     * though the stream could not be stopped, which happens when no memory is left to
     * close a socket with. A thread of the stream that outlives the session then finds
     * the stream told as closed, and tells the sink nothing: the sink is another's.
     */
    private void tellVideoClosed() {
        if (videoOpen.compareAndSet(true, false)) sink.onVideoClosed();
    }

    private void closeAudio() {
        stopAudio();
        tellAudioClosed();
    }

    private void stopAudio() {
        if (audio != null) {
            metadataSource.open = false;
            audio.close();
            log.info("Audio stream closed: " + audio.statistics());
            audio = null;
        }
    }

    private void tellAudioClosed() {
        if (audioOpen) {
            audioOpen = false;
            sink.onAudioClosed();
        }
    }

    /**
     * Ends the session, to the end: each step is taken whatever became of those before it.
     * A sink that fails where it is told that a stream closed must not keep the ports of
     * the session bound and the screen taken, when nothing closes a session twice.
     */
    @Override public void close() {
        synchronized (this) {
            if (closed) return;
            closed = true;
            // Said at once: the sink hears of the end only once the streams are closed.
            info.end();
            for (Runnable step : endSteps) ending(step);
        }
        ending(onClosed);
    }

    /**
     * What a thread of the session that failed does: it closes the session, unless the
     * session is being closed already. Whoever closes it holds its lock and may be waiting
     * there for that very thread to end.
     */
    private void closeAfterAFault() {
        if (!closed) close();
    }

    /** One step of the end of the session: its fault is told, and kept from the next steps. */
    private void ending(Runnable step) {
        ServingThreads.step(faults, closing, step);
    }

    /**
     * A listener a thread of the session waits on, the event channel's for as long as the
     * session lasts and the screen stream's until its connection comes: the socket of a
     * channel. The session may close it from a thread that found no memory left, and the
     * listener of a plain socket takes memory to close on OpenJDK 17, which reads the linger
     * interval of every socket it closes: that close then stops halfway, the port stays bound
     * and the waiting thread is never woken. The listener of a blocking channel closes
     * without reading or making anything; it wakes the waiting thread, which gives the port
     * back as it leaves.
     */
    private ServerSocket listenOnAChannel(int port) throws IOException {
        ServerSocketChannel channel = ServerSocketChannel.open();
        try {
            channel.setOption(StandardSocketOptions.SO_REUSEADDR, true);
            channel.bind(new InetSocketAddress(config.bindAddress, port), 2);
            return channel.socket();
        } catch (Throwable failure) {
            // Nothing else would close it, and its port would stay bound.
            channel.close();
            throw failure;
        }
    }

    private static void closeQuietly(ServerSocket listener) {
        try {
            listener.close();
        } catch (IOException ignored) {
            // Closing is best effort.
        }
    }

    /**
     * A socket of the session's datagrams: its clock's, or its sound's. Only a fixed port is
     * bound with SO_REUSEADDR. On Linux, a bind to port 0 with it may be given a port that
     * another socket with it holds at the same address, and every datagram to that port then
     * goes to the socket bound last: the control socket of the sound, bound after the data
     * socket, would take the frames and drop them, and the session would get no sound.
     */
    private DatagramSocket datagram(int port) throws IOException {
        DatagramSocket socket = new DatagramSocket(null);
        try {
            if (port != 0) socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(config.bindAddress, port));
        } catch (IOException failure) {
            socket.close();
            throw failure;
        }
        return socket;
    }

    static long number(Map<?, ?> values, String key, long fallback) {
        Object value = values.get(key);
        return value instanceof Number ? ((Number) value).longValue() : fallback;
    }

    static List<Long> streamTypes(Object streams) {
        List<Long> types = new ArrayList<>();
        if (streams instanceof List<?>) {
            for (Object stream : (List<?>) streams) {
                if (stream instanceof Map<?, ?>) {
                    types.add(number((Map<?, ?>) stream, "type", -1));
                }
            }
        }
        return types;
    }
}
