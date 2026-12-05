package tv.mooncast.receiver.airplay;

import java.net.InetAddress;
import java.util.Objects;
import tv.mooncast.receiver.net.PeerRule;
import tv.mooncast.receiver.protocol.PairedSenders;
import tv.mooncast.receiver.protocol.PairingClock;
import tv.mooncast.receiver.protocol.PairingCodeListener;

/** Everything a receiver instance is started with. Immutable; build one with {@link Builder}. */
public final class ReceiverConfig {
    /** Screen, audio, authenticated media and legacy pairing: the set the receiver serves. */
    public static final long DEFAULT_FEATURES = 0x8004280L;
    /**
     * What {@link Builder#mediaPlayback} adds: bit 0, a video played from its address; bit 1,
     * photos; bit 4, a video given as an HTTP live stream.
     */
    public static final long PLAYBACK_FEATURES = 0x13L;
    /**
     * What {@link Builder#trackInfo} adds: bit 15, the cover of the track that plays; bit
     * 16, its progress; bit 17, its title, artist and album. A sender of music sends each
     * of the three only to a receiver that asks for it by its bit.
     */
    public static final long TRACK_FEATURES = 0x38000L;

    /** The name senders show, as {@link ReceiverName} makes it of the one given. */
    public final String name;
    public final ReceiverIdentity identity;
    public final InetAddress bindAddress;
    public final int controlPort;
    public final int eventPort;
    public final int videoPort;
    public final int audioDataPort;
    public final int audioControlPort;
    public final int timingPort;
    public final int displayWidth;
    public final int displayHeight;
    public final int displayRefreshRate;
    public final int displayMaxFps;
    public final long features;
    /** True when the receiver also plays a video from its address and shows photos. */
    public final boolean mediaPlayback;
    /** True when the host shows the track a sender of music plays. */
    public final boolean trackInfo;
    public final String model;
    public final String sourceVersion;
    public final boolean trustProxyHeader;
    /**
     * Which connections are served, by the address they come from: those of the devices of
     * the local network, unless a trial replaced the rule ({@link Builder#peerRule}).
     */
    public final PeerRule peerRule;
    /**
     * How long a session may receive nothing from its sender, or a control connection without
     * a session no request, before it is closed.
     */
    public final long idleLimitMs;
    /**
     * Where the code of a pairing is shown; null for a host that shows none, whose receiver
     * then does not serve the pairing by code.
     */
    public final PairingCodeListener pairingCodes;
    /** The senders that paired by code; never null. */
    public final PairedSenders pairedSenders;
    /** True when a sender that never paired by code is refused until it does. */
    public final boolean requirePairingCode;
    public final PairingClock pairingClock;
    /**
     * Told each time a sender connects, on the thread that takes its connection in and
     * before anything is read from it; never null. The sender may have no session yet,
     * and never open one.
     */
    public final Runnable senderConnected;
    /** Local discovery for music commands to the sender's authenticated DACP service. */
    public final DacpDiscovery dacpDiscovery;
    public final ReceiverLog log;

    private ReceiverConfig(Builder builder) {
        name = ReceiverName.announceable(Objects.requireNonNull(builder.name, "name"));
        if (name.isEmpty()) {
            throw new IllegalArgumentException(
                    "Nothing of the name of the receiver can be announced");
        }
        identity = Objects.requireNonNull(builder.identity, "identity");
        bindAddress = builder.bindAddress;
        controlPort = builder.controlPort;
        eventPort = builder.eventPort;
        videoPort = builder.videoPort;
        audioDataPort = builder.audioDataPort;
        audioControlPort = builder.audioControlPort;
        timingPort = builder.timingPort;
        displayWidth = builder.displayWidth;
        displayHeight = builder.displayHeight;
        displayRefreshRate = builder.displayRefreshRate;
        displayMaxFps = builder.displayMaxFps;
        features = builder.features;
        mediaPlayback = builder.mediaPlayback;
        trackInfo = builder.trackInfo;
        model = builder.model;
        sourceVersion = builder.sourceVersion;
        trustProxyHeader = builder.trustProxyHeader;
        peerRule = builder.peerRule;
        idleLimitMs = builder.idleLimitMs;
        pairingCodes = builder.pairingCodes;
        pairedSenders = builder.pairedSenders;
        requirePairingCode = builder.requirePairingCode;
        pairingClock = builder.pairingClock;
        senderConnected = builder.senderConnected;
        dacpDiscovery = builder.dacpDiscovery;
        log = builder.log;
        if (requirePairingCode && pairingCodes == null) {
            throw new IllegalArgumentException(
                    "A pairing code is required but the host has nowhere to show one");
        }
    }

    /**
     * The status flags a sender is told, in the DNS-SD records and in {@code /info} alike.
     * Bit 2 was always announced. Bit 9, which the public documentation of the protocol
     * names OneTimePairingRequired, is announced only when {@link #requirePairingCode} is
     * on: a sender is then to pair once, by the code on screen, and is known afterwards.
     */
    public long statusFlags() {
        return requirePairingCode ? 0x204L : 0x4L;
    }

    /**
     * The feature bits a sender is told, in the DNS-SD records and in the documents it
     * fetches alike: {@link #features}, {@link #PLAYBACK_FEATURES} when
     * {@link #mediaPlayback} is on, and {@link #TRACK_FEATURES} when {@link #trackInfo} is.
     */
    public long announcedFeatures() {
        return features | (mediaPlayback ? PLAYBACK_FEATURES : 0)
                | (trackInfo ? TRACK_FEATURES : 0);
    }

    public static Builder builder(String name, ReceiverIdentity identity) {
        return new Builder(name, identity);
    }

    public static final class Builder {
        private final String name;
        private final ReceiverIdentity identity;
        private InetAddress bindAddress;
        private int controlPort = 7000;
        private int eventPort;
        private int videoPort;
        private int audioDataPort;
        private int audioControlPort;
        private int timingPort;
        private int displayWidth = 1920;
        private int displayHeight = 1080;
        private int displayRefreshRate = 60;
        private int displayMaxFps = 60;
        private long features = DEFAULT_FEATURES;
        private boolean mediaPlayback;
        private boolean trackInfo;
        private String model = "AppleTV-MoonCast";
        private String sourceVersion = "200.54";
        private boolean trustProxyHeader;
        private PeerRule peerRule = PeerRule.localNetwork();
        private long idleLimitMs = 30_000;
        private PairingCodeListener pairingCodes;
        private PairedSenders pairedSenders = PairedSenders.inMemory();
        private boolean requirePairingCode;
        private PairingClock pairingClock = PairingClock.SYSTEM;
        private Runnable senderConnected = () -> { };
        private DacpDiscovery dacpDiscovery = DacpDiscovery.NONE;
        private ReceiverLog log = ReceiverLog.NONE;

        private Builder(String name, ReceiverIdentity identity) {
            this.name = name;
            this.identity = identity;
        }

        /** Local address to listen on; null listens on every interface. */
        public Builder bindAddress(InetAddress address) { bindAddress = address; return this; }

        public Builder controlPort(int port) { controlPort = port; return this; }

        /**
         * Fixed ports for the per-session channels, for hosts that forward a known set of
         * ports. Zero, the default, lets the system pick a free port for each session.
         */
        public Builder sessionPorts(int event, int video, int audioData, int audioControl,
                int timing) {
            eventPort = event;
            videoPort = video;
            audioDataPort = audioData;
            audioControlPort = audioControl;
            timingPort = timing;
            return this;
        }

        public Builder display(int width, int height, int refreshRate, int maxFps) {
            displayWidth = width;
            displayHeight = height;
            displayRefreshRate = refreshRate;
            displayMaxFps = maxFps;
            return this;
        }

        public Builder features(long value) { features = value; return this; }

        /**
         * Announces that the receiver plays a video from its address and shows photos, on top
         * of mirroring. Off by default: a sender that is told so sends media requests, and
         * only a receiver built with a {@link PlaybackSink} serves them, so
         * {@link AirPlayReceiver} refuses this option without one.
         */
        public Builder mediaPlayback(boolean enabled) { mediaPlayback = enabled; return this; }

        /**
         * Asks senders of music for the title, the cover and the progress of the track they
         * play, which then reach {@link MediaSink#onTrackInfo} and its two neighbours. Off
         * by default: a host asks for them when it shows them, and a sender that is not
         * asked sends none (an iPhone sent none in a trial under the default features).
         */
        public Builder trackInfo(boolean enabled) { trackInfo = enabled; return this; }
        public Builder model(String value) { model = value; return this; }
        public Builder sourceVersion(String value) { sourceVersion = value; return this; }

        /**
         * Accepts a PROXY protocol v1 line at the start of a control connection and takes the
         * sender address from it. Only for a receiver reached through a trusted local relay,
         * such as an emulator behind port forwarding.
         */
        public Builder trustProxyHeader(boolean trust) { trustProxyHeader = trust; return this; }

        /**
         * Replaces the rule that says which connections are served, by the address they
         * come from. For a trial only: the rule of a receiver is fixed, it serves the
         * devices of the local network ({@link PeerRule#localNetwork()}) and no host has a
         * setting for it. A trial gives the rule it wants tried, or lifts it with
         * {@link PeerRule#ANYONE}. The rule judges the address of the connection itself:
         * what {@link #trustProxyHeader} has a relay say changes nothing to it.
         */
        public Builder peerRule(PeerRule rule) {
            peerRule = Objects.requireNonNull(rule);
            return this;
        }

        /**
         * How long a session may stay without a request, a media packet or a timing answer
         * from its sender before the receiver gives the screen back. A sender that is alive
         * sends something at least every two seconds; the default of 30 s only catches one
         * that left without a word. A control connection that has no session yet is closed
         * when it sends no request for as long.
         */
        public Builder idleLimitMs(long millis) {
            if (millis <= 0) throw new IllegalArgumentException("The idle limit is positive");
            idleLimitMs = millis;
            return this;
        }

        /**
         * Serves the pairing by a code shown on screen to the senders that ask for it, and
         * shows the code through {@code shown}. Without it such a sender is told that the
         * request is not served, as before.
         */
        public Builder pairingCodes(PairingCodeListener shown) {
            pairingCodes = shown;
            return this;
        }

        /** Where the senders that paired by code are remembered; in memory by default. */
        public Builder pairedSenders(PairedSenders senders) {
            pairedSenders = Objects.requireNonNull(senders);
            return this;
        }

        /**
         * Refuses every sender that has not paired by code, and says so in the status flags
         * (see {@link ReceiverConfig#statusFlags}). Off by default: a sender then pairs
         * without a code as it always did, and only one that asks for a code is shown one.
         * Seen with an iPhone on 16 November 2026: it asked for the code, paired by it, was
         * served on every connection it then opened, and came back later without a code.
         * Not seen with a Mac. Needs {@link #pairingCodes}.
         */
        public Builder requirePairingCode(boolean required) {
            requirePairingCode = required;
            return this;
        }

        /** The clock of the pairing by code; a test gives one that does not really wait. */
        public Builder pairingClock(PairingClock clock) {
            pairingClock = Objects.requireNonNull(clock);
            return this;
        }

        /**
         * Tells the host of every sender that connects, with or without a session: for a
         * host that lives no longer than it is used, and could not otherwise know of a
         * sender that came and left between two of its looks at
         * {@link AirPlayReceiver#connectedSenders}. Run on the thread that takes the
         * connections in, which waits for it: it is to return at once.
         */
        public Builder onSenderConnected(Runnable told) {
            senderConnected = Objects.requireNonNull(told);
            return this;
        }

        /** Resolves only the DACP service instance the sender names; disabled by default. */
        public Builder dacpDiscovery(DacpDiscovery discovery) {
            dacpDiscovery = Objects.requireNonNull(discovery);
            return this;
        }

        public Builder log(ReceiverLog value) { log = Objects.requireNonNull(value); return this; }

        public ReceiverConfig build() { return new ReceiverConfig(this); }
    }
}
