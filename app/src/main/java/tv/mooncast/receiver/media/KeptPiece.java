package tv.mooncast.receiver.media;

/**
 * The piece of a stream that is still being made at which its player stood when it gave
 * the stream up for want of its network, and where that piece is in the playlist the
 * player reads once it loads the stream again. It knows nothing of media3, so it is
 * tested without one.
 *
 * <p>The place media3 keeps through a failure is counted from the start of the playlist
 * it had read, and means another piece in the one it reads next when the stream has
 * dropped pieces meanwhile ({@link StreamClock#loadsAgain}). The number of a piece does
 * not change for as long as the stream lasts: a playlist says the number of its first
 * piece, and each piece after it is one more. So the piece the player stood at is looked
 * for by its number:
 * <ul>
 * <li>a stream that still lists it goes on at that piece, as far into it as the player
 * was: nothing of the video is passed over, whether the playlist keeps every piece it
 * ever listed or only dropped fewer than the wait lasted;</li>
 * <li>a stream that lists it no longer, or one that was started anew and has not come
 * to that number, goes on from where the stream is now.</li>
 * </ul>
 * Immutable.
 */
final class KeptPiece {
    /** The number of the piece in its stream. */
    private final long number;
    /** How far into the piece the player was. */
    private final long intoMs;
    /**
     * The playlist said that it keeps every piece it lists until the stream ends: the
     * place the player has is then the same in whatever is read next.
     */
    final boolean listedForGood;

    private KeptPiece(long number, long intoMs, boolean listedForGood) {
        this.number = number;
        this.intoMs = intoMs;
        this.listedForGood = listedForGood;
    }

    /**
     * The piece a player stands at.
     *
     * @param first the number of the first piece of the playlist the player read last
     * @param startsMs where each of its pieces starts, counted from the start of the
     *     first, and after them where the last one ends
     * @param inWindowMs where the player stands, counted the same way
     * @param listedForGood the playlist says that it drops no piece
     * @return null when the player stands at no piece of the playlist: before the first,
     *     which the stream has dropped, or in a playlist that lists none
     */
    static KeptPiece at(long first, long[] startsMs, long inWindowMs, boolean listedForGood) {
        if (startsMs.length < 2 || inWindowMs < startsMs[0]) return null;
        // A player that played all there was stands at the end of the last piece.
        int piece = startsMs.length - 2;
        while (piece > 0 && startsMs[piece] > inWindowMs) piece--;
        return new KeptPiece(first + piece, inWindowMs - startsMs[piece], listedForGood);
    }

    /**
     * Where the piece is in a playlist read later, as far into it as the player was.
     *
     * @param first the number of the first piece of that playlist
     * @param startsMs where each of its pieces starts and where the last one ends, as
     *     for {@link #at}
     * @return the place to go on from, counted from the start of its first piece and
     *     never after the end of its last; less than 0 when the playlist does not list
     *     the piece
     */
    long in(long first, long[] startsMs) {
        long piece = number - first;
        if (piece < 0 || piece > startsMs.length - 2) return -1;
        return Math.min(startsMs[(int) piece] + intoMs, startsMs[startsMs.length - 1]);
    }
}
