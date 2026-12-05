package tv.mooncast.receiver.airplay;

import java.util.BitSet;

/**
 * What came to a port of an audio stream and is not read there: told once for each type, with
 * the length of the first one, so that a sender that says the same thing in another form is told
 * from one that says nothing. Nothing of what a datagram holds goes to the log, nor whose it is.
 *
 * <p>Used from the thread of its port alone.
 */
final class UnreadDatagrams {
    /** A type is seven bits; the last place is for a datagram too short to have one. */
    private static final int NO_TYPE = 128;

    private final String port;
    private final ReceiverLog log;
    private final BitSet told = new BitSet(NO_TYPE + 1);

    /** {@code port} is how the log names the port. */
    UnreadDatagrams(String port, ReceiverLog log) {
        this.port = port;
        this.log = log;
    }

    /** The first {@code length} bytes of {@code datagram} came, and are not read. */
    void came(byte[] datagram, int length) {
        int type = length < 2 ? NO_TYPE : datagram[1] & 0x7f;
        if (told.get(type)) return;
        told.set(type);
        log.info(port + ": a datagram that is not read came, "
                + (type == NO_TYPE ? "without a type"
                        : "type " + Character.forDigit(type >> 4, 16)
                                + Character.forDigit(type & 0xf, 16))
                + ", " + length + " bytes");
    }
}
