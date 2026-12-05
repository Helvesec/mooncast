package tv.mooncast.receiver.harness;

/**
 * Wraps PCM as Apple Lossless frames without compressing it: the format lets an encoder store
 * a frame's samples as they are, and that is all the test sender needs to send a stream a
 * receiver must decode as ALAC.
 */
public final class AlacFrame {
    private static final int ELEMENT_PAIR = 1;
    private static final int ELEMENT_END = 7;

    private AlacFrame() {}

    /**
     * One frame holding the samples of {@code pcm}: 16-bit big-endian stereo, interleaved, as
     * many sample frames as the stream is configured for.
     */
    public static byte[] uncompressed(byte[] pcm) {
        Bits bits = new Bits(pcm.length + 4);
        bits.put(ELEMENT_PAIR, 3);
        bits.put(0, 4);   // instance tag
        bits.put(0, 12);  // reserved
        bits.put(0, 1);   // the frame has the configured length
        bits.put(0, 2);   // no low bytes sent apart
        bits.put(1, 1);   // samples stored as they are
        for (byte part : pcm) bits.put(part, 8);
        bits.put(ELEMENT_END, 3);
        return bits.bytes;
    }

    /** Writes bits most significant first into an array that starts as zeros. */
    private static final class Bits {
        final byte[] bytes;
        private int count;

        Bits(int size) { bytes = new byte[size]; }

        void put(int value, int width) {
            for (int i = width - 1; i >= 0; i--) {
                if ((value >>> i & 1) != 0) bytes[count / 8] |= (byte) (0x80 >>> count % 8);
                count++;
            }
        }
    }
}
