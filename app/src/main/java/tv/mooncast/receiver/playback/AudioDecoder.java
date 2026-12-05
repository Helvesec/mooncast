package tv.mooncast.receiver.playback;

/**
 * Turns the frames of one audio stream into interleaved 16-bit samples. One instance serves
 * one stream and is used from a single thread.
 *
 * <p>A decoder may answer a frame later than it was given, or not at all; the tag given with a
 * frame comes back with its samples so that the caller knows what they are.
 */
public interface AudioDecoder {
    interface Output {
        /** Samples decoded from the frame that was given with {@code tag}. */
        void onPcm(long tag, short[] interleaved);
    }

    /** Tags must increase from one frame to the next. */
    void decode(byte[] frame, long tag, Output output) throws AudioDecoderException;

    /**
     * No frame follows for now: the stream has ended, or it pauses. Gives the samples of the
     * frames taken so far that are still inside, and stays ready for the frames of what
     * comes next. A decoder that answers each frame before {@link #decode} returns has
     * nothing left to give.
     */
    default void finish(Output output) throws AudioDecoderException {}

    /** Forgets what is in flight: the sender discarded what it had sent. */
    void reset();

    void release();
}
