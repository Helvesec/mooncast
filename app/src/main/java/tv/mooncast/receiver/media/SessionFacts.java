package tv.mooncast.receiver.media;

import java.util.Objects;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.TrackInfo;

/**
 * What the media session of the device says of a video or a sound played from its
 * address, at one moment: what it does, where it is, how long it is, the title it
 * carries, and whether it may be moved. Immutable.
 *
 * <p>A session is not told where the video is four times a second. It is told a place
 * and a speed, and whoever reads it runs a clock from there. So it is told again when
 * what the video does changes, and when the video is no longer where that clock has it:
 * after a move, and after a wait for data that cost it time ({@link #news}).
 */
public final class SessionFacts {
    /**
     * How far the video may be from where a reader of the session has it before the
     * session is told again. A video that plays stays within some hundredths of a second
     * of a clock run from its last place; the shortest move a viewer makes is a jump of
     * a few seconds.
     */
    static final long SLIP_MS = 1_000;

    /** What the video does, as its sender is told. */
    public final PlaybackStatus status;
    public final long positionMs;
    /** The length of the video, or 0 for what has none. */
    public final long durationMs;
    /** The speed it plays at; 0 for a video that does not play now. */
    public final double speed;
    /** The title the media carries, or null: never its address. */
    public final String title;
    /** The artist the media is said to be by, or null: see {@link #namedAs}. */
    public final String artist;
    /**
     * A card of MoonCast names what plays ({@link #namedAs}): without a title, the session
     * says the words that card shows for it, not that it is unknown.
     */
    public final boolean named;
    /**
     * The name of the sender that card shows on its line of origin, "AirPlay · name", or
     * empty for a sender without one, where it shows "AirPlay"; null for what is not named.
     * Said under the title of what has no artist ({@link #saysOrigin}).
     */
    public final String origin;
    /**
     * The video may be moved: its player names a place a move may go to ({@link Moves}).
     * A session offers a move, a jump on and a jump back only for such a video: what it
     * offers is what a remote or an assistant shows it can do.
     */
    public final boolean moves;

    /**
     * @param appliedRate the last speed accepted by the player
     * @param durationMs 0 or less for what has no length
     */
    SessionFacts(PlaybackStatus status, long positionMs, long durationMs, double appliedRate,
            String title, boolean moves) {
        this(status, positionMs, durationMs, status == PlaybackStatus.PLAYING ? appliedRate : 0,
                title, null, moves, null);
    }

    /** @param origin null for what is not named by a card: see {@link #origin} */
    private SessionFacts(PlaybackStatus status, long positionMs, long durationMs, double speed,
            String title, String artist, boolean moves, String origin) {
        this.status = status;
        this.positionMs = Math.max(0, positionMs);
        this.durationMs = Math.max(0, durationMs);
        this.speed = speed;
        this.title = text(title);
        this.artist = text(artist);
        this.moves = moves;
        this.named = origin != null;
        this.origin = origin == null ? null : TrackInfo.clean(origin);
    }

    private static String text(String said) {
        return said == null || said.trim().isEmpty() ? null : said.trim();
    }

    /**
     * The same, named as the card of MoonCast that shows what plays names it: the clip heard
     * alone by the track the card of the music says, its title and its artist. The session
     * of the clip said no title nor artist, and the home screen of Google TV showed "Unknown"
     * above the card that named the track.
     *
     * @param sender the name of the sender the card shows, or null for none
     */
    SessionFacts namedAs(TrackInfo track, String sender) {
        return new SessionFacts(status, positionMs, durationMs, speed, track.title,
                track.artist, moves, sender == null ? "" : sender);
    }

    /** Keep the identity visible while the next clip is awaited, with no running clock. */
    SessionFacts waitingForClip() { return waitingForClip(false); }

    SessionFacts waitingForClip(boolean paused) {
        return new SessionFacts(paused ? PlaybackStatus.PAUSED : PlaybackStatus.LOADING,
                positionMs, durationMs, 0,
                title, artist, false, origin);
    }

    /**
     * Whether the line under the title is the line of origin the card shows, for what it
     * names without an artist: the home screen of Google TV said "MoonCast · Unknown" there,
     * under the card that named the sound.
     */
    boolean saysOrigin() {
        return named && artist == null;
    }

    /**
     * Whether a session must be told this.
     *
     * @param said what it was told last, or null when it was told nothing yet
     * @param elapsedMs how long ago
     */
    boolean news(SessionFacts said, long elapsedMs) {
        if (said == null || status != said.status || durationMs != said.durationMs
                || speed != said.speed || moves != said.moves
                || describedOtherwiseThan(said)) {
            return true;
        }
        long read = said.positionMs + Math.round(elapsedMs * said.speed);
        return Math.abs(positionMs - read) > SLIP_MS;
    }

    /** True when {@code said} carries another title, artist, length, or origin, or is not named. */
    boolean describedOtherwiseThan(SessionFacts said) {
        return said == null || durationMs != said.durationMs || named != said.named
                || !Objects.equals(title, said.title) || !Objects.equals(artist, said.artist)
                || !Objects.equals(origin, said.origin);
    }

    @Override public String toString() {
        return status + " at " + positionMs + " ms of "
                + (durationMs > 0 ? durationMs + " ms" : "no length") + ", speed " + speed
                + (moves ? "" : ", takes no move") + (title == null ? "" : ", \"" + title + "\"")
                + (artist == null ? "" : " by \"" + artist + "\"")
                + (named ? ", named from \"" + origin + "\"" : "");
    }
}
