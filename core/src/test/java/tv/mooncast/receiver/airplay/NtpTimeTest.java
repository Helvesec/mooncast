package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class NtpTimeTest {
    @Test public void wholeSecondsAndBinaryFractionsConvertExactly() {
        assertEquals(0L, NtpTime.fromNanos(0));
        assertEquals(1L << 32, NtpTime.fromNanos(1_000_000_000L));
        assertEquals((3L << 32) | 0x80000000L, NtpTime.fromNanos(3_500_000_000L));
        assertEquals((3L << 32) | 0x40000000L, NtpTime.fromNanos(3_250_000_000L));
        assertEquals(3_500_000_000L, NtpTime.toNanos((3L << 32) | 0x80000000L));
        assertEquals(3_250_000_000L, NtpTime.toNanos((3L << 32) | 0x40000000L));
    }

    @Test public void aRoundTripLosesLessThanANanosecond() {
        long[] samples = {1, 999_999_999L, 1_000_000_001L, 123_456_789_012_345L,
            86_400L * 365 * 50 * 1_000_000_000L + 987_654_321L};
        for (long nanos : samples) {
            long back = NtpTime.toNanos(NtpTime.fromNanos(nanos));
            assertTrue(nanos + " came back as " + back, back <= nanos && nanos - back <= 1);
        }
    }

    @Test public void secondsUseAllThirtyTwoBitsUnsigned() {
        long stamp = 0xffffffff_00000000L;
        assertEquals(4_294_967_295L * 1_000_000_000L, NtpTime.toNanos(stamp));
        assertEquals(stamp, NtpTime.fromNanos(4_294_967_295L * 1_000_000_000L));
        // A fraction of all ones is just under one second, never negative.
        assertEquals(999_999_999L, NtpTime.toNanos(0xffffffffL));
    }

    @Test public void aTimingReplyCountsFrom1900AndComesBackOnTheClockOfTheFrames() {
        // What a Mac that has been up for 185 000.5 s answers, and how it stamps a frame then.
        long uptime = (185_000L << 32) | 0x80000000L;
        long reply = uptime + (2_208_988_800L << 32);
        assertEquals(NtpTime.toNanos(uptime), NtpTime.timingToMediaNanos(reply));
        assertEquals(185_000_500_000_000L, NtpTime.timingToMediaNanos(reply));
        // The first second of 1970 is still a shifted stamp.
        assertEquals(0L, NtpTime.timingToMediaNanos(2_208_988_800L << 32));
    }

    @Test public void aTimingReplyThatIsNotShiftedIsTakenAsItComes() {
        long plain = (1_794_000_000L << 32) | 0x40000000L;
        assertEquals(NtpTime.toNanos(plain), NtpTime.timingToMediaNanos(plain));
    }

    @Test public void stampsAreStoredBigEndian() {
        byte[] bytes = new byte[12];
        NtpTime.put(bytes, 2, 0x0102030405060708L);
        assertArrayEquals(new byte[] {0, 0, 1, 2, 3, 4, 5, 6, 7, 8, 0, 0}, bytes);
        assertEquals(0x0102030405060708L, NtpTime.get(bytes, 2));
        NtpTime.put(bytes, 4, 0xfffefdfcfbfaf9f8L);
        assertEquals(0xfffefdfcfbfaf9f8L, NtpTime.get(bytes, 4));
    }
}
