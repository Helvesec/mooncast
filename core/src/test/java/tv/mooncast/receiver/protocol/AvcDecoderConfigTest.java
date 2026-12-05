package tv.mooncast.receiver.protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

public final class AvcDecoderConfigTest {
    private static final byte[] BASE = {
            1, 66, 0, 30, (byte) 0xff, (byte) 0xe1,
            0, 4, 0x67, 0x42, 0, 0x1e,
            1, 0, 4, 0x68, (byte) 0xce, 6, (byte) 0xe2
    };

    @Test public void readsNalLengthAndAndroidParameterSets() throws Exception {
        AvcDecoderConfig config = AvcDecoderConfig.parse(BASE);
        assertEquals(4, config.nalLengthBytes);
        assertEquals(66, config.profileIdc);
        assertEquals(30, config.levelIdc);
        assertEquals(1, config.spsCount());
        assertEquals(1, config.ppsCount());
        assertArrayEquals(new byte[] {0, 0, 0, 1, 0x67, 0x42, 0, 0x1e},
                config.spsCsd());
        assertArrayEquals(new byte[] {0, 0, 0, 1, 0x68, (byte) 0xce, 6, (byte) 0xe2},
                config.ppsCsd());
        byte[] copy = config.spsCsd();
        copy[4] = 0;
        assertEquals(0x67, config.spsCsd()[4]);
    }

    @Test public void readsOptionalHighProfileExtension() throws Exception {
        byte[] high = concat(BASE, new byte[] {
                (byte) 0xfd, (byte) 0xf8, (byte) 0xf8, 1,
                0, 2, 0x6d, 1
        });
        high[1] = 100;
        AvcDecoderConfig config = AvcDecoderConfig.parse(high);
        assertArrayEquals(new byte[] {
                0, 0, 0, 1, 0x67, 0x42, 0, 0x1e,
                0, 0, 0, 1, 0x6d, 1
        }, config.spsCsd());
    }

    @Test public void rejectsReservedBitsAndUnsupportedNalLength() {
        byte[] badFlags = BASE.clone();
        badFlags[4] = (byte) 0x7f;
        assertReason(AvcParseException.Reason.INVALID_FLAGS, badFlags);
        byte[] threeByteLength = BASE.clone();
        threeByteLength[4] = (byte) 0xfe;
        assertReason(AvcParseException.Reason.UNSUPPORTED_NAL_LENGTH, threeByteLength);
    }

    @Test public void rejectsTruncatedAndIncorrectParameterSets() {
        byte[] truncated = BASE.clone();
        truncated[14] = 0x40;
        assertReason(AvcParseException.Reason.TRUNCATED, truncated);
        byte[] wrongType = BASE.clone();
        wrongType[15] = 0x67;
        assertReason(AvcParseException.Reason.INVALID_NAL, wrongType);
        byte[] noSps = BASE.clone();
        noSps[5] = (byte) 0xe0;
        assertReason(AvcParseException.Reason.MISSING_PARAMETER_SETS, noSps);
    }

    @Test public void readsTheRecordOfAnIphoneWhoseLastBytesAreNoExtension() throws Exception {
        // The codec configuration an iPhone 18 on iOS 27.2 sends when it mirrors its screen:
        // High profile, one SPS, one PPS, then 02 00 00 00 where an extension would have its
        // reserved bits set.
        byte[] record = hex("01640020ffe1001227640020ac13145020022788966e021a020401000428ee3c"
                + "b002000000");
        AvcDecoderConfig config = AvcDecoderConfig.parse(record);
        assertEquals(100, config.profileIdc);
        assertEquals(4, config.nalLengthBytes);
        assertEquals(1, config.spsCount());
        assertArrayEquals(hex("0000000127640020ac13145020022788966e021a0204"), config.spsCsd());
        assertArrayEquals(hex("0000000128ee3cb0"), config.ppsCsd());
    }

    @Test public void rejectsAnExtensionThatDoesNotEndTheRecord() {
        byte[] high = concat(BASE, new byte[] {
                (byte) 0xfd, (byte) 0xf8, (byte) 0xf8, 0, 9
        });
        high[1] = 100;
        assertReason(AvcParseException.Reason.INVALID_SIZE, high);
    }

    @Test public void rejectsTooManySets() {
        byte[] excessivePps = BASE.clone();
        excessivePps[12] = 33;
        assertReason(AvcParseException.Reason.TOO_MANY_NALS, excessivePps);
    }

    private static void assertReason(AvcParseException.Reason reason, byte[] bytes) {
        AvcParseException error = assertThrows(AvcParseException.class,
                () -> AvcDecoderConfig.parse(bytes));
        assertEquals(reason, error.reason);
    }

    private static byte[] concat(byte[] first, byte[] second) {
        byte[] joined = new byte[first.length + second.length];
        System.arraycopy(first, 0, joined, 0, first.length);
        System.arraycopy(second, 0, joined, first.length, second.length);
        return joined;
    }

    private static byte[] hex(String text) {
        byte[] bytes = new byte[text.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) Integer.parseInt(text.substring(2 * i, 2 * i + 2), 16);
        }
        return bytes;
    }
}
