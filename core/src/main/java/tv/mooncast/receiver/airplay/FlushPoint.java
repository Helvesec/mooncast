package tv.mooncast.receiver.airplay;

import java.util.Locale;

/**
 * Where a FLUSH says the sound that follows begins: the timestamp of its first sample, which an
 * iPhone names in the {@code RTP-Info} header, as in {@code seq=9139;rtptime=1687686706} (26
 * FLUSH of 26 in the trial of 18 November), with the sequence number of its first frame. What
 * the sender sent before that sample is what it asked to discard, even when it reaches the
 * receiver after the FLUSH.
 */
final class FlushPoint {
    /** The 32-bit timestamp of the first sample after the FLUSH. */
    final long timestamp;
    /** The 16-bit sequence number of the first frame after the FLUSH, or -1 when it names none. */
    final int sequence;

    private FlushPoint(long timestamp, int sequence) {
        this.timestamp = timestamp;
        this.sequence = sequence;
    }

    static FlushPoint at(long timestamp) {
        return new FlushPoint(timestamp & 0xffff_ffffL, -1);
    }

    static FlushPoint at(long timestamp, int sequence) {
        return new FlushPoint(timestamp & 0xffff_ffffL, sequence & 0xffff);
    }

    /**
     * The point an {@code RTP-Info} header names, or null when it names none: no header, no
     * {@code rtptime}, or one that is not a 32-bit timestamp. A {@code seq} that is not a
     * 16-bit number is taken for none.
     */
    static FlushPoint parse(String rtpInfo) {
        if (rtpInfo == null) return null;
        long timestamp = -1;
        int sequence = -1;
        for (String field : rtpInfo.split("[;,]")) {
            int equals = field.indexOf('=');
            if (equals < 0) continue;
            String name = field.substring(0, equals).trim().toLowerCase(Locale.ROOT);
            long value = number(field.substring(equals + 1));
            if (name.equals("rtptime") && timestamp < 0) {
                if (value < 0 || value > 0xffff_ffffL) return null;
                timestamp = value;
            } else if (name.equals("seq") && sequence < 0 && value >= 0 && value <= 0xffff) {
                sequence = (int) value;
            }
        }
        if (timestamp < 0) return null;
        return sequence < 0 ? at(timestamp) : at(timestamp, sequence);
    }

    /** The decimal number {@code text} holds, or -1 when it holds none or a negative one. */
    private static long number(String text) {
        try {
            long value = Long.parseLong(text.trim());
            return value < 0 ? -1 : value;
        } catch (NumberFormatException notANumber) {
            return -1;
        }
    }

    /**
     * Whether the sample at {@code timestamp} comes before this point, so that the sender
     * asked to discard it: the two are seconds apart at most, and their distance is their
     * difference read as a signed 32-bit number, on either side of the wrap.
     */
    boolean isAfter(long timestamp) {
        return (int) (timestamp - this.timestamp) < 0;
    }

    /**
     * Whether this point names a sequence number, and the frame numbered {@code sequence16} is
     * the first after the FLUSH or a later one: their distance is their difference read as a
     * signed 16-bit number, on either side of the wrap.
     */
    boolean isAtOrBeforeFrame(int sequence16) {
        return sequence >= 0 && (short) (sequence16 - sequence) >= 0;
    }
}
