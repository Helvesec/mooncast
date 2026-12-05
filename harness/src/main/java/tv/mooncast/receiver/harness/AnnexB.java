package tv.mooncast.receiver.harness;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * NAL units as the harness records them: each behind a start code of four bytes, which is
 * how the receiver hands them to a decoder.
 *
 * <p>Only that start code is looked for. A unit never holds one, the encoder escapes such
 * bytes, so a cut found this way is a cut the receiver made.
 */
final class AnnexB {
    static final int START_CODE_BYTES = 4;
    static final int NAL_SPS = 7;
    static final int NAL_PPS = 8;

    private AnnexB() {}

    /** True when a start code followed by at least the first byte of a unit is at {@code at}. */
    static boolean startsUnit(byte[] bytes, int at, int end) {
        return at + START_CODE_BYTES < end && bytes[at] == 0 && bytes[at + 1] == 0
                && bytes[at + 2] == 0 && bytes[at + 3] == 1;
    }

    /** Where the unit that starts behind the start code at {@code at} ends: the next start code, or {@code end}. */
    static int endOfUnit(byte[] bytes, int at, int end) {
        for (int i = at + START_CODE_BYTES; i < end; i++) {
            if (startsUnit(bytes, i, end)) return i;
        }
        return end;
    }

    /** The type of the unit behind the start code at {@code at}. */
    static int typeOfUnit(byte[] bytes, int at) {
        return bytes[at + START_CODE_BYTES] & 0x1f;
    }

    /** The units of {@code annexB}, without their start codes. */
    static List<byte[]> units(byte[] annexB) throws RecordingFormatException {
        List<byte[]> units = new ArrayList<>();
        int at = 0;
        while (at < annexB.length) {
            if (!startsUnit(annexB, at, annexB.length)) {
                throw new RecordingFormatException("No start code where a NAL unit begins");
            }
            int end = endOfUnit(annexB, at, annexB.length);
            units.add(Arrays.copyOfRange(annexB, at + START_CODE_BYTES, end));
            at = end;
        }
        return units;
    }

    /**
     * The same units, each behind its length on four bytes instead of a start code: the form
     * a sender puts on the wire. Both prefixes are four bytes long, so the units stay where
     * they are.
     */
    static byte[] toLengthPrefixed(byte[] annexB) throws RecordingFormatException {
        byte[] out = annexB.clone();
        int at = 0;
        while (at < out.length) {
            if (!startsUnit(annexB, at, annexB.length)) {
                throw new RecordingFormatException("No start code where a NAL unit begins");
            }
            int end = endOfUnit(annexB, at, annexB.length);
            Wire.putBigEndian32(out, at, end - at - START_CODE_BYTES);
            at = end;
        }
        return out;
    }
}
