package tv.mooncast.receiver.media;

/**
 * Writes one channel's residuals the way an encoder would, so a hand-built packet can carry a
 * compressed frame. It follows the same running average as the decoder under test, which is
 * why its packets prove nothing alone: they count once the macOS decoder has rendered them.
 */
final class AlacResidualWriter {
    private AlacResidualWriter() {}

    /**
     * @param sampleBits width of a residual, 16 for one channel and 17 in a pair
     * @param historyMult the stream's value scaled by the element's factor, as the decoder does
     */
    static void write(AlacBitWriter out, int[] residuals, int sampleBits, int historyMult,
            int initialHistory, int riceLimit) {
        int history = initialHistory;
        int afterRun = 0;
        int i = 0;
        while (i < residuals.length) {
            int k = Math.min(31 - Integer.numberOfLeadingZeros((history >>> 9) + 3), riceLimit);
            int folded = (residuals[i] << 1) ^ (residuals[i] >> 31);
            int code = folded - afterRun;
            if (code < 0) throw new IllegalArgumentException("zero right after a run of zeros");
            i++;
            value(out, code, k, sampleBits);
            history += historyMult * folded - ((historyMult * history) >>> 9);
            if (code > 0xffff) history = 0xffff;
            afterRun = 0;

            if (history >= 0 && history < 128 && i < residuals.length) {
                int run = 0;
                while (i + run < residuals.length && residuals[i + run] == 0) run++;
                if (run >= 0xffff) throw new IllegalArgumentException("run of " + run);
                // The 16-bit escape holds any run, whatever parameter the average gives.
                out.write(0x1ff, 9).write(run, 16);
                i += run;
                afterRun = 1;
                history = 0;
            }
        }
    }

    /** A Rice code when its prefix stays under nine ones, the verbatim escape otherwise. */
    private static void value(AlacBitWriter out, int code, int k, int sampleBits) {
        int step = (1 << k) - 1;
        int prefix = code / step;
        if (prefix >= 9) {
            out.write(0x1ff, 9).write(code, sampleBits);
            return;
        }
        out.write(-1, prefix).write(0, 1);
        if (k == 1) return;
        int rest = code % step;
        if (rest == 0) out.write(0, k - 1);
        else out.write(rest + 1, k);
    }
}
