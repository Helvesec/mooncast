package tv.mooncast.receiver.media;

/**
 * Where a video goes on when its player is told to load again what it gave up for want
 * of its network ({@link PlatformPlayer#loadAgain}): what media3 is told before it is
 * prepared again, and once it has read the playlist of a stream anew. media3 is behind
 * {@link Stream}, so that an order which no longer reaches it fails a test and not only
 * a trial on a device.
 *
 * <ul>
 * <li>A file, and a stream that is whole, are loaded from the place media3 kept:
 * nothing is told.</li>
 * <li>A stream that is still being made, whose playlist says that it drops no piece,
 * is loaded from that place as well: it means the same piece in whatever is read
 * next. Measured on the bench with such a stream watched 46.9 s in while the stream
 * was at 2 min 20 s: sent to where the stream was after 35 s without its server, its
 * viewer was shown 2 min 35 s for the 50.9 s its sender read.</li>
 * <li>Any other stream that is still being made is sent to where the stream is now
 * before it is loaded: the place media3 kept means another piece in the playlist read
 * next, or none ({@link StreamClock#loadsAgain}).</li>
 * <li>Once that playlist is read, a stream that still lists the piece its player stood
 * at goes on at that piece, and one that does not from where the stream is now
 * ({@link KeptPiece}). One that fails again before it is ready still stands at that
 * piece, and is loaded again as at the first failure.</li>
 * </ul>
 * Either way the position told never goes back: that is the rule of {@link StreamClock}.
 *
 * <p>Not thread-safe: called on the one thread the player reports on.
 */
final class StreamReload {
    /** media3, as far as loading a video again asks and orders it. */
    interface Stream {
        /** True for a stream whose playlist still changes. */
        boolean stillMade();

        /** Where the player is, counted from the start of the playlist it read last. */
        long inWindowMs();

        /** Where that playlist starts: see {@link StreamClock#told}. */
        long windowStartMs();

        /** The playlist read last, or null for what has none that lists pieces. */
        Listed listed();

        /** Moves to where the stream is played live. */
        void toLive();

        /** Moves to a place counted as {@link #inWindowMs}. */
        void to(long inWindowMs);

        /** One line for the log of what was decided. */
        void say(String decided);
    }

    /** A playlist, as {@link KeptPiece} reads one. */
    static final class Listed {
        /** What media3 made of one reading of the playlist: the same for the same reading. */
        final Object read;
        final long first;
        final long[] startsMs;
        final boolean forGood;

        /**
         * @param first the number of its first piece
         * @param startsMs where each piece starts, counted from the start of the first,
         *     and after them where the last one ends
         * @param forGood the playlist says that it keeps every piece until the stream ends
         */
        Listed(Object read, long first, long[] startsMs, boolean forGood) {
            this.read = read;
            this.first = first;
            this.startsMs = startsMs;
            this.forGood = forGood;
        }
    }

    private final StreamClock clock;
    private final Stream stream;
    /** The piece the player stood at, until the playlist is read anew; null otherwise. */
    private KeptPiece kept;
    /** The reading {@link #kept} was found in, which is not the one waited for. */
    private Object readBefore;
    /**
     * The playlist read anew still listed the piece, and the player was left at it: it
     * stands at a piece again, though it has no place in the stream until it is ready.
     */
    private boolean backAtPiece;

    StreamReload(StreamClock clock, Stream stream) {
        this.clock = clock;
        this.stream = stream;
    }

    /** The player is told to load again, and is prepared again right after this. */
    void again() {
        boolean wasLost = clock.isLost();
        long place = stream.inWindowMs();
        if (!clock.loadsAgain(stream.stillMade(), place, stream.windowStartMs())) return;
        // A player that fails again before it is ready, once it was left at its piece,
        // still stands at that piece: the network may come back for its playlist first.
        if (!wasLost || backAtPiece) {
            backAtPiece = false;
            Listed had = stream.listed();
            kept = had == null ? null
                    : KeptPiece.at(had.first, had.startsMs, place, had.forGood);
            readBefore = had == null ? null : had.read;
        }
        // Told at each try: a player that failed again has not moved yet.
        if (kept == null || !kept.listedForGood) stream.toLive();
        if (!wasLost && kept == null) {
            stream.say("its stream is still being made, and it stood at no piece its "
                    + "playlist lists; it is loaded again from where the stream is now");
        }
    }

    /** media3 has a playlist to tell of: the one it had, or one it has just read. */
    void listed() {
        if (kept == null) return;
        Listed now = stream.listed();
        if (now == null || now.read == readBefore) return;
        long place = kept.in(now.first, now.startsMs);
        boolean atLive = !kept.listedForGood;
        forget();
        if (place < 0) {
            if (!atLive) stream.toLive();
            stream.say("its stream no longer lists the piece it stood at; it is loaded "
                    + "again from where the stream is now");
        } else {
            if (atLive || place != stream.inWindowMs()) stream.to(place);
            backAtPiece = true;
            stream.say("its stream still lists the piece it stood at; it goes on from there");
        }
    }

    /**
     * The player is ready: it has a place in the stream again
     * ({@link StreamClock#found}), and a playlist read from now on moves it nowhere.
     */
    void ready() {
        forget();
        clock.found(stream.inWindowMs(), stream.windowStartMs());
    }

    private void forget() {
        kept = null;
        readBefore = null;
        backAtPiece = false;
    }
}
