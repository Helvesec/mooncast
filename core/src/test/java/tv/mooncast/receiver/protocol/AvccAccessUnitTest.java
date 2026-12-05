package tv.mooncast.receiver.protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class AvccAccessUnitTest {
    @Test public void convertsTwoNalsAndDetectsIdr() throws Exception {
        byte[] sample = {
                99, 0, 0, 0, 2, 0x65, (byte) 0x88,
                0, 0, 0, 2, 0x41, (byte) 0x9a, 99
        };
        AvccAccessUnit.Result result = AvccAccessUnit.convert(sample, 1, 12, 4);
        assertArrayEquals(new byte[] {
                0, 0, 0, 1, 0x65, (byte) 0x88,
                0, 0, 0, 1, 0x41, (byte) 0x9a
        }, result.annexB());
        assertEquals(2, result.nalCount);
        assertTrue(result.hasPictureData);
        assertTrue(result.hasIdr);
        byte[] copy = result.annexB();
        copy[4] = 0;
        assertEquals(0x65, result.annexB()[4]);
    }

    @Test public void acceptsOneAndTwoByteBigEndianLengths() throws Exception {
        AvccAccessUnit.Result one = AvccAccessUnit.convert(
                new byte[] {2, 0x41, 1}, 0, 3, 1);
        assertArrayEquals(new byte[] {0, 0, 0, 1, 0x41, 1}, one.annexB());
        assertFalse(one.hasIdr);
        AvccAccessUnit.Result two = AvccAccessUnit.convert(
                new byte[] {0, 2, 0x65, 1}, 0, 4, 2);
        assertArrayEquals(new byte[] {0, 0, 0, 1, 0x65, 1}, two.annexB());
        assertTrue(two.hasIdr);
    }

    @Test public void doesNotMislabelConfigurationOnlySampleAsPicture() throws Exception {
        AvccAccessUnit.Result result = AvccAccessUnit.convert(
                new byte[] {1, 0x09, 2, 0x67, 1}, 0, 5, 1);
        assertFalse(result.hasPictureData);
        assertFalse(result.hasIdr);
    }

    @Test public void rejectsTruncatedAndInvalidNals() {
        assertReason(AvcParseException.Reason.TRUNCATED,
                new byte[] {0, 0, 0}, 4);
        assertReason(AvcParseException.Reason.TRUNCATED,
                new byte[] {0, 0, 0, 3, 0x65}, 4);
        assertReason(AvcParseException.Reason.INVALID_NAL,
                new byte[] {0}, 1);
        assertReason(AvcParseException.Reason.INVALID_NAL,
                new byte[] {1, (byte) 0xe5}, 1);
        assertReason(AvcParseException.Reason.INVALID_NAL,
                new byte[] {1, 0x18}, 1);
        assertReason(AvcParseException.Reason.UNSUPPORTED_NAL_LENGTH,
                new byte[] {1, 0x41}, 3);
    }

    @Test public void rejectsUnsignedFourByteLengthLargerThanInput() {
        assertReason(AvcParseException.Reason.TRUNCATED,
                new byte[] {(byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
                        0x41}, 4);
    }

    @Test public void boundsNalCountBeforeAllocatingOutput() {
        byte[] sample = new byte[(AvccAccessUnit.MAX_NAL_COUNT + 1) * 2];
        for (int index = 0; index < sample.length; index += 2) {
            sample[index] = 1;
            sample[index + 1] = 0x41;
        }
        assertReason(AvcParseException.Reason.TOO_MANY_NALS, sample, 1);
    }

    @Test public void boundsAnnexBExpansion() {
        int nalLength = 32_765;
        byte[] sample = new byte[128 * (nalLength + 2)];
        for (int index = 0; index < 128; index++) {
            int position = index * (nalLength + 2);
            sample[position] = (byte) (nalLength >>> 8);
            sample[position + 1] = (byte) nalLength;
            sample[position + 2] = 0x41;
        }
        assertReason(AvcParseException.Reason.INVALID_SIZE, sample, 2);
    }

    private static void assertReason(AvcParseException.Reason reason,
            byte[] sample, int nalLengthBytes) {
        AvcParseException error = assertThrows(AvcParseException.class,
                () -> AvccAccessUnit.convert(sample, 0, sample.length, nalLengthBytes));
        assertEquals(reason, error.reason);
    }
}
