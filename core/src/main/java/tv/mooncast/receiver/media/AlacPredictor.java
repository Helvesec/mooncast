package tv.mooncast.receiver.media;

/**
 * Rebuilds samples from residuals with the format's linear predictor. The coefficients move by
 * one step after every sample, in the direction that would have made the residual smaller, so
 * the encoder and the decoder must walk through exactly the same integers.
 */
final class AlacPredictor {
    /** An order of 31 is not a filter length: it selects plain first-order differences. */
    static final int FIRST_ORDER = 31;

    private AlacPredictor() {}

    /**
     * @param residuals input; may be the same array as {@code out}
     * @param coefficients adapted in place, 16 bits wide as in the stream
     * @param sampleBits width samples wrap to, 1 to 32
     */
    static void rebuild(int[] residuals, int[] out, int count, short[] coefficients, int order,
            int sampleBits, int denominatorShift) {
        if (count == 0) return;
        int wrap = 32 - sampleBits;
        out[0] = residuals[0];
        if (order == 0) {
            if (residuals != out) System.arraycopy(residuals, 1, out, 1, count - 1);
            return;
        }
        if (order == FIRST_ORDER) {
            int previous = out[0];
            for (int i = 1; i < count; i++) {
                previous = ((residuals[i] + previous) << wrap) >> wrap;
                out[i] = previous;
            }
            return;
        }

        // The filter needs order + 1 samples behind it; the first ones are differences.
        int warmUp = Math.min(order, count - 1);
        for (int i = 1; i <= warmUp; i++) {
            out[i] = ((residuals[i] + out[i - 1]) << wrap) >> wrap;
        }

        int rounding = denominatorShift == 0 ? 0 : 1 << (denominatorShift - 1);
        for (int i = order + 1; i < count; i++) {
            // Prediction is relative to the oldest sample in the window.
            int anchor = out[i - order - 1];
            int sum = 0;
            for (int j = 0; j < order; j++) {
                sum += coefficients[j] * (out[i - 1 - j] - anchor);
            }
            int residual = residuals[i];
            int sample = residual + anchor + ((sum + rounding) >> denominatorShift);
            out[i] = (sample << wrap) >> wrap;

            if (residual > 0) {
                for (int j = order - 1; j >= 0; j--) {
                    int delta = anchor - out[i - 1 - j];
                    int sign = Integer.signum(delta);
                    coefficients[j] -= sign;
                    residual -= (order - j) * ((sign * delta) >> denominatorShift);
                    if (residual <= 0) break;
                }
            } else if (residual < 0) {
                for (int j = order - 1; j >= 0; j--) {
                    int delta = anchor - out[i - 1 - j];
                    int sign = Integer.signum(delta);
                    coefficients[j] += sign;
                    residual -= (order - j) * ((-sign * delta) >> denominatorShift);
                    if (residual >= 0) break;
                }
            }
        }
    }
}
