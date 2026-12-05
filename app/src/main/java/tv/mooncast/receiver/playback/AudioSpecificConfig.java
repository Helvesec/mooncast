package tv.mooncast.receiver.playback;

/**
 * Builds the MPEG-4 AudioSpecificConfig an AAC decoder is configured with. A sender puts raw
 * AAC frames on the network without this description, so it is derived from the stream format.
 *
 * <p>Bit layout, most significant bit first:
 * <pre>
 * audioObjectType          5 bits; the value 31 means "32 + the next 6 bits"
 * samplingFrequencyIndex   4 bits; the value 15 means "the next 24 bits hold the rate in Hz"
 * channelConfiguration     4 bits
 *
 * then, for AAC-LC (object type 2), a GASpecificConfig:
 * frameLengthFlag          1 bit; 0 for 1024 samples per frame, 1 for 960
 * dependsOnCoreCoder       1 bit, 0
 * extensionFlag            1 bit, 0
 *
 * or, for AAC-ELD (object type 39), an ELDSpecificConfig:
 * frameLengthFlag          1 bit; 0 for 512 samples per frame, 1 for 480
 * three resilience flags   3 bits, 0
 * ldSbrPresentFlag         1 bit, 0
 * extension type           4 bits, 0: end of extensions
 * </pre>
 * The last byte is padded with zero bits.
 */
public final class AudioSpecificConfig {
    static final int OBJECT_TYPE_AAC_LC = 2;
    static final int OBJECT_TYPE_AAC_ELD = 39;

    private static final int[] SAMPLING_FREQUENCIES = {96000, 88200, 64000, 48000, 44100, 32000,
            24000, 22050, 16000, 12000, 11025, 8000, 7350};
    private static final int FREQUENCY_ESCAPE = 15;
    private static final int OBJECT_TYPE_ESCAPE = 31;

    private AudioSpecificConfig() {}

    /** For AAC-LC frames of 1024 or 960 samples. */
    public static byte[] aacLc(int sampleRate, int channels, int samplesPerFrame)
            throws UnsupportedAudioException {
        if (samplesPerFrame != 1024 && samplesPerFrame != 960) {
            throw new UnsupportedAudioException("AAC-LC frames of " + samplesPerFrame
                    + " samples");
        }
        BitWriter bits = header(OBJECT_TYPE_AAC_LC, sampleRate, channels);
        bits.put(samplesPerFrame == 960 ? 1 : 0, 1);
        bits.put(0, 2);
        return bits.toByteArray();
    }

    /** For AAC-ELD frames of 512 or 480 samples. */
    public static byte[] aacEld(int sampleRate, int channels, int samplesPerFrame)
            throws UnsupportedAudioException {
        if (samplesPerFrame != 512 && samplesPerFrame != 480) {
            throw new UnsupportedAudioException("AAC-ELD frames of " + samplesPerFrame
                    + " samples");
        }
        BitWriter bits = header(OBJECT_TYPE_AAC_ELD, sampleRate, channels);
        bits.put(samplesPerFrame == 480 ? 1 : 0, 1);
        bits.put(0, 3);
        bits.put(0, 1);
        bits.put(0, 4);
        return bits.toByteArray();
    }

    private static BitWriter header(int objectType, int sampleRate, int channels)
            throws UnsupportedAudioException {
        if (channels < 1 || channels > 7) {
            throw new UnsupportedAudioException(channels + " audio channels");
        }
        if (sampleRate <= 0 || sampleRate >= 1 << 24) {
            throw new UnsupportedAudioException("A sample rate of " + sampleRate + " Hz");
        }
        BitWriter bits = new BitWriter();
        if (objectType < OBJECT_TYPE_ESCAPE) {
            bits.put(objectType, 5);
        } else {
            bits.put(OBJECT_TYPE_ESCAPE, 5);
            bits.put(objectType - 32, 6);
        }
        int index = frequencyIndex(sampleRate);
        bits.put(index, 4);
        if (index == FREQUENCY_ESCAPE) bits.put(sampleRate, 24);
        bits.put(channels, 4);
        return bits;
    }

    private static int frequencyIndex(int sampleRate) {
        for (int i = 0; i < SAMPLING_FREQUENCIES.length; i++) {
            if (SAMPLING_FREQUENCIES[i] == sampleRate) return i;
        }
        return FREQUENCY_ESCAPE;
    }

    /** Appends values of a few bits each, most significant bit first. */
    private static final class BitWriter {
        private final byte[] bytes = new byte[16];
        private int bitCount;

        void put(int value, int width) {
            for (int bit = width - 1; bit >= 0; bit--) {
                if ((value >>> bit & 1) != 0) {
                    bytes[bitCount / 8] |= (byte) (0x80 >>> bitCount % 8);
                }
                bitCount++;
            }
        }

        byte[] toByteArray() {
            return java.util.Arrays.copyOf(bytes, (bitCount + 7) / 8);
        }
    }
}
