package tv.mooncast.receiver.playback;

/**
 * The line of the log that tells how an audio output was opened: the buffer asked for and the
 * one given, the platform's minimum, and the mode Android chose for it. Android gives a
 * streaming track of media its deep buffer, a longer latency and fewer wake-ups, on its own
 * when the buffer asked for holds 100 ms or more; the line says on which side of that the
 * device is, for the sound of a mirrored screen as for music.
 */
final class AudioOutputOpening {
    /** From this buffer on, Android may give a streaming track of media its deep buffer. */
    static final int DEEP_BUFFER_FROM_MS = 100;

    private AudioOutputOpening() {}

    /**
     * @param askedBytes the buffer asked for
     * @param minimumBytes the smallest buffer the platform accepts at normal speed
     * @param givenFrames the buffer the track has, in frames
     * @param mode the performance mode the track was given, as Android names it
     */
    static String describe(int askedBytes, int minimumBytes, int givenFrames, String mode,
            int sampleRate, int channels) {
        int frameBytes = channels * 2;
        long askedFrames = askedBytes / frameBytes;
        return "Audio output opened: buffer of " + millis(askedFrames, sampleRate)
                + " ms asked (" + askedBytes + " bytes), " + millis(givenFrames, sampleRate)
                + " ms given, platform minimum " + millis(minimumBytes / frameBytes, sampleRate)
                + " ms, performance mode " + mode
                + (deepEnough(askedFrames, sampleRate) ? "; enough for the deep buffer" : "");
    }

    /**
     * Whether that many frames hold {@link #DEEP_BUFFER_FROM_MS} or more, to the frame: a
     * buffer just short of it, written as that many milliseconds once rounded, is not.
     */
    private static boolean deepEnough(long frames, int sampleRate) {
        return frames * 1000 >= (long) DEEP_BUFFER_FROM_MS * sampleRate;
    }

    private static long millis(long frames, int sampleRate) {
        return Math.round(frames * 1000.0 / sampleRate);
    }
}
