package tv.mooncast.receiver.airplay;

/** Timestamps of 32 bits of seconds and 32 bits of fraction, as AirPlay carries them. */
final class NtpTime {
    private NtpTime() {}

    static long toNanos(long stamp) {
        long seconds = stamp >>> 32;
        long fraction = stamp & 0xffffffffL;
        return seconds * 1_000_000_000L + ((fraction * 1_000_000_000L) >>> 32);
    }

    /** Seconds from 1900, where timing replies count from, to 1970, where media stamps do. */
    private static final long TIMING_EPOCH_SECONDS = 2_208_988_800L;

    /**
     * Converts a stamp of a timing reply to nanoseconds of the clock that stamps the media.
     * A sender answers timing requests in NTP form, counted from 1900, and stamps its frames
     * with the same clock counted from 1970: the two differ by seventy years. A sender that
     * answers without that shift stays below it and is taken as it comes.
     */
    static long timingToMediaNanos(long stamp) {
        if ((stamp >>> 32) >= TIMING_EPOCH_SECONDS) stamp -= TIMING_EPOCH_SECONDS << 32;
        return toNanos(stamp);
    }

    static long fromNanos(long nanos) {
        long seconds = nanos / 1_000_000_000L;
        long fraction = ((nanos % 1_000_000_000L) << 32) / 1_000_000_000L;
        return (seconds << 32) | fraction;
    }

    /** Big-endian, as in timing and synchronisation packets. */
    static long get(byte[] bytes, int offset) {
        long value = 0;
        for (int i = 0; i < 8; i++) value = (value << 8) | (bytes[offset + i] & 0xffL);
        return value;
    }

    static void put(byte[] bytes, int offset, long value) {
        for (int i = 7; i >= 0; i--) {
            bytes[offset + i] = (byte) value;
            value >>>= 8;
        }
    }
}
