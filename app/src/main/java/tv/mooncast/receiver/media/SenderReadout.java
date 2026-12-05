package tv.mooncast.receiver.media;

import tv.mooncast.receiver.airplay.PlaybackState;

/**
 * What a sender reads when it asks where its video is. The answer must come at once, from
 * the thread of the request, while the player lives on the main thread and reports there:
 * this keeps the last state the player gave, and what was asked of it since.
 *
 * <p>Safari reads the state a few milliseconds after it asked for a video and a millisecond
 * or two after each move it asks for, and runs a clock of its own from the position it reads
 * then. So the position read is where the video is going, not where the player still is:
 * the start position from the moment the video is asked for, the position of a move from
 * the moment it is asked for.
 *
 * <p>Each video asked for gets a number, and a player reports under the number of its
 * video. A video replaces the one before without a stop in between, and the player of the
 * old one is still there, and is released, after the sender was answered for the new one:
 * whatever comes under an old number is news of a video the sender no longer asks about.
 *
 * <p>Thread-safe: asked from the threads of the receiver core, fed from the main thread.
 */
public final class SenderReadout {
    private PlaybackState state = PlaybackState.NOT_READY;
    /** The number of the video last asked for; 0 before the first. */
    private int video;
    /** A move the sender asked for and the player has not taken up, in seconds, or NaN. */
    private double moveTo = Double.NaN;
    /** How many times the video last asked for was read while it was not ready. */
    private int loadingReads;

    /**
     * A sender asks for a video. Before any player exists it reads "not ready", with no
     * duration, and already the position the video will start at. This holds until the
     * player of this video reports, whatever becomes of the video before meanwhile.
     *
     * @return the number of this video, to report under
     */
    public synchronized int videoAsked(double startSeconds, double startFraction) {
        video++;
        moveTo = Double.NaN;
        loadingReads = 0;
        state = PlaybackState.builder()
                .position(StartPosition.millis(startSeconds, startFraction, -1) / 1000.0)
                .build();
        return video;
    }

    /** The sender asks for a move, which the player takes up later on its own thread. */
    public synchronized void moveAsked(double positionSeconds) {
        moveTo = positionSeconds;
    }

    /**
     * The move to {@code positionSeconds} was handed to the player of video {@code number},
     * which states where it goes from now on. A sender that drags its progress bar asks
     * for moves faster than the main thread hands them over: a later one still on its way
     * stays what is read. Its state is taken here and now, in one step with the end of the wait:
     * a player that still loads only keeps the move for later and reports nothing of it,
     * and the sender would read the position from before the move until the next report.
     *
     * @param now the state of the player once it has the move, or null when no player was
     *        there to take it
     */
    public synchronized void moveHanded(int number, double positionSeconds,
            PlaybackState now) {
        if (now != null && number == video) state = now;
        if (Double.compare(moveTo, positionSeconds) == 0) moveTo = Double.NaN;
    }

    /** The player of video {@code number} reports where it is. */
    public synchronized void reported(int number, PlaybackState now) {
        if (number == video) state = now;
    }

    /** The player of video {@code number} is gone: stopped, ended, failed or replaced. */
    public synchronized void videoGone(int number) {
        if (number == video) state = PlaybackState.NOT_READY;
    }

    /**
     * The sender reads the state. A reading that finds the video not ready is counted for
     * that video: it is what the receiver knows of what its sender has seen of the
     * loading, and goes into the log with the end of the held start ({@link StartHold}).
     */
    public synchronized PlaybackState read() {
        PlaybackState read = Double.isNaN(moveTo) ? state : state.at(moveTo);
        if (video > 0 && !read.readyToPlay) loadingReads++;
        return read;
    }

    /**
     * How many times the sender has read video {@code number} as one that still loads:
     * not ready, from the moment it was asked for, before any player existed. It reads the
     * state within a few milliseconds of its request, which is sooner than the main
     * thread may have made the player; that reading counts. 0 for a video that is no
     * longer the last asked for.
     */
    public synchronized int loadingReads(int number) {
        return number == video ? loadingReads : 0;
    }
}
