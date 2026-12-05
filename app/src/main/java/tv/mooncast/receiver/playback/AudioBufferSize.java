package tv.mooncast.receiver.playback;

/**
 * How large the buffer of the audio output is made. Short, because what waits in it cannot be
 * taken back fast enough when the sender discards its sound; but no shorter than the platform
 * needs, and that need grows with the playing speed. An output opened with exactly the
 * minimum for normal speed refuses to play half a percent faster, and the drift of the
 * sender's clock could then only be corrected by cutting the sound.
 */
final class AudioBufferSize {
    /** What the app would like to keep in the output. */
    static final int WANTED_MS = 80;
    /** Room above the platform's minimum, well beyond what the fastest speed asks for. */
    private static final int ROOM_PERCENT = 5;

    private AudioBufferSize() {}

    /**
     * @param minimumBytes the smallest buffer the platform accepts at normal speed
     * @return the buffer size in bytes, a whole number of sample frames
     */
    static int bytes(int minimumBytes, int sampleRate, int channels) {
        int frameBytes = channels * 2;
        int wanted = sampleRate * WANTED_MS / 1000 * frameBytes;
        long withRoom = (long) minimumBytes * (100 + ROOM_PERCENT) / 100;
        long size = Math.max(wanted, withRoom);
        return (int) ((size + frameBytes - 1) / frameBytes * frameBytes);
    }
}
