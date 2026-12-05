package tv.mooncast.receiver.airplay;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** A video a sender asks the receiver to play by itself. Immutable. */
public final class PlaybackRequest {
    /**
     * Where the video is: an HTTP or HTTPS address of a file or of a live-stream playlist,
     * which a player fetches; or, for a host that {@link PlaybackSink#playsThroughSender},
     * an address only the sender can read: see {@link #readBySender}.
     */
    public final String location;
    /**
     * Where to start, as a share of the duration from 0 to 1. A sender that only knows this
     * form leaves {@link #startSeconds} unknown; the player applies it once it knows the
     * duration.
     */
    public final double startFraction;
    /** Where to start in seconds, or {@link Double#NaN} when the sender gave only a share. */
    public final double startSeconds;
    /** The speed to start at, from 0 to 2: 1 plays at once, 0 loads and waits. */
    public final double rate;
    /**
     * Everything the sender said in its request, by the names it used, for a host that wants
     * more than the fields above.
     */
    public final Map<String, Object> parameters;
    /**
     * The tracks its sender chose for this video since it asked for it: nothing in a play
     * request, and what was said after it for a video played again after its end.
     */
    public final MediaSelection selection;
    /**
     * The opaque protocol session that handed the video over, or null before the receiver
     * associates it. It distinguishes play contexts, not devices: a new clip may carry a
     * new session. It is not a display name and must not be logged.
     */
    public final String senderSession;
    /** Normalized device identity, not a display name; null when the sender gave none. */
    public final String senderDevice;

    /**
     * The receiver makes one from each play request it accepts. Public for the tests of a
     * host, which need one to give to their {@link PlaybackSink}.
     */
    public PlaybackRequest(String location, double startFraction, double startSeconds,
            double rate, Map<String, Object> parameters) {
        this(location, startFraction, startSeconds, rate, parameters, MediaSelection.NONE, null, null);
    }

    private PlaybackRequest(String location, double startFraction, double startSeconds,
            double rate, Map<String, Object> parameters, MediaSelection selection,
            String senderSession, String senderDevice) {
        this.location = location;
        this.startFraction = startFraction;
        this.startSeconds = startSeconds;
        this.rate = rate;
        this.parameters = Collections.unmodifiableMap(new LinkedHashMap<>(parameters));
        this.selection = selection;
        this.senderSession = senderSession;
        this.senderDevice = senderDevice;
    }

    /** This request associated with its protocol session; also public for a host's tests. */
    public PlaybackRequest withSenderSession(String session) {
        return new PlaybackRequest(location, startFraction, startSeconds, rate, parameters,
                selection, session, senderDevice);
    }

    /** Associates the normalized device header; the protocol session remains an opaque value. */
    public PlaybackRequest withSenderDevice(String device) {
        return new PlaybackRequest(location, startFraction, startSeconds, rate, parameters,
                selection, senderSession, SenderDevice.of(device));
    }

    /**
     * True when the address is one only its sender can read: it must never be given to a
     * player, and what is there is asked from the sender ({@link SenderResources}).
     */
    public boolean readBySender() {
        return MediaAddress.reach(location) == MediaAddress.Reach.SENDER;
    }

    /**
     * True when a web page hands the video over: its sender names a process of WebKit as
     * the client that asks, as an iPhone does for the video of a page in Safari
     * ({@code com.apple.WebKit.GPU}). An app that plays its videos with a player of its own
     * names itself ({@code com.atebits.Tweetie2}, {@code com.google.ios.youtube}).
     */
    public boolean fromAWebPage() {
        Object client = parameters.get("clientBundleID");
        return client instanceof String && ((String) client).startsWith("com.apple.WebKit.");
    }

    /**
     * This request with the silence its sender asked for since: what a video is started
     * with when it is played again after its end.
     */
    PlaybackRequest muted(boolean muted) {
        Map<String, Object> changed = new LinkedHashMap<>(parameters);
        changed.put("muted", muted);
        return new PlaybackRequest(location, startFraction, startSeconds, rate, changed,
                selection, senderSession, senderDevice);
    }

    /** This request with the tracks its sender chose since: see {@link #selection}. */
    PlaybackRequest selected(MediaSelection chosen) {
        return new PlaybackRequest(location, startFraction, startSeconds, rate, parameters,
                chosen, senderSession, senderDevice);
    }

    /** A description suitable for journal messages. */
    @Override public String toString() {
        return "video request (" + MediaAddress.start(location) + ")";
    }
}
