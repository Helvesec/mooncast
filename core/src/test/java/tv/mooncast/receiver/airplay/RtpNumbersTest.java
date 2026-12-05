package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public final class RtpNumbersTest {
    private static final long WRAP_16 = 1L << 16;
    private static final long WRAP_32 = 1L << 32;

    @Test public void extendPicksTheValueNearestToTheReference() {
        assertEquals(100, RtpNumbers.extend(100, 200, 16));
        assertEquals(WRAP_16 + 5, RtpNumbers.extend(5, 65_530, 16));
        assertEquals(65_530, RtpNumbers.extend(65_530, WRAP_16 + 5, 16));
        assertEquals(3 * WRAP_16 + 7, RtpNumbers.extend(7, 3 * WRAP_16 + 9, 16));
        assertEquals(WRAP_32 + 10, RtpNumbers.extend(10, 0xffff_fff0L, 32));
        assertEquals(0xffff_fff0L, RtpNumbers.extend(0xffff_fff0L, WRAP_32 + 5, 32));
        assertEquals(5 * WRAP_32 + 1, RtpNumbers.extend(1, 5 * WRAP_32 - 1, 32));
    }

    @Test public void bigEndian32ReadsFourBytesAsAnUnsignedNumber() {
        byte[] bytes = {0, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xfe, 1, 2, 3};
        assertEquals(0xffff_fffeL, RtpNumbers.bigEndian32(bytes, 1));
        assertEquals(0xfe01_0203L, RtpNumbers.bigEndian32(bytes, 4));
    }
}
