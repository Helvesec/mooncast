package tv.mooncast.receiver.protocol;

import java.util.Arrays;
import java.util.Objects;

/**
 * Converts one complete length-prefixed AVC access unit to Annex B start codes.
 * The caller must first establish the framing and decrypt/authenticate any
 * transport payload. This class neither assembles pictures from packets nor
 * proves that a NAL sequence is a decodable picture.
 */
public final class AvccAccessUnit {
    public static final int MAX_INPUT_BYTES = 4 * 1024 * 1024;
    public static final int MAX_OUTPUT_BYTES = 4 * 1024 * 1024;
    public static final int MAX_NAL_COUNT = 4096;
    private static final byte[] START_CODE = {0, 0, 0, 1};

    public static final class Result {
        private final byte[] annexB;
        public final int nalCount;
        public final boolean hasPictureData;
        public final boolean hasIdr;

        private Result(byte[] annexB, int nalCount, boolean hasPictureData,
                boolean hasIdr) {
            this.annexB = annexB;
            this.nalCount = nalCount;
            this.hasPictureData = hasPictureData;
            this.hasIdr = hasIdr;
        }

        /** The caller owns the returned copy. */
        public byte[] annexB() { return annexB.clone(); }
    }

    private AvccAccessUnit() { }

    public static Result convert(byte[] sample, AvcDecoderConfig config)
            throws AvcParseException {
        Objects.requireNonNull(config);
        return convert(sample, 0, sample == null ? 0 : sample.length, config.nalLengthBytes);
    }

    /** The input array must not be mutated concurrently with this call. */
    public static Result convert(byte[] input, int offset, int length, int nalLengthBytes)
            throws AvcParseException {
        if (input == null || offset < 0 || length <= 0 || length > MAX_INPUT_BYTES
                || offset > input.length - length) {
            throw new AvcParseException(AvcParseException.Reason.INVALID_SIZE);
        }
        if (nalLengthBytes != 1 && nalLengthBytes != 2 && nalLengthBytes != 4) {
            throw new AvcParseException(AvcParseException.Reason.UNSUPPORTED_NAL_LENGTH);
        }

        int[] starts = new int[16];
        int[] lengths = new int[16];
        int count = 0;
        long outputLength = 0;
        boolean hasPictureData = false;
        boolean hasIdr = false;
        int cursor = offset;
        int end = offset + length;
        while (cursor < end) {
            if (count == MAX_NAL_COUNT) {
                throw new AvcParseException(AvcParseException.Reason.TOO_MANY_NALS);
            }
            if (count == starts.length) {
                int capacity = Math.min(MAX_NAL_COUNT, starts.length * 2);
                starts = Arrays.copyOf(starts, capacity);
                lengths = Arrays.copyOf(lengths, capacity);
            }
            if (end - cursor < nalLengthBytes) {
                throw new AvcParseException(AvcParseException.Reason.TRUNCATED);
            }
            long nalLength = 0;
            for (int byteIndex = 0; byteIndex < nalLengthBytes; byteIndex++) {
                nalLength = (nalLength << 8) | (input[cursor++] & 0xffL);
            }
            if (nalLength == 0) {
                throw new AvcParseException(AvcParseException.Reason.INVALID_NAL);
            }
            if (nalLength > end - cursor) {
                throw new AvcParseException(AvcParseException.Reason.TRUNCATED);
            }
            int nalType = input[cursor] & 0x1f;
            if ((input[cursor] & 0x80) != 0 || nalType == 0 || nalType > 23) {
                throw new AvcParseException(AvcParseException.Reason.INVALID_NAL);
            }
            hasPictureData |= nalType >= 1 && nalType <= 5;
            hasIdr |= nalType == 5;
            starts[count] = cursor;
            lengths[count] = (int) nalLength;
            count++;
            outputLength += START_CODE.length + nalLength;
            if (outputLength > MAX_OUTPUT_BYTES) {
                throw new AvcParseException(AvcParseException.Reason.INVALID_SIZE);
            }
            cursor += (int) nalLength;
        }

        byte[] output = new byte[(int) outputLength];
        int target = 0;
        for (int index = 0; index < count; index++) {
            System.arraycopy(START_CODE, 0, output, target, START_CODE.length);
            target += START_CODE.length;
            System.arraycopy(input, starts[index], output, target, lengths[index]);
            target += lengths[index];
        }
        return new Result(output, count, hasPictureData, hasIdr);
    }
}
