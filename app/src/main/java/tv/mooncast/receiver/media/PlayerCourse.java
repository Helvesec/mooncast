package tv.mooncast.receiver.media;

/**
 * What the states of a media3 player mean for a video played from its address, said as
 * the reports a {@link PlatformPlayer} owes. media3 has four states and tells when it
 * goes from one to another; the rules of a video want to hear that it is loaded, that a
 * move is done, that the player waits for data or has it again, and that the video
 * ended. This turns the first into the second, and knows nothing of media3 itself, so it
 * is tested without one.
 *
 * <p>How each report is made:
 * <ul>
 * <li>loaded: the first time the player is ready, which is when it knows the length of
 * the video and has enough of it to play; a video that ends before it was ever ready is
 * loaded then;</li>
 * <li>a move done: the next time the player is ready, or at the end, after a move was
 * asked. media3 has no report of its own for it, and says "moved" at once when asked,
 * before anything is there to show;</li>
 * <li>waiting for data and having it again: buffering and ready, once the video is
 * loaded. Every move makes media3 buffer, for a few milliseconds when what it moves to is
 * loaded already; that is no wait for data, and the player of the platform said nothing
 * of it, so a video that plays is not said to wait while it moves. A move that is still
 * not done after {@link #MOVE_IN_SILENCE_MS} is a wait like any other
 * ({@link #moveTakesLong});</li>
 * <li>loading again what it gave up ({@link #loadsAgain}): a wait for data, until the
 * player is ready again;</li>
 * <li>the first picture: once, the first time a picture is drawn;</li>
 * <li>pictures or a sound that no decoder of the device takes: once each. media3 leaves
 * such a track out and plays the rest without a word, which for pictures is a sound over
 * a black screen that its sender believes to be a video. A track of a file that media3
 * has no reader for is left out the same way, and media3 does not even name it: it is
 * known by the index of the file ({@link #leftOut}).</li>
 * </ul>
 *
 * <p>Not thread-safe: called on the one thread the player reports on.
 */
final class PlayerCourse {
    /** The four states of a media3 player. */
    enum State { IDLE, BUFFERING, READY, ENDED }

    /**
     * How long a move may take before the video is said to wait for data. Measured on
     * the bench: a move within what is loaded is done in 20 to 150 ms.
     */
    static final long MOVE_IN_SILENCE_MS = 500;

    private final PlatformPlayer.Reports reports;
    private boolean loaded;
    /** The player buffers. */
    private boolean buffering;
    /** The video was said to wait for data. */
    private boolean waiting;
    /** A move was asked for and has not been reported done. */
    private boolean moving;
    private boolean pictureDrawn;
    private boolean picturesRefused;
    private boolean soundRefused;
    /** The quality of the pictures last decoded, or null before any. */
    private String quality;
    /** Nothing more is reported: the player was released. */
    private boolean closed;

    PlayerCourse(PlatformPlayer.Reports reports) {
        this.reports = reports;
    }

    boolean isLoaded() { return loaded; }

    /**
     * The player was told to move. Whoever tells it calls {@link #moveTakesLong} after
     * {@link #MOVE_IN_SILENCE_MS}, counted from the last move asked.
     */
    void moveAsked() { moving = true; }

    /** The time a move may take in silence has passed since the last one was asked. */
    void moveTakesLong() {
        if (!closed && moving && buffering) stalled();
    }

    private void stalled() {
        if (!loaded || waiting) return;
        waiting = true;
        reports.onNews(PlayerNews.STALLED, "media3 buffers");
    }

    /**
     * The player loads again, from where it stands, the video it gave up. It waits for
     * data from here, whatever it was doing when it gave up, and is said to: the news
     * that it has data again then follows the first time it is ready, which is how
     * whoever told it to load again learns that it did.
     */
    void loadsAgain() {
        if (closed || !loaded) return;
        buffering = true;
        stalled();
    }

    /** The player is released; what it still says is news of nothing. */
    void close() { closed = true; }

    /**
     * The player went to another state.
     *
     * @param durationMs the length of the video as the player knows it now, 0 or less
     *        when it knows none
     * @param width the width of the pictures as shown, 0 when there are none
     */
    void state(State now, long durationMs, int width, int height) {
        if (closed || now == State.IDLE) return;
        buffering = now == State.BUFFERING;
        if (buffering) {
            if (!moving) stalled();
            return;
        }
        if (!loaded) {
            loaded = true;
            reports.onLoaded(durationMs, width, height);
            // A video that is told to move to where it starts, as it hears that it is
            // loaded, is in this state no longer: the next one tells where it got to.
            if (!closed && !moving && now == State.ENDED) reports.onEnd();
            return;
        }
        if (waiting) {
            waiting = false;
            reports.onNews(PlayerNews.RESUMED, "media3 has data again");
        }
        if (!closed && moving) {
            moving = false;
            reports.onMoved();
            // Told to move again as it heard of this one: the same holds.
            if (moving) return;
        }
        if (!closed && now == State.ENDED) reports.onEnd();
    }

    /** A picture was drawn on the screen. */
    void pictureDrawn() {
        if (closed || pictureDrawn) return;
        pictureDrawn = true;
        reports.onNews(PlayerNews.FIRST_PICTURE, "media3 drew a first picture");
    }

    /**
     * The player chose what it plays of the video.
     *
     * @param picturesLeftOut what the pictures are, when the video has some and the
     *        player plays none of them; null otherwise
     * @param soundLeftOut the same for the sound
     */
    void chosen(String picturesLeftOut, String soundLeftOut) {
        if (!closed && soundLeftOut != null && !soundRefused) {
            soundRefused = true;
            reports.onNews(PlayerNews.NO_SOUND, "media3 plays none of " + soundLeftOut);
        }
        if (!closed && picturesLeftOut != null && !picturesRefused) {
            picturesRefused = true;
            reports.onNews(PlayerNews.NO_PICTURE, "media3 plays none of " + picturesLeftOut);
        }
    }

    /**
     * What is left out of the pictures of a video, or of its sound, in the words
     * {@link #chosen} is told; null when nothing is.
     *
     * @param kind "its pictures" or "its sound"
     * @param unplayed what media3 says the tracks of that kind are when it read some and
     *        plays none of them; null otherwise
     * @param read true when media3 read a track of that kind in the video
     * @param inFile how the index of the file says its track of that kind is coded; null
     *        when it describes none, or when the video is no file with such an index
     * @return {@code unplayed}; or, for a track the file describes and media3 did not
     *         read, what that track is
     */
    static String leftOut(String kind, String unplayed, boolean read, String inFile) {
        if (unplayed != null) return unplayed;
        if (read || inFile == null) return null;
        return kind + ", a track its file describes as " + inFile
                + " and media3 has no reader for";
    }

    /**
     * The player starts decoding pictures of a quality.
     *
     * @param what that quality, in words fit for the log
     */
    void quality(String what) {
        if (closed || what.equals(quality)) return;
        // The first is what the video starts with; only a change after it is news.
        boolean changed = quality != null;
        quality = what;
        if (changed) reports.onNews(PlayerNews.QUALITY, what);
    }

    /**
     * The size of pictures as they are shown, from how they are coded: the width times
     * the shape of their points, and the two swapped for a picture coded on its side.
     *
     * @param pointShape the width of a point of the picture over its height; 1 for square
     * @param turn the degrees the picture is turned by when shown: 0, 90, 180 or 270
     * @return the width and the height, both 0 when there is no picture
     */
    static int[] shown(int width, int height, float pointShape, int turn) {
        if (width <= 0 || height <= 0) return new int[] {0, 0};
        int wide = pointShape > 0 && pointShape != 1 ? Math.round(width * pointShape) : width;
        return turn == 90 || turn == 270 ? new int[] {height, wide} : new int[] {wide, height};
    }

    /**
     * True when the decoder that decodes pictures of one size may go on with pictures of
     * another, as the quality of a live stream changes; false when a new decoder must be
     * set up for them. media3 keeps a decoder that says it adapts, and that is what a
     * decoder of a television is tested for before it may say so. The decoder of the
     * Android emulator says it adapts and does not. Measured on the bench with a stream
     * that went from 1280x720 to 416x234: it went on without a word of the new size, and
     * the small pictures were drawn in a corner of the last large one. It is known by its
     * name, which holds "goldfish", the name of the emulator's own hardware.
     */
    static boolean decoderGoesOn(String decoder, int width, int height, int nextWidth,
            int nextHeight) {
        return !decoder.contains("goldfish") || (width == nextWidth && height == nextHeight);
    }

    /**
     * The width or the height a decoder is told for pictures whose file gives
     * {@code size}: an odd one is told as the even one above it. No picture with colour
     * at half the width and height is coded on an odd size; a file that gives one
     * describes pictures coded on the even size above, which the decoder reads in their
     * stream whatever it was told. Measured: the video an iPhone handed over as 853 wide
     * was coded 854 wide, and the decoder of the emulator refuses to be set up for 853.
     */
    static int forDecoder(int size) {
        return size > 0 && size % 2 == 1 ? size + 1 : size;
    }
}
