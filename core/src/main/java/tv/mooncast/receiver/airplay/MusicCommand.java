package tv.mooncast.receiver.airplay;

/**
 * A viewer's request to the sender; never a prediction of its playback position or state.
 * The transport requests are constants, compared by identity. A request to move the track
 * names the position it asks for ({@link #position}); the sender's next progress report alone
 * says whether, and where, it moved.
 */
public final class MusicCommand {
    public static final MusicCommand PLAY = new MusicCommand("PLAY", "play", -1);
    public static final MusicCommand PAUSE = new MusicCommand("PAUSE", "pause", -1);
    public static final MusicCommand PLAY_PAUSE =
            new MusicCommand("PLAY_PAUSE", "playpause", -1);
    public static final MusicCommand NEXT = new MusicCommand("NEXT", "nextitem", -1);
    public static final MusicCommand PREVIOUS = new MusicCommand("PREVIOUS", "previtem", -1);

    public enum Result {
        /** A transport control was accepted; for a position, reserved for confirmed movement. */
        ACCEPTED,
        /** A position request was acknowledged; only subsequent progress can prove movement. */
        ACKNOWLEDGED,
        /** A newer position replaced this request before it was sent. */
        SUPERSEDED,
        UNAVAILABLE, REJECTED, TIMED_OUT, BUSY, CLOSED
    }

    private final String name;
    private final String request;
    private final long positionMs;

    private MusicCommand(String name, String request, long positionMs) {
        this.name = name;
        this.request = request;
        this.positionMs = positionMs;
    }

    /**
     * Asks the sender to play from {@code positionMs} over its event connection, or DACP's
     * playing-time property when no event connection exists. An acknowledgement alone does
     * not say whether the sender application moved.
     */
    public static MusicCommand position(long positionMs) {
        if (positionMs < 0) throw new IllegalArgumentException("Negative track position");
        return new MusicCommand("POSITION", "setproperty?dacp.playingtime=" + positionMs,
                positionMs);
    }

    /** Whether this asks the sender to move its track rather than to change its playback. */
    public boolean movesPosition() {
        return positionMs >= 0;
    }

    /** The position asked for, or -1 for a transport request. */
    public long positionMs() {
        return positionMs;
    }

    /** The request under {@code /ctrl-int/1/}, with its query. */
    String request() {
        return request;
    }

    @Override public boolean equals(Object other) {
        return other instanceof MusicCommand command && request.equals(command.request);
    }

    @Override public int hashCode() {
        return request.hashCode();
    }

    /** The name the journal gives the request; a move adds its position in milliseconds. */
    @Override public String toString() {
        return positionMs < 0 ? name : name + " " + positionMs + " ms";
    }
}
