package tv.mooncast.receiver.airplay;

/** The numbers of an RTP datagram: read from its bytes, and carried on past their wrap. */
final class RtpNumbers {
    private RtpNumbers() { }

    /** The unsigned 32-bit number at {@code offset}, most significant byte first. */
    static long bigEndian32(byte[] bytes, int offset) {
        return (bytes[offset] & 0xffL) << 24 | (bytes[offset + 1] & 0xffL) << 16
                | (bytes[offset + 2] & 0xffL) << 8 | (bytes[offset + 3] & 0xffL);
    }

    /** The value nearest to {@code reference} whose low {@code bits} bits equal {@code value}. */
    static long extend(long value, long reference, int bits) {
        long modulus = 1L << bits;
        long candidate = (reference & ~(modulus - 1)) | value;
        if (candidate - reference > modulus / 2) candidate -= modulus;
        else if (reference - candidate > modulus / 2) candidate += modulus;
        return candidate;
    }
}
