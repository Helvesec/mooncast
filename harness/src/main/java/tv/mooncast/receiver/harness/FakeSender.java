package tv.mooncast.receiver.harness;

import java.io.Closeable;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.BplistException;

/**
 * A sender for trying the receiver without a phone: it speaks the control protocol and the
 * media streams exactly as the receiver core reads them, in clear (it wraps no media key, so
 * the receiver expects no encryption).
 *
 * <p>Each step of a session is one method, in the order a sender takes them: {@link #connect},
 * {@link #info}, {@link #pair}, {@link #setupSession}, {@link #setupScreen} and
 * {@link #setupAudio}, {@link #record}, then {@link #startScreen} and {@link #startAudio};
 * {@link #teardownStreams} and {@link #teardownSession} end it. A test leaves steps out or
 * stops between two to play a sender that misbehaves. {@link #playback} is the other thing a
 * sender does: have the receiver play a video or show a photo by itself.
 *
 * <p>The streams send a clip in a loop and a tone when they are started. A caller that has
 * its own pictures and sound, those of a recorded session, starts neither and hands them
 * over one by one instead: see {@link ScreenSender#sendPicture} and
 * {@link AudioSender#sendFrame}.
 */
public final class FakeSender implements Closeable {
    private static final String PLIST = "application/x-apple-binary-plist";
    private static final String OCTETS = "application/octet-stream";
    private static final long STREAM_SCREEN = 110;
    private static final long STREAM_AUDIO = 96;

    /** How a sender behaves; every setting has a well-behaved default. */
    public static final class Options {
        String name = "Fake Sender";
        String model = "FakeSender1,1";
        boolean pairSetup = true;
        long clockStartNs = 1_000_000_000_000L;
        double clockDriftPpm;
        TimingLayout timing = TimingLayout.COMPACT;
        long feedbackPeriodMs = 2_000;
        int screenSendBufferBytes;
        int audioFirstSequence;
        long audioFirstTimestamp;
        long audioLatencyMs = 250;
        AudioLoss audioLoss = AudioLoss.NONE;
        SenderAudioFormat audioFormat = SenderAudioFormat.PCM;
        int audioSampleRate = AudioTone.SAMPLE_RATE;
        int audioBurstFrames = 1;
        long audioFirstSyncFrame;
        long screenLeadMs;
        ArrivalDelay screenHold = ArrivalDelay.NONE;
        ArrivalDelay audioHold = ArrivalDelay.NONE;
        long announcedTimingPort;
        byte[] identitySeed;
        String device;

        public Options name(String value) { name = value; return this; }

        /**
         * The device this sender says it is, six bytes written {@code 02:00:00:00:00:01}:
         * the {@code deviceID} of the SETUP that opens its session, and, written as a
         * number, the {@code X-Apple-Device-ID} of each of its media requests, as an
         * iPhone says both. Without it the sender names no device, in either place.
         */
        public Options device(String value) { device = value; return this; }
        public Options model(String value) { model = value; return this; }

        /** False starts with pair-verify, as a sender that already knows the receiver does. */
        public Options pairSetup(boolean value) { pairSetup = value; return this; }

        /**
         * The 32 private bytes of the key the sender is known by: a sender that comes back
         * as itself. Without them every sender is a new one.
         */
        public Options identity(byte[] seed) { identitySeed = seed.clone(); return this; }

        /** What the sender's clock reads when the sender is created, and how fast it runs. */
        public Options clock(long startNs, double driftPpm) {
            clockStartNs = startNs;
            clockDriftPpm = driftPpm;
            return this;
        }

        public Options timing(TimingLayout value) { timing = value; return this; }

        /** Period of the {@code POST /feedback} sent while streaming; zero sends none. */
        public Options feedbackPeriodMs(long value) { feedbackPeriodMs = value; return this; }

        /** Send buffer of the screen connection; small values make back-pressure show early. */
        public Options screenSendBufferBytes(int value) { screenSendBufferBytes = value; return this; }

        /** RTP sequence number and timestamp of the first audio frame. */
        public Options audioStart(int firstSequence, long firstTimestamp) {
            audioFirstSequence = firstSequence;
            audioFirstTimestamp = firstTimestamp;
            return this;
        }

        public Options audioLatencyMs(long value) { audioLatencyMs = value; return this; }
        public Options audioLoss(AudioLoss value) { audioLoss = value; return this; }
        public Options audioWithoutSync() { audioFirstSyncFrame = Long.MAX_VALUE; return this; }

        /** Sends the sound as Apple Lossless frames, as a Mac does for a sound-only session. */
        public Options audioAlac(boolean value) {
            audioFormat = value ? SenderAudioFormat.ALAC : SenderAudioFormat.PCM;
            return this;
        }

        /**
         * Announces the sound in this encoding. One the sender cannot make itself, AAC-LC
         * or AAC-ELD, is for frames handed over one by one: see {@link AudioSender#sendFrame}.
         */
        public Options audioFormat(SenderAudioFormat value) { audioFormat = value; return this; }

        /**
         * Announces the sound at this many samples a second, 44100 (the default, which every
         * real sender seen so far uses) or 48000, and paces the tone accordingly.
         */
        public Options audioSampleRate(int value) {
            if (!SenderAudioFormat.announces(value)) {
                throw new IllegalArgumentException("The sender announces sound at 44100 or "
                        + "48000 Hz, not at " + value);
            }
            audioSampleRate = value;
            return this;
        }

        /**
         * Sends the sound in bursts of this many frames, and the first synchronisation packet
         * only with the frame of this index: a Mac that plays its music sends that way.
         */
        public Options audioBursts(int burstFrames, long firstSyncFrame) {
            audioBurstFrames = burstFrames;
            audioFirstSyncFrame = firstSyncFrame;
            return this;
        }

        /**
         * Stamps pictures this far ahead of the instant they are sent; a Mac leaves 100 ms.
         * Negative stamps them behind it: an iPhone that mirrors over Wi-Fi hands its
         * pictures over after the instant they are stamped with.
         */
        public Options screenLeadMs(long value) { screenLeadMs = value; return this; }

        /** Holds the pictures back on their way, their stamps unchanged. */
        public Options screenHold(ArrivalDelay value) { screenHold = value; return this; }

        /** Holds the audio frames back on their way; they stay due when they were. */
        public Options audioHold(ArrivalDelay value) { audioHold = value; return this; }

        /**
         * Announces this timing port in the session's SETUP instead of the responder's own:
         * a sender that offers what no receiver can use, when the number is no port at all.
         */
        public Options announcedTimingPort(long value) { announcedTimingPort = value; return this; }
    }

    private final String host;
    private final int port;
    private final Options options;
    private final FakeClock clock;
    private final SecureRandom random = new SecureRandom();
    private final SenderPairing pairing;
    private final SenderPinPairing codePairing = new SenderPinPairing(random);
    private final String sessionTarget;
    private RtspClient control;
    private InetAddress receiver;
    private InetAddress local;
    private byte[] receiverPublicKey;
    private TimingResponder timing;
    private Socket events;
    private ScreenSender screen;
    private AudioSender audio;
    private Thread feedback;
    private PlaybackSender playback;
    private volatile boolean closed;
    private volatile boolean sessionLost;

    public FakeSender(String host, int port, Options options) {
        this.host = host;
        this.port = port;
        this.options = options;
        this.pairing = new SenderPairing(random, options.identitySeed);
        this.clock = new FakeClock(options.clockStartNs, options.clockDriftPpm);
        this.sessionTarget = "rtsp://" + host + "/" + Long.toUnsignedString(random.nextLong());
    }

    public FakeClock clock() { return clock; }

    /** The screen stream, once {@link #setupScreen} has opened it. */
    public ScreenSender screen() { return screen; }

    /** The audio stream, once {@link #setupAudio} has opened it. */
    public AudioSender audio() { return audio; }

    /**
     * True once the receiver was seen to have dropped the session: a periodic feedback found
     * the control connection closed. A sender then stops; its streams have nobody to go to.
     */
    public boolean sessionLost() { return sessionLost; }

    /** Timing requests of the receiver answered so far. */
    public int timingAnswers() { return timing == null ? 0 : timing.answers(); }

    /**
     * The side of this sender that hands over a video address or a photo instead of
     * mirroring. It opens connections of its own on first use, and none of the mirroring
     * steps is needed before it.
     */
    public synchronized PlaybackSender playback() {
        if (playback == null) {
            playback = new PlaybackSender(host, port, options.device, options.identitySeed);
        }
        return playback;
    }

    /** Opens the control connection. */
    public void connect() throws IOException {
        Socket socket = new Socket(host, port);
        socket.setTcpNoDelay(true);
        receiver = socket.getInetAddress();
        local = socket.getLocalAddress();
        control = new RtspClient(socket, "MoonCast-FakeSender/1.0");
    }

    /** Fetches what the receiver says about itself, and remembers its public key. */
    public Map<String, Object> info() throws IOException {
        Map<String, Object> info = dictionary(control().request("GET", "/info", null, null));
        Object key = info.get("pk");
        if (key instanceof byte[]) receiverPublicKey = (byte[]) key;
        return info;
    }

    /**
     * Pairs: pair-setup unless the options leave it out, then both halves of pair-verify. The
     * receiver must sign with the key it gave in pair-setup, or failing that in {@code /info}.
     */
    public void pair() throws IOException {
        if (options.pairSetup) {
            byte[] key = control().request("POST", "/pair-setup", OCTETS, pairing.publicKey())
                    .body();
            if (key.length != 32) {
                throw new SenderException(SenderException.Reason.MALFORMED_REPLY,
                        "pair-setup reply of " + key.length + " bytes");
            }
            receiverPublicKey = key;
        } else if (receiverPublicKey == null) {
            info();
        }
        if (receiverPublicKey == null) {
            throw new SenderException(SenderException.Reason.MALFORMED_REPLY,
                    "The receiver gave no public key to verify it by");
        }
        byte[] challenge = control().request("POST", "/pair-verify", OCTETS,
                pairing.beginVerify()).body();
        control().request("POST", "/pair-verify", OCTETS,
                pairing.completeVerify(challenge, receiverPublicKey));
    }

    /** Asks the receiver to show a pairing code on its screen. */
    public void requestCode() throws IOException {
        control().request("POST", "/pair-pin-start", null, null);
    }

    /**
     * Pairs by the code read on the receiver's screen: proves the code without sending it,
     * checks that the receiver knew it too, and hands over the key this sender is known by.
     * The receiver's key comes back the same way; {@link #pair} then needs no pair-setup.
     */
    public void enterCode(String code) throws IOException {
        byte[] challenge = control().request("POST", "/pair-setup-pin", PLIST,
                codePairing.begin()).body();
        byte[] proof = control().request("POST", "/pair-setup-pin", PLIST,
                codePairing.prove(challenge, code)).body();
        byte[] sealed = control().request("POST", "/pair-setup-pin", PLIST,
                codePairing.handOver(proof, pairing.publicKey())).body();
        byte[] key = codePairing.receiverKey(sealed);
        if (receiverPublicKey != null && !java.util.Arrays.equals(receiverPublicKey, key)) {
            throw new SenderException(SenderException.Reason.RECEIVER_NOT_AUTHENTIC,
                    "The key handed over after the code is not the one the receiver announces");
        }
        receiverPublicKey = key;
    }

    /** Opens the session: no media key is offered, so the streams travel in clear. */
    public void setupSession() throws IOException {
        Map<String, Object> offer = new LinkedHashMap<>();
        offer.put("name", options.name);
        offer.put("model", options.model);
        if (options.device != null) offer.put("deviceID", options.device);
        offer.put("timingProtocol", "NTP");
        if (options.timing != TimingLayout.ABSENT) {
            timing = new TimingResponder(local, clock, options.timing);
            timing.start();
            offer.put("timingPort", (long) timing.port());
        }
        if (options.announcedTimingPort != 0) offer.put("timingPort", options.announcedTimingPort);
        Map<String, Object> reply = dictionary(control().request("SETUP", sessionTarget, PLIST,
                encode(offer)));
        events = new Socket(receiver, port(reply, "eventPort"));
    }

    /** Opens the screen stream and connects to the port the receiver gives for it. */
    public void setupScreen() throws IOException {
        Map<String, Object> stream = new LinkedHashMap<>();
        stream.put("type", STREAM_SCREEN);
        stream.put("streamConnectionID", random.nextLong());
        Map<?, ?> reply = setupStream(stream);
        Socket socket = new Socket();
        if (options.screenSendBufferBytes > 0) {
            socket.setSendBufferSize(options.screenSendBufferBytes);
        }
        socket.setTcpNoDelay(true);
        socket.connect(new InetSocketAddress(receiver, port(reply, "dataPort")));
        screen = new ScreenSender(socket, clock, options.screenLeadMs * 1_000_000L,
                options.screenHold);
    }

    /**
     * Opens the audio stream: 16-bit stereo, as PCM at 44100 Hz or in the encoding and at
     * the rate the options name, with the frame length that goes with the encoding.
     */
    public void setupAudio() throws IOException {
        SenderAudioFormat format = options.audioFormat;
        int sampleRate = options.audioSampleRate;
        audio = new AudioSender(local, clock, sampleRate, options.audioFirstSequence,
                options.audioFirstTimestamp, options.audioLatencyMs * 1_000_000L,
                options.audioLoss, format == SenderAudioFormat.ALAC, options.audioBurstFrames,
                options.audioFirstSyncFrame, options.audioHold);
        Map<String, Object> stream = new LinkedHashMap<>();
        stream.put("type", STREAM_AUDIO);
        stream.put("ct", format.compression);
        stream.put("audioFormat", format.formatBit(sampleRate));
        stream.put("sr", (long) sampleRate);
        stream.put("spf", (long) format.samplesPerFrame);
        stream.put("latencyMin", 11_025L);
        stream.put("latencyMax", 11_025L + options.audioLatencyMs * sampleRate / 1_000L);
        stream.put("controlPort", (long) audio.controlPort());
        Map<?, ?> reply = setupStream(stream);
        audio.open(new InetSocketAddress(receiver, port(reply, "dataPort")),
                new InetSocketAddress(receiver, port(reply, "controlPort")));
    }

    /** Tells the receiver that streaming starts, and starts the periodic feedback. */
    public synchronized void record() throws IOException {
        control().request("RECORD", sessionTarget, null, null);
        if (options.feedbackPeriodMs > 0 && feedback == null) {
            feedback = new Thread(this::sendFeedback, "sender-feedback");
            feedback.setDaemon(true);
            feedback.start();
        }
    }

    /** One {@code POST /feedback}, the request a sender repeats to show it is still there. */
    public void feedback() throws IOException {
        control().request("POST", "/feedback", null, null);
    }

    /** Starts sending pictures; see {@link ScreenSender#start}. */
    public void startScreen(H264Clip clip, double framesPerSecond, long frameCount)
            throws SenderException {
        if (screen == null) throw wrongState("the screen stream is not set up");
        screen.start(clip, framesPerSecond, frameCount);
    }

    /** Starts sending {@code frameCount} audio frames of the tone at the pace of their samples. */
    public void startAudio(long frameCount) throws SenderException {
        if (audio == null) throw wrongState("the audio stream is not set up");
        if (!options.audioFormat.generated) {
            throw wrongState("the sender has no encoder for " + options.audioFormat);
        }
        audio.start(frameCount);
    }

    /** Sets the volume in decibels: -30 to 0, or -144 for mute. */
    public void setVolume(double decibels) throws IOException {
        control().request("SET_PARAMETER", sessionTarget, "text/parameters",
                String.format(Locale.ROOT, "volume: %.6f\r\n", decibels)
                        .getBytes(StandardCharsets.US_ASCII));
    }

    /** Reads the volume as a sender does when its session opens; what the receiver answers. */
    public String readVolume() throws IOException {
        byte[] asked = "volume\r\n".getBytes(StandardCharsets.US_ASCII);
        return new String(control().request("GET_PARAMETER", sessionTarget, "text/parameters",
                asked).body(), StandardCharsets.US_ASCII);
    }

    /**
     * Describes the track that plays, as a sender of music does when the track changes: a
     * {@code SET_PARAMETER} of type {@code application/x-dmap-tagged}, stamped with the
     * position of the stream it holds from. See {@link TrackDescription}.
     */
    public void setTrackInfo(String title, String artist, String album) throws IOException {
        control().request("SET_PARAMETER", sessionTarget, "application/x-dmap-tagged",
                TrackDescription.encode(title, artist, album), streamPosition());
    }

    /** Sends the cover of the track, a JPEG file, as a {@code SET_PARAMETER} of its type. */
    public void setArtwork(byte[] jpeg) throws IOException {
        control().request("SET_PARAMETER", sessionTarget, "image/jpeg", jpeg, streamPosition());
    }

    /**
     * Says where the track is: three positions of the audio stream, in samples, for its
     * beginning, the present and its end.
     */
    public void setProgress(long start, long current, long end, String... headers) throws IOException {
        control().request("SET_PARAMETER", sessionTarget, "text/parameters",
                String.format(Locale.ROOT, "progress: %d/%d/%d\r\n", start & 0xffffffffL,
                        current & 0xffffffffL, end & 0xffffffffL)
                        .getBytes(StandardCharsets.US_ASCII), headers);
    }

    /** One {@code SET_PARAMETER} with a body of any type: what a receiver does not expect. */
    public void setParameter(String contentType, byte[] body) throws IOException {
        control().request("SET_PARAMETER", sessionTarget, contentType, body);
    }

    /** The position of the audio stream now: of its next frame, or of its first before any. */
    public long audioPosition() {
        return audio == null ? options.audioFirstTimestamp & 0xffffffffL
                : audio.positionOfFrame(audio.framesSent()) & 0xffffffffL;
    }

    private String[] streamPosition() {
        return new String[] {"RTP-Info: rtptime=" + audioPosition()};
    }

    /**
     * Tells the receiver to discard the audio it has not played yet. Like an iPhone's, the
     * FLUSH names the next frame: what was sent before it is discarded even when it arrives
     * after the FLUSH.
     */
    public void flush() throws IOException {
        control().request("FLUSH", sessionTarget, null, null, audio == null ? new String[0]
                : new String[] {"RTP-Info: " + audio.nextFrameInfo()});
    }

    /**
     * Names the kind of sound that follows, as an iPhone does when its music starts and
     * when it pauses: a list of 64 bytes was measured there, the size of this one for
     * {@code default}.
     */
    public void audioMode(String mode) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("audioMode", mode);
        control().request("POST", "/audioMode", PLIST, encode(body));
    }

    /** One {@code POST /command} with this list for a body. */
    public void command(Map<String, Object> body) throws IOException {
        control().request("POST", "/command", PLIST, encode(body));
    }

    /** Stops both streams and closes them on the receiver; the session stays open. */
    public void teardownStreams() throws IOException {
        List<Object> streams = new ArrayList<>();
        if (screen != null) {
            screen.close();
            streams.add(streamOfType(STREAM_SCREEN));
        }
        if (audio != null) {
            audio.close();
            streams.add(streamOfType(STREAM_AUDIO));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("streams", streams);
        control().request("TEARDOWN", sessionTarget, PLIST, encode(body));
    }

    /**
     * Ends the session. The receiver answers, then closes the control connection.
     *
     * @return true if the receiver closed the connection within {@code closeTimeoutMs}
     */
    public boolean teardownSession(int closeTimeoutMs) throws IOException {
        stopFeedback();
        control().request("TEARDOWN", sessionTarget, null, null);
        return control.awaitClosed(closeTimeoutMs);
    }

    /**
     * Waits for the receiver to close the control connection on its own, as it does to a
     * sender it gave up on. Call it only while nothing else uses the connection.
     */
    public boolean awaitClosedByReceiver(int timeoutMs) throws IOException {
        return control().awaitClosed(timeoutMs);
    }

    /** Drops every connection at once, without a word: a sender that vanishes. */
    @Override public void close() {
        closed = true;
        stopFeedback();
        if (screen != null) screen.close();
        if (audio != null) audio.close();
        if (timing != null) timing.close();
        synchronized (this) {
            if (playback != null) playback.close();
        }
        closeQuietly(events);
        closeQuietly(control);
    }

    private void sendFeedback() {
        try {
            while (!closed) {
                Thread.sleep(options.feedbackPeriodMs);
                feedback();
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (IOException ended) {
            // The session is over; whoever ended it reports why.
            if (!closed) sessionLost = true;
        }
    }

    private synchronized void stopFeedback() {
        if (feedback != null) feedback.interrupt();
    }

    private Map<?, ?> setupStream(Map<String, Object> stream) throws IOException {
        List<Object> streams = new ArrayList<>();
        streams.add(stream);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("streams", streams);
        Map<String, Object> reply = dictionary(control().request("SETUP", sessionTarget, PLIST,
                encode(body)));
        Object replies = reply.get("streams");
        if (replies instanceof List<?> && ((List<?>) replies).size() == 1
                && ((List<?>) replies).get(0) instanceof Map<?, ?>) {
            return (Map<?, ?>) ((List<?>) replies).get(0);
        }
        throw new SenderException(SenderException.Reason.MALFORMED_REPLY,
                "SETUP reply without exactly one stream entry");
    }

    private static Map<String, Object> streamOfType(long type) {
        Map<String, Object> stream = new LinkedHashMap<>();
        stream.put("type", type);
        return stream;
    }

    private RtspClient control() throws SenderException {
        if (control == null) throw wrongState("the control connection is not open");
        return control;
    }

    private static SenderException wrongState(String what) {
        return new SenderException(SenderException.Reason.WRONG_STATE, "Not possible yet: " + what);
    }

    private static int port(Map<?, ?> reply, String key) throws SenderException {
        Object value = reply.get(key);
        if (value instanceof Number) {
            long port = ((Number) value).longValue();
            if (port > 0 && port < 65536) return (int) port;
        }
        throw new SenderException(SenderException.Reason.MALFORMED_REPLY,
                "The receiver gave no usable " + key);
    }

    private static Map<String, Object> dictionary(RtspReply reply) throws SenderException {
        try {
            return BplistCodec.readDictionary(reply.body());
        } catch (BplistException malformed) {
            throw new SenderException(SenderException.Reason.MALFORMED_REPLY,
                    "Reply body is not a property list dictionary: " + malformed.getMessage());
        }
    }

    private static byte[] encode(Map<String, Object> value) throws SenderException {
        try {
            return BplistCodec.write(value);
        } catch (BplistException impossible) {
            throw new SenderException(SenderException.Reason.WRONG_STATE,
                    "Request body cannot be encoded: " + impossible.getMessage());
        }
    }

    private static void closeQuietly(Closeable resource) {
        if (resource == null) return;
        try {
            resource.close();
        } catch (IOException ignored) {
            // Closing is best effort.
        }
    }
}
