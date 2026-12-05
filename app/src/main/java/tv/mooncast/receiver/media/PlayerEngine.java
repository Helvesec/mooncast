package tv.mooncast.receiver.media;

/**
 * Which player plays the videos and sounds a sender hands over by their address. The app
 * has two, behind the same orders and reports ({@link PlatformPlayer}).
 */
public enum PlayerEngine {
    /**
     * media3 (ExoPlayer), a library the app carries: the rule since 15 November 2026.
     * Measured that day with an iPhone, the player of the platform refused a live stream
     * in fragmented MP4 pieces outright, stopped one in MPEG-TS pieces after 28 s, and
     * lost the pictures of a video when its quality changed.
     */
    MEDIA3("media3"),
    /**
     * The player of the platform, {@code android.media.MediaPlayer}: what played every
     * video before, kept for a bench that compares the two.
     */
    PLATFORM("the player of the platform");

    /** What plays unless a bench asks for the other. */
    public static final PlayerEngine BY_RULE = MEDIA3;

    private final String words;

    PlayerEngine(String words) {
        this.words = words;
    }

    /** The engine a bench names: "media3" or "platform"; null for any other word. */
    public static PlayerEngine named(String name) {
        if ("media3".equals(name)) return MEDIA3;
        if ("platform".equals(name)) return PLATFORM;
        return null;
    }

    /** For the log. */
    @Override public String toString() { return words; }
}
