package tv.mooncast.receiver.harness;

/**
 * The encodings the test sender can announce for its sound, each with what a sender writes
 * for it in the stream's SETUP. All are 16-bit stereo, at 44100 Hz or at 48000 Hz.
 */
public enum SenderAudioFormat {
    /** Uncompressed samples; no real sender was seen to choose it, the tests do. */
    PCM(1, 1L << 11, 1L << 15, 352, true),
    /** Apple Lossless: what a Mac or a phone sends when it plays sound alone. */
    ALAC(2, 1L << 18, 1L << 20, 352, true),
    /**
     * AAC-LC. No real sender was seen to choose it; the receiver says it takes it. The
     * sender has no encoder for it, so it can only pass on frames encoded elsewhere.
     */
    AAC_LC(4, 1L << 22, 1L << 23, 1024, false),
    /**
     * AAC-ELD: the sound of a mirrored screen. The sender has no encoder for it, so it can
     * only pass on frames encoded elsewhere, those of a recorded session.
     */
    AAC_ELD(8, 1L << 24, 1L << 25, 480, false);

    /** The two sample rates a format can be announced at. */
    public static final int RATE_44100 = 44_100;
    public static final int RATE_48000 = 48_000;

    /** The {@code ct} field of the stream's SETUP. */
    final long compression;
    private final long bitAt44100;
    private final long bitAt48000;
    /** The {@code spf} field: samples of each channel in one frame. */
    public final int samplesPerFrame;
    /** True when the sender can make frames of its tone in this encoding. */
    final boolean generated;

    SenderAudioFormat(long compression, long bitAt44100, long bitAt48000, int samplesPerFrame,
            boolean generated) {
        this.compression = compression;
        this.bitAt44100 = bitAt44100;
        this.bitAt48000 = bitAt48000;
        this.samplesPerFrame = samplesPerFrame;
        this.generated = generated;
    }

    /** True for a sample rate the sender can announce. */
    public static boolean announces(int sampleRate) {
        return sampleRate == RATE_44100 || sampleRate == RATE_48000;
    }

    /** The one bit of the {@code audioFormat} field that names this encoding at {@code sampleRate}. */
    long formatBit(int sampleRate) {
        if (!announces(sampleRate)) {
            throw new IllegalArgumentException("No audio format at " + sampleRate + " Hz");
        }
        return sampleRate == RATE_48000 ? bitAt48000 : bitAt44100;
    }
}
