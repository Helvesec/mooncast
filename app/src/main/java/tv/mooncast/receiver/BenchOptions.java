package tv.mooncast.receiver;

import java.util.Objects;
import tv.mooncast.receiver.airplay.ReceiverName;
import tv.mooncast.receiver.media.PlayerEngine;
import tv.mooncast.receiver.media.StartHold;
import tv.mooncast.receiver.media.Wakefulness;

/**
 * Settings for a test bench, where the receiver runs in an emulator reached through port
 * forwarding: fixed ports, so that each can be forwarded, and trust in the header a relay
 * puts in front of a control connection to tell where the sender really is. None applies
 * unless asked for explicitly, and the service honours them in the debug and trial builds
 * only ({@link BenchBuilds}).
 */
public final class BenchOptions {
    public static final String EXTRA_CONTROL_PORT = "tv.mooncast.receiver.bench.CONTROL_PORT";
    /** Five comma-separated ports: event, video, audio data, audio control, timing. */
    public static final String EXTRA_SESSION_PORTS = "tv.mooncast.receiver.bench.SESSION_PORTS";
    public static final String EXTRA_TRUST_PROXY_HEADER =
            "tv.mooncast.receiver.bench.TRUST_PROXY_HEADER";
    /**
     * False starts a receiver that only mirrors: it neither announces nor serves the video
     * played from its address and the photos. For a trial that must tell what these
     * capabilities change in what a sender does.
     */
    public static final String EXTRA_MEDIA_PLAYBACK = "tv.mooncast.receiver.bench.MEDIA_PLAYBACK";

    /**
     * How long, in milliseconds, a video played from its address is kept as one that still
     * loads after it was asked for, however fast it loads: told "loading", and read as not
     * ready. The receiver holds every such video a web page hands over as a rule, and that
     * rule is what an absent value leaves in place; a value replaces it by a hold of
     * exactly that long for every video, and 0 by none, which is the receiver as it was
     * before the rule. For the trial that looks for how long the hold must be: an iPhone
     * whose page was in the middle of a move when it handed its video over never ran its
     * clock when the video was "playing" within 140 ms, and ran it when the video was held
     * for 1.5 s. See {@link tv.mooncast.receiver.media.StartHold}.
     */
    public static final String EXTRA_START_HOLD_MS = "tv.mooncast.receiver.bench.START_HOLD_MS";

    /**
     * True reads every video played from its address as loaded whole from the moment it is
     * ready, whatever its player says of what it has loaded. For the same trial as
     * {@link #EXTRA_START_HOLD_MS}, which changes two things at once in what the iPhone
     * reads: the video comes out of a loading that lasted, and by then its player says
     * that all of it is loaded. This changes the second alone, for a video that is not
     * held: the trial asks for a hold of 0 with it. See
     * {@link tv.mooncast.receiver.media.PlayerProgress#readAsLoaded}.
     */
    public static final String EXTRA_READ_AS_LOADED = "tv.mooncast.receiver.bench.READ_AS_LOADED";

    /**
     * False starts a receiver that does not ask senders of music for the title, the cover
     * and the progress of the track they play: three feature bits fewer (15 to 17,
     * {@code 0x803C293} becomes {@code 0x8004293}). Absent or true, it asks for them, its
     * rule since an iPhone was seen to send all three under these bits (16 November 2026)
     * and none without them (15 November). For the trial that compares what a sender does
     * with and without them: a Mac was not seen under these bits yet.
     */
    public static final String EXTRA_TRACK_INFO = "tv.mooncast.receiver.bench.TRACK_INFO";

    /**
     * Which player plays the videos handed over by their address: "media3", which is the
     * rule and what an absent value leaves in place, or "platform" for the player of
     * Android that played them before. For a trial that compares the two on the same
     * video. See {@link PlayerEngine}.
     */
    public static final String EXTRA_PLAYER = "tv.mooncast.receiver.bench.PLAYER";

    /**
     * The name the receiver is announced under, in place of the one it takes from the
     * device. A bench finds its receiver by a name it knows, in the menu of a sender and
     * in what its scripts read, whatever the device it runs on is called.
     */
    public static final String EXTRA_NAME = "tv.mooncast.receiver.bench.NAME";

    /**
     * True requires the code on screen of every device the receiver does not know, false
     * requires it of none, whatever the rule of the app is; absent, that rule is left in
     * place. False for every trial whose senders do not pair by the code (the matrix
     * does so itself); true imposes what the rule says already, and the journal then says
     * it was imposed by a bench. See {@link AccessRule}.
     */
    public static final String EXTRA_REQUIRE_CODE = "tv.mooncast.receiver.bench.REQUIRE_CODE";

    /**
     * The kind of device the app takes the one it runs on for, whatever that device says
     * of itself: "handheld" or "television"; absent, the device is asked. For the trial
     * of the receiver of a telephone on the emulator of a bench, which is a television:
     * such a receiver ends a minute after its app was left. See {@link Lifetime}.
     */
    public static final String EXTRA_DEVICE_KIND = "tv.mooncast.receiver.bench.DEVICE_KIND";

    /**
     * How long, in milliseconds, a video left paused keeps the device awake before its
     * screen lets the device sleep or start its screen saver. The receiver gives it five
     * minutes as a rule, and that rule is what an absent value leaves in place. For the
     * trial that looks at the window of the screen without waiting five minutes. See
     * {@link Wakefulness}.
     */
    public static final String EXTRA_PAUSED_AWAKE_MS =
            "tv.mooncast.receiver.bench.PAUSED_AWAKE_MS";

    /**
     * True has the device taken for one of little memory, whatever its system says: the
     * player of a video then holds less of it loaded ahead, as it does on a stick that
     * gives an app little. For the trial that reads the rule in the log and plays a
     * video under it, on an emulator that has memory to spare. See
     * {@link tv.mooncast.receiver.media.Trial#littleMemory}.
     */
    public static final String EXTRA_LITTLE_MEMORY = "tv.mooncast.receiver.bench.LITTLE_MEMORY";

    /**
     * The kind of screen "Ouvrir les réglages" of the card that offers the remote of the card
     * opens, whatever the device answers: "service-page", "accessibility", "android-settings",
     * "settings" or "none" ({@link RemoteScreens.Imposed}); absent, the device is asked. With
     * {@link #EXTRA_SETTINGS_PACKAGE}, to see on the emulator of a bench the cards of a
     * television it is not, a Philips television first.
     * "service-page" is the page of the setting itself, opened whatever the flavor of the
     * settings where the device has its screen and lists the service: on an emulator of
     * Classic, its card of one step, then its close and the list.
     */
    public static final String EXTRA_REMOTE_SCREEN = "tv.mooncast.receiver.bench.REMOTE_SCREEN";
    /**
     * The package of the general settings the card takes the device for, "org.droidtv.settings"
     * for a Philips; absent, the device is asked.
     */
    public static final String EXTRA_SETTINGS_PACKAGE =
            "tv.mooncast.receiver.bench.SETTINGS_PACKAGE";

    public static final int DEFAULT_CONTROL_PORT = 7000;
    /** The longest a trial may keep a video on "loading". */
    public static final int MAX_START_HOLD_MS = 10_000;
    /** What {@link #startHoldMs} is when no hold was asked for: the receiver's own rule. */
    public static final int START_HOLD_BY_RULE = (int) StartHold.BY_RULE;
    /** What {@link #pausedAwakeMs} is when a trial asks for no time: the receiver's own rule. */
    public static final int PAUSED_AWAKE_BY_RULE = (int) Wakefulness.BY_RULE;
    public static final BenchOptions NONE = new BenchOptions(DEFAULT_CONTROL_PORT, null,
            false, true, START_HOLD_BY_RULE, false, true, PlayerEngine.BY_RULE, null, null,
            null, PAUSED_AWAKE_BY_RULE, false, null);

    public final int controlPort;
    /** Event, video, audio data, audio control and timing ports; null lets the system choose. */
    private final int[] sessionPorts;
    public final boolean trustProxyHeader;
    /** True, the ordinary case, when the receiver also plays a video by its address and shows photos. */
    public final boolean mediaPlayback;
    /**
     * How long a trial keeps a video on "loading", 0 for no time at all; or
     * {@link #START_HOLD_BY_RULE}, the ordinary case, when the receiver holds it as it
     * does as a rule.
     */
    public final int startHoldMs;
    /** True when a video is read as loaded whole once ready; false, the ordinary case. */
    public final boolean readAsLoaded;
    /** True, the ordinary case, when senders of music are asked for their track. */
    public final boolean trackInfo;
    /** What plays a video handed over by its address; {@link PlayerEngine#BY_RULE} as a rule. */
    public final PlayerEngine player;
    /** The name a bench imposes; null, the ordinary case, for the name of the device. */
    public final String name;
    /**
     * Whether a bench requires the code of a device not known, or requires none; null, the
     * ordinary case, for the rule of the app.
     */
    public final Boolean requireCode;
    /** The kind of device a bench imposes; null, the ordinary case, for what the device says. */
    final DeviceKind deviceKind;
    /**
     * How long a trial has a paused video keep the device awake; or
     * {@link #PAUSED_AWAKE_BY_RULE}, the ordinary case.
     */
    public final int pausedAwakeMs;
    /** True when the device is taken for one of little memory; false, the ordinary case. */
    public final boolean littleMemory;
    /**
     * What a bench imposes of the screen the remote of the card opens; null, the ordinary
     * case, for what the device answers.
     */
    final RemoteScreens.Imposed remoteScreen;

    private BenchOptions(int controlPort, int[] sessionPorts, boolean trustProxyHeader,
            boolean mediaPlayback, int startHoldMs, boolean readAsLoaded, boolean trackInfo,
            PlayerEngine player, String name, Boolean requireCode, DeviceKind deviceKind,
            int pausedAwakeMs, boolean littleMemory, RemoteScreens.Imposed remoteScreen) {
        this.remoteScreen = remoteScreen;
        this.deviceKind = deviceKind;
        this.player = player;
        this.name = name;
        this.requireCode = requireCode;
        this.littleMemory = littleMemory;
        this.pausedAwakeMs = pausedAwakeMs;
        this.controlPort = controlPort;
        this.sessionPorts = sessionPorts;
        this.trustProxyHeader = trustProxyHeader;
        this.mediaPlayback = mediaPlayback;
        this.startHoldMs = startHoldMs;
        this.readAsLoaded = readAsLoaded;
        this.trackInfo = trackInfo;
    }

    /** These options, with the track of the music asked for or not. */
    public BenchOptions withTrackInfo(boolean asked) {
        return new BenchOptions(controlPort, sessionPorts, trustProxyHeader, mediaPlayback,
                startHoldMs, readAsLoaded, asked, player, name, requireCode, deviceKind,
                pausedAwakeMs, littleMemory, remoteScreen);
    }

    /** These options, with the device taken for one of little memory or not. */
    public BenchOptions withLittleMemory(boolean taken) {
        return new BenchOptions(controlPort, sessionPorts, trustProxyHeader, mediaPlayback,
                startHoldMs, readAsLoaded, trackInfo, player, name, requireCode, deviceKind,
                pausedAwakeMs, taken, remoteScreen);
    }

    /**
     * These options, with a paused video keeping the device awake for {@code millis},
     * one second at the least and no longer than the rule; null leaves the rule.
     */
    public BenchOptions withPausedAwake(Integer millis) throws InvalidBenchOptionException {
        if (millis == null) return this;
        if (millis < 1_000 || millis > Wakefulness.PAUSED_MS) {
            throw new InvalidBenchOptionException("The time a paused video keeps the device "
                    + "awake, " + millis + " ms, is outside 1000-" + Wakefulness.PAUSED_MS);
        }
        return new BenchOptions(controlPort, sessionPorts, trustProxyHeader, mediaPlayback,
                startHoldMs, readAsLoaded, trackInfo, player, name, requireCode, deviceKind,
                millis, littleMemory, remoteScreen);
    }

    /**
     * These options, with the name a start request imposes: null when it imposes none.
     * The name is held as it is announced (see {@link ReceiverName}); one of which
     * nothing can be announced is refused.
     */
    public BenchOptions withName(String imposed) throws InvalidBenchOptionException {
        String announced = null;
        if (imposed != null) {
            announced = ReceiverName.announceable(imposed);
            if (announced.isEmpty()) {
                throw new InvalidBenchOptionException("Nothing of the name asked for can be"
                        + " announced");
            }
        }
        return new BenchOptions(controlPort, sessionPorts, trustProxyHeader, mediaPlayback,
                startHoldMs, readAsLoaded, trackInfo, player, announced, requireCode,
                deviceKind, pausedAwakeMs, littleMemory, remoteScreen);
    }

    /**
     * These options, with what a start request imposes of the code: required of every
     * device not known, required of none, or null when it imposes neither.
     */
    public BenchOptions withRequiredCode(Boolean imposed) {
        return new BenchOptions(controlPort, sessionPorts, trustProxyHeader, mediaPlayback,
                startHoldMs, readAsLoaded, trackInfo, player, name, imposed, deviceKind,
                pausedAwakeMs, littleMemory, remoteScreen);
    }

    /**
     * These options, with the kind of device a start request imposes by its word,
     * "handheld" or "television": null when it imposes none. Any other word is refused.
     */
    BenchOptions withDeviceKind(String imposed) throws InvalidBenchOptionException {
        DeviceKind kind = null;
        if (imposed != null) {
            kind = DeviceKind.named(imposed);
            if (kind == null) {
                throw new InvalidBenchOptionException("\"" + imposed + "\" is not a kind of"
                        + " device: handheld or television");
            }
        }
        return new BenchOptions(controlPort, sessionPorts, trustProxyHeader, mediaPlayback,
                startHoldMs, readAsLoaded, trackInfo, player, name, requireCode, kind,
                pausedAwakeMs, littleMemory, remoteScreen);
    }

    /**
     * These options, with what a start request imposes of the screen the remote of the card
     * opens: the kind by its word and the package of the general settings, either null when
     * it imposes none. A word that is no kind is refused.
     */
    BenchOptions withRemoteScreen(String kind, String settingsPackage)
            throws InvalidBenchOptionException {
        RemoteScreens.Imposed imposed = null;
        if (kind != null || settingsPackage != null) {
            RemoteScreens.Kind named = kind == null ? null : RemoteScreens.named(kind);
            if (kind != null && named == null) {
                throw new InvalidBenchOptionException("\"" + kind + "\" is not a screen of the"
                        + " remote of the card: service-page, accessibility, android-settings,"
                        + " settings or none");
            }
            imposed = new RemoteScreens.Imposed(named, settingsPackage);
        }
        return new BenchOptions(controlPort, sessionPorts, trustProxyHeader, mediaPlayback,
                startHoldMs, readAsLoaded, trackInfo, player, name, requireCode, deviceKind,
                pausedAwakeMs, littleMemory, imposed);
    }

    /**
     * The values a start request carries. The first two are null and the third false when
     * absent; {@code mediaPlayback} is true, {@code startHoldMs} is null and
     * {@code readAsLoaded} is false when absent.
     */
    public static BenchOptions parse(Integer controlPort, String sessionPorts,
            boolean trustProxyHeader, boolean mediaPlayback, Integer startHoldMs,
            boolean readAsLoaded) throws InvalidBenchOptionException {
        return parse(controlPort, sessionPorts, trustProxyHeader, mediaPlayback, startHoldMs,
                readAsLoaded, null);
    }

    /**
     * As {@link #parse(Integer, String, boolean, boolean, Integer, boolean)}, with the
     * player a start request names: "media3" or "platform", null when absent.
     */
    public static BenchOptions parse(Integer controlPort, String sessionPorts,
            boolean trustProxyHeader, boolean mediaPlayback, Integer startHoldMs,
            boolean readAsLoaded, String player) throws InvalidBenchOptionException {
        PlayerEngine engine = PlayerEngine.BY_RULE;
        if (player != null) {
            engine = PlayerEngine.named(player);
            if (engine == null) {
                throw new InvalidBenchOptionException("\"" + player + "\" is not a player: "
                        + "media3 or platform");
            }
        }
        int hold = START_HOLD_BY_RULE;
        if (startHoldMs != null) {
            hold = startHoldMs;
            if (hold < 0 || hold > MAX_START_HOLD_MS) {
                throw new InvalidBenchOptionException("The start hold of " + hold
                        + " ms is outside 0-" + MAX_START_HOLD_MS);
            }
        }
        int control = DEFAULT_CONTROL_PORT;
        if (controlPort != null) control = checkedPort(controlPort, "control");
        int[] session = null;
        if (sessionPorts != null) {
            String[] parts = sessionPorts.split(",", -1);
            if (parts.length != 5) {
                throw new InvalidBenchOptionException("Session ports must be five numbers: "
                        + "event, video, audio data, audio control, timing");
            }
            session = new int[5];
            for (int i = 0; i < 5; i++) {
                try {
                    session[i] = checkedPort(Integer.parseInt(parts[i].trim()), "session");
                } catch (NumberFormatException notANumber) {
                    throw new InvalidBenchOptionException("\"" + parts[i]
                            + "\" is not a port number");
                }
            }
        }
        return new BenchOptions(control, session, trustProxyHeader, mediaPlayback, hold,
                readAsLoaded, true, engine, null, null, null, PAUSED_AWAKE_BY_RULE, false, null);
    }

    public boolean hasSessionPorts() { return sessionPorts != null; }
    public int eventPort() { return sessionPorts[0]; }
    public int videoPort() { return sessionPorts[1]; }
    public int audioDataPort() { return sessionPorts[2]; }
    public int audioControlPort() { return sessionPorts[3]; }
    public int timingPort() { return sessionPorts[4]; }

    public boolean isDefault() {
        return controlPort == DEFAULT_CONTROL_PORT && sessionPorts == null && !trustProxyHeader
                && mediaPlayback && startHoldMs == START_HOLD_BY_RULE && !readAsLoaded
                && trackInfo && player == PlayerEngine.BY_RULE && name == null
                && requireCode == null && deviceKind == null
                && pausedAwakeMs == PAUSED_AWAKE_BY_RULE && !littleMemory
                && remoteScreen == null;
    }

    @Override public boolean equals(Object other) {
        if (!(other instanceof BenchOptions)) return false;
        BenchOptions that = (BenchOptions) other;
        return controlPort == that.controlPort && trustProxyHeader == that.trustProxyHeader
                && mediaPlayback == that.mediaPlayback && startHoldMs == that.startHoldMs
                && readAsLoaded == that.readAsLoaded && trackInfo == that.trackInfo
                && player == that.player && Objects.equals(name, that.name)
                && Objects.equals(requireCode, that.requireCode)
                && deviceKind == that.deviceKind && pausedAwakeMs == that.pausedAwakeMs
                && littleMemory == that.littleMemory
                && Objects.equals(remoteScreen, that.remoteScreen)
                && java.util.Arrays.equals(sessionPorts, that.sessionPorts);
    }

    @Override public int hashCode() {
        return 31 * (31 * (31 * (31 * (31 * (31 * (31 * (31 * (31 * (31 * (31 * (31 * (31
                * controlPort
                + java.util.Arrays.hashCode(sessionPorts)) + (trustProxyHeader ? 1 : 0))
                + (mediaPlayback ? 1 : 0)) + startHoldMs) + (readAsLoaded ? 1 : 0))
                + (trackInfo ? 1 : 0)) + player.ordinal()) + Objects.hashCode(name))
                + Objects.hashCode(requireCode)) + Objects.hashCode(deviceKind))
                + pausedAwakeMs) + (littleMemory ? 1 : 0)) + Objects.hashCode(remoteScreen);
    }

    @Override public String toString() {
        return "control port " + controlPort + ", session ports "
                + (sessionPorts == null ? "chosen by the system"
                        : java.util.Arrays.toString(sessionPorts))
                + ", relay header " + (trustProxyHeader ? "trusted" : "not trusted")
                + ", media playback " + (mediaPlayback ? "served" : "off")
                + ", videos played by " + player
                + (startHoldMs == START_HOLD_BY_RULE
                        ? ", videos of web pages held on loading for " + StartHold.RULE_MS
                                + " ms as a rule"
                        : startHoldMs == 0 ? ", videos not held on loading"
                        : ", videos held on loading for " + startHoldMs + " ms")
                + (readAsLoaded ? ", videos read as loaded whole" : "")
                + (trackInfo ? "" : ", senders of music not asked for their track")
                + (name == null ? "" : ", announcement name set by the bench")
                + (requireCode == null ? ""
                        : requireCode ? ", the code required of every device not known"
                        : ", no code required of any device")
                + (deviceKind == null ? "" : ", the device taken for a " + deviceKind.word)
                + (pausedAwakeMs == PAUSED_AWAKE_BY_RULE ? ""
                        : ", paused videos keep the device awake for " + pausedAwakeMs + " ms")
                + (littleMemory ? ", the device taken for one of little memory" : "")
                + (remoteScreen == null ? ""
                        : ", the remote of the card opens " + remoteScreen + " as imposed");
    }

    private static int checkedPort(int port, String which) throws InvalidBenchOptionException {
        if (port < 1024 || port > 65535) {
            throw new InvalidBenchOptionException("The " + which + " port " + port
                    + " is outside 1024-65535");
        }
        return port;
    }
}
