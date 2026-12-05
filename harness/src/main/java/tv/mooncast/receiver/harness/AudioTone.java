package tv.mooncast.receiver.harness;

/**
 * The sound the test sender plays: a quiet 440 Hz tone, the same on both channels. Each sample
 * depends only on its position in the stream, so the frame found at a given position is known
 * without having kept what was sent.
 */
public final class AudioTone {
    /** The rate of the stream unless a sender is told another. */
    public static final int SAMPLE_RATE = 44_100;
    public static final int SAMPLES_PER_FRAME = 352;
    public static final int CHANNELS = 2;
    private static final double AMPLITUDE = 6_000;
    private static final double FREQUENCY = 440;

    private AudioTone() {}

    /** One frame starting at sample {@code position}: 16-bit big-endian, channels interleaved. */
    public static byte[] frame(long position) {
        return frame(position, SAMPLE_RATE);
    }

    /** As {@link #frame(long)}, for a stream of {@code sampleRate} samples a second: the same tone. */
    public static byte[] frame(long position, int sampleRate) {
        byte[] frame = new byte[SAMPLES_PER_FRAME * CHANNELS * 2];
        for (int i = 0; i < SAMPLES_PER_FRAME; i++) {
            // The phase is reduced before the sine so that large positions keep full precision.
            long sample = (position + i) % sampleRate;
            int value = (int) Math.round(
                    AMPLITUDE * Math.sin(2 * Math.PI * FREQUENCY * sample / sampleRate));
            for (int channel = 0; channel < CHANNELS; channel++) {
                int at = (i * CHANNELS + channel) * 2;
                frame[at] = (byte) (value >> 8);
                frame[at + 1] = (byte) value;
            }
        }
        return frame;
    }
}
