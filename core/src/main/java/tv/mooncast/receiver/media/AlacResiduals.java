package tv.mooncast.receiver.media;

/**
 * Reads the prediction residuals of one channel: Rice codes whose parameter follows a running
 * average of the magnitudes already read, with a second code for runs of zeros that takes over
 * while that average is close to nothing.
 *
 * <p>The arithmetic below is the format, not a tuning: an encoder runs the same average, and one
 * rounding difference desynchronises every code that follows.
 */
final class AlacResiduals {
    /** The running average is kept with nine fractional bits. */
    private static final int HISTORY_FRACTION_BITS = 9;
    /** Nine leading ones announce a value written verbatim instead of a Rice code. */
    private static final int ESCAPE_PREFIX = 9;
    private static final int RUN_ESCAPE_BITS = 16;
    /** Below this average the next code is a count of zero residuals. */
    private static final int ZERO_RUN_THRESHOLD = 128;
    private static final int LARGE_VALUE = 0xffff;

    private AlacResiduals() {}

    /**
     * @param sampleBits width of a residual written verbatim after an escape prefix
     * @param historyMult weight of a new magnitude in the average, already scaled by the
     *        element's own factor
     * @param riceLimit largest Rice parameter the stream uses, 1 to 16: a code then fits the
     *        window {@link AlacBitReader#peek32()} returns
     */
    static void read(AlacBitReader bits, int[] out, int count, int sampleBits,
            int historyMult, int initialHistory, int riceLimit) throws AlacException {
        int runMask = (1 << riceLimit) - 1;
        // Unsigned 32-bit arithmetic that wraps, as the format defines it.
        int history = initialHistory;
        int afterRun = 0;
        int i = 0;
        while (i < count) {
            int k = 31 - Integer.numberOfLeadingZeros((history >>> HISTORY_FRACTION_BITS) + 3);
            if (k > riceLimit) k = riceLimit;
            int code = readValue(bits, k, sampleBits);
            // A value that follows a run of zeros cannot be zero, so it is stored minus one.
            int folded = code + afterRun;
            out[i++] = (folded >>> 1) ^ -(folded & 1);

            history += historyMult * folded - ((historyMult * history) >>> HISTORY_FRACTION_BITS);
            if (Integer.compareUnsigned(code, LARGE_VALUE) > 0) history = LARGE_VALUE;
            afterRun = 0;

            if (history >= 0 && history < ZERO_RUN_THRESHOLD && i < count) {
                int runK = Integer.numberOfLeadingZeros(history) - 24 + ((history + 16) >> 6);
                int run = readRun(bits, runK, ((1 << runK) - 1) & runMask);
                if (run > count - i) {
                    throw new AlacException(AlacException.Reason.CORRUPT,
                            "run of " + run + " zeros passes the end of the frame");
                }
                for (int end = i + run; i < end; i++) out[i] = 0;
                // The longest run that fits its code may be followed by another zero.
                if (run < LARGE_VALUE) afterRun = 1;
                history = 0;
            }
        }
    }

    /**
     * One residual magnitude. The unary prefix counts multiples of {@code 2^k - 1}; the next
     * {@code k} bits add the rest, except that the two smallest patterns are one bit shorter.
     */
    private static int readValue(AlacBitReader bits, int k, int sampleBits)
            throws AlacException {
        int window = bits.peek32();
        int prefix = Integer.numberOfLeadingZeros(~window);
        if (prefix >= ESCAPE_PREFIX) {
            bits.skip(ESCAPE_PREFIX);
            return bits.read(sampleBits);
        }
        if (k == 1) {
            bits.skip(prefix + 1);
            return prefix;
        }
        int tail = (window << (prefix + 1)) >>> (32 - k);
        int value = prefix * ((1 << k) - 1);
        if (tail < 2) {
            bits.skip(prefix + k);
            return value;
        }
        bits.skip(prefix + 1 + k);
        return value + tail - 1;
    }

    /** The length of a run of zeros; same code as a value, with a 16-bit escape. */
    private static int readRun(AlacBitReader bits, int k, int multiplier) throws AlacException {
        int window = bits.peek32();
        int prefix = Integer.numberOfLeadingZeros(~window);
        if (prefix >= ESCAPE_PREFIX) {
            bits.skip(ESCAPE_PREFIX);
            return bits.read(RUN_ESCAPE_BITS);
        }
        int tail = (window << (prefix + 1)) >>> (32 - k);
        int value = prefix * multiplier;
        if (tail < 2) {
            bits.skip(prefix + k);
            return value;
        }
        bits.skip(prefix + 1 + k);
        return value + tail - 1;
    }
}
