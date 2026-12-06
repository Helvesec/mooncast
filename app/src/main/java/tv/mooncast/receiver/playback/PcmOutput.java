package tv.mooncast.receiver.playback;

/**
 * The sound output one audio stream is written to, as {@link AudioPlayback} needs it: samples
 * go in, and the output tells how far it got with them. Except for gain changes, used from
 * the player thread.
 *
 * <p>Frames are counted from the opening of the output, or from the last time it was emptied
 * or replaced.
 */
interface PcmOutput {
    /** Answer of {@link #write} when the device behind the output went away. */
    int LOST = -1;

    /** A frame the output has presented, and the instant it did. */
    final class Presentation {
        long frame;
        /** A {@link System#nanoTime()} value. */
        long nanoTime;
    }

    /**
     * Writes interleaved 16-bit samples, waiting a short while for room in the output and
     * never longer: an output that stopped playing must not keep its writer for ever.
     *
     * @return how many samples were taken; zero when the output made no room in that while;
     *         or {@link #LOST}
     * @throws AudioOutputException when the output refuses the samples
     */
    int write(short[] samples, int offset, int count) throws AudioOutputException;

    /**
     * How long the last {@link #write} waited for room before it returned; zero when there
     * was room at once.
     */
    default long writeWaitNs() {
        return 0;
    }

    /** Replaces an output that was lost by a new one, at normal speed and the same gain. */
    void reopen() throws AudioOutputException;

    /** Frames the output has taken out of its buffer so far. */
    long consumedFrames();

    /** Fills {@code into} with the latest report of the output; false when it has none yet. */
    boolean presentation(Presentation into);

    /**
     * Plays {@code factor} times faster than the sample rate says.
     *
     * @return false when this output cannot change speed
     */
    boolean setSpeed(double factor);

    /** Applies gain to the queued audio as well. May run concurrently with playback or reopening. */
    void setGain(float gain);

    /** Drops what is waiting to be played. */
    void discard();

    /** How many times the output had nothing to play, since it was opened. */
    int underruns();

    void release();
}
