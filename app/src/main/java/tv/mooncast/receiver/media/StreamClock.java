package tv.mooncast.receiver.media;

/**
 * Where a video is and how long it is, as its sender reads them, from what media3 says
 * of its player. For a file, and for a stream that is whole, the two are the same. For
 * a stream that is still being made they are not, and this is the rule that turns one
 * into the other. It knows nothing of media3 itself, so it is tested without one.
 *
 * <p>media3 counts the position from the start of what the playlist of the stream
 * holds now, its window, and that start moves on each time a piece leaves the
 * playlist. Read that way a stream that plays stands at the same few seconds for ever,
 * one that is paused goes backwards and below zero, and its length is that of the
 * window. Measured on the bench with a stream of five pieces of 2 s: "duration
 * 10.000 s", a position its sender read as 2.5, 1.5, 2.5 for 45 s, and 0.0 during and
 * after a pause. The player of the platform gave such a stream no length and a
 * position that gained a second a second.
 *
 * <p>So, for every video:
 * <ul>
 * <li>the position told is counted from the start of the first window the player
 * loaded, by adding where the window now starts: it gains a second a second while the
 * stream plays and stands still while it is paused. For a file the window starts at 0
 * and never moves;</li>
 * <li>a stream that is still being made has no length;</li>
 * <li>a position asked for is the same count, taken back to the window and kept within
 * it: nothing before the window is left to play, nothing after it is made yet. The
 * edges of the window are said in that count as well ({@link #counted}), for whoever
 * works out a move before asking for it;</li>
 * <li>a player that was paused, or without data, for longer than the stream keeps its
 * pieces has nothing left to go on with, and starts the stream again from where the
 * stream is now ({@link #startsAgain}). The count of the new start is another one;
 * the position told stands still meanwhile and goes on from where it was once the
 * player has a place in the stream again ({@link #found}): it never goes back.</li>
 * <li>a player told to load again a stream that is still being made, after it gave it
 * up for want of its network, starts it again in the same way ({@link #loadsAgain}),
 * wherever it then goes on: at the piece it stood at or from where the stream is now,
 * which is the rule of {@link StreamReload}.</li>
 * </ul>
 *
 * <p>Not thread-safe: called on the one thread the player reports on.
 */
final class StreamClock {
    /** Added to the place media3 gives, after the player started the stream again. */
    private long carriedMs;
    /** The position last worked out. */
    private long lastMs;
    /** The player starts the stream again and has no place in it yet. */
    private boolean lost;

    /**
     * The length to tell for a video.
     *
     * @param durationMs the length media3 gives, 0 or less when it gives none
     * @param stillMade the video is a stream whose playlist still changes
     */
    static long length(long durationMs, boolean stillMade) {
        return stillMade ? 0 : durationMs;
    }

    /**
     * The position to tell.
     *
     * @param inWindowMs where media3 says the player is, counted from the window's start
     * @param windowStartMs where the window starts, counted from the start of the first
     *        window the player loaded; 0 for a file
     */
    long told(long inWindowMs, long windowStartMs) {
        lastMs = counted(inWindowMs, windowStartMs);
        return lastMs;
    }

    /**
     * A place in the window, counted as the position told: what a player that moved
     * there would be read at. It is how the edges of what a stream keeps are said in
     * the count of its sender. While the player has no place in the stream, every place
     * is the one last told: there is nowhere to move.
     */
    long counted(long inWindowMs, long windowStartMs) {
        return lost ? lastMs : inWindowMs + windowStartMs + carriedMs;
    }

    /**
     * The latest place a move may go to, counted as the position told: the end of what
     * has one, the place where a stream that is still being made is played live. -1
     * when a move may go nowhere: media3 gives no such place, or says that it does not
     * move in the video. It moves by an index of the pictures a move may land on, and a
     * file may come without one: FLV that lists no key frames, MP4 in fragments that
     * names none of them, Matroska without cues. Every move in such a file is taken
     * back to its beginning. Measured on the bench with a copy of a clip of 45 s in
     * FLV: told to move from 14.9 s to 24.9 s, it played from 0 s again.
     *
     * @param moves media3 says that it moves in the window
     * @param inWindowMs that place, counted from the window's start; less than 0 when
     *        media3 gives none
     */
    long latest(boolean moves, long inWindowMs, long windowStartMs) {
        return moves && inWindowMs >= 0 ? counted(inWindowMs, windowStartMs) : -1;
    }

    /**
     * Where media3 must be told to move for a position its sender asked for.
     *
     * @param windowLengthMs the length of the window, 0 or less when media3 gives none
     */
    long inWindow(long toldMs, long windowStartMs, long windowLengthMs) {
        long place = Math.max(0, toldMs - carriedMs - windowStartMs);
        return windowLengthMs > 0 ? Math.min(place, windowLengthMs) : place;
    }

    /** True from {@link #startsAgain} until {@link #found}. */
    boolean isLost() { return lost; }

    /**
     * The player starts the stream again from where the stream is now. Given where
     * media3 said it was when it stopped.
     */
    void startsAgain(long inWindowMs, long windowStartMs) {
        told(inWindowMs, windowStartMs);
        lost = true;
    }

    /**
     * The player is told to load again the video it gave up
     * ({@link PlatformPlayer#loadAgain}), from where media3 said it was. A file, and a
     * stream that is whole, are loaded from that place and nothing changes here. A
     * stream that is still being made is counted anew, as one whose piece is gone
     * ({@link #startsAgain}): media3 counts the window it loads then from its own
     * start, whatever the stream made before, and the place the player had in the old
     * window is another one in the new, unless the stream drops no piece. Measured on the
     * bench with a stream of three pieces of 4 s left 30 s without its server and
     * loaded again from its place: read at 26.9 s all through the wait, then at 10.9 s,
     * and played one second from the last piece made, out of data at each piece.
     *
     * @param stillMade the video is a stream whose playlist still changes
     * @return true when the count starts again, and the place the player kept may be
     *     another one in what it loads
     */
    boolean loadsAgain(boolean stillMade, long inWindowMs, long windowStartMs) {
        if (!stillMade) return false;
        startsAgain(inWindowMs, windowStartMs);
        return true;
    }

    /** The player is ready: after it started the stream again, it has a place in it. */
    void found(long inWindowMs, long windowStartMs) {
        if (!lost) return;
        lost = false;
        carriedMs = lastMs - (inWindowMs + windowStartMs);
    }
}
