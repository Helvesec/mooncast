package tv.mooncast.receiver.media;

/**
 * Big-endian bit cursor over one packet.
 *
 * <p>The entropy decoder looks 32 bits ahead before it knows how many of them belong to the
 * current code, so {@link #peek32()} pads with zeros past the end and only consuming bits is
 * checked. A zero bit ends every unary prefix, which is what makes the padding safe: a
 * truncated packet runs into {@link #skip} or {@link #read} and fails there.
 */
final class AlacBitReader {
    /** Keeps bit positions inside an int, far above any real packet. */
    static final int MAX_BYTES = 1 << 24;

    private byte[] data;
    private int base;
    private int endByte;
    private int position;
    private int limit;

    /** The caller has checked that the range lies inside {@code data}. */
    void reset(byte[] data, int offset, int length) {
        this.data = data;
        this.base = offset;
        this.endByte = offset + length;
        this.position = 0;
        this.limit = length * 8;
    }

    int remaining() { return limit - position; }

    /** The next 32 bits, most significant first, without consuming them. */
    int peek32() {
        int index = base + (position >>> 3);
        long window;
        if (index + 5 <= endByte) {
            window = ((data[index] & 0xffL) << 32)
                    | ((data[index + 1] & 0xffL) << 24)
                    | ((data[index + 2] & 0xffL) << 16)
                    | ((data[index + 3] & 0xffL) << 8)
                    | (data[index + 4] & 0xffL);
        } else {
            window = 0;
            for (int i = 0; i < 5; i++) {
                window <<= 8;
                if (index + i < endByte) window |= data[index + i] & 0xffL;
            }
        }
        return (int) (window >>> (8 - (position & 7)));
    }

    /** Reads {@code count} bits, 1 to 32, as an unsigned value in the low bits. */
    int read(int count) throws AlacException {
        int value = peek32() >>> (32 - count);
        skip(count);
        return value;
    }

    /** Reads {@code count} bits, 1 to 32, as a two's complement value. */
    int readSigned(int count) throws AlacException {
        int value = peek32() >> (32 - count);
        skip(count);
        return value;
    }

    void skip(int count) throws AlacException {
        if (count > limit - position) {
            throw new AlacException(AlacException.Reason.TRUNCATED,
                    "packet ends " + (count - (limit - position)) + " bits early");
        }
        position += count;
    }
}
