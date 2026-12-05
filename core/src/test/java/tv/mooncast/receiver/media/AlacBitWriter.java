package tv.mooncast.receiver.media;

import java.io.ByteArrayOutputStream;

/** Builds packets by hand, most significant bit first, to state a case no encoder emits. */
final class AlacBitWriter {
    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    private int pending;
    private int pendingBits;

    /** Appends the low {@code count} bits of {@code value}. */
    AlacBitWriter write(int value, int count) {
        for (int i = count - 1; i >= 0; i--) {
            pending = (pending << 1) | ((value >>> i) & 1);
            if (++pendingBits == 8) {
                bytes.write(pending);
                pending = 0;
                pendingBits = 0;
            }
        }
        return this;
    }

    AlacBitWriter write(byte[] whole) {
        for (byte b : whole) write(b, 8);
        return this;
    }

    /** Appends bits written as text, for example {@code "1110"}; spaces are ignored. */
    AlacBitWriter bits(String pattern) {
        for (int i = 0; i < pattern.length(); i++) {
            char c = pattern.charAt(i);
            if (c != ' ') write(c - '0', 1);
        }
        return this;
    }

    /**
     * The header every channel element starts with.
     *
     * @param element 0 for one channel, 1 for a pair, 3 for a low-frequency channel
     * @param explicitFrames the frame count to state, or -1 to leave the configured length
     */
    AlacBitWriter elementHeader(int element, int explicitFrames, boolean verbatim) {
        return elementHeader(element, 0, explicitFrames, verbatim);
    }

    /** The same header with the instance tag a multichannel layout gives its elements. */
    AlacBitWriter elementHeader(int element, int tag, int explicitFrames, boolean verbatim) {
        write(element, 3).write(tag, 4).write(0, 12);
        write(explicitFrames >= 0 ? 1 : 0, 1).write(0, 2).write(verbatim ? 1 : 0, 1);
        if (explicitFrames >= 0) write(explicitFrames, 32);
        return this;
    }

    /** What a compressed element states first: how its pair was mixed, zeros for one channel. */
    AlacBitWriter mix(int bits, int weight) { return write(bits, 8).write(weight, 8); }

    /**
     * One channel's predictor, after the mix; a pair states both before any residual.
     *
     * @param order the header's order field; 31 stands for plain differences
     * @param coefficients as many as the order says, 16 bits each
     */
    AlacBitWriter predictor(int differencing, int denominatorShift, int historyFactor, int order,
            int... coefficients) {
        write(differencing, 4).write(denominatorShift, 4).write(historyFactor, 3).write(order, 5);
        for (int coefficient : coefficients) write(coefficient, 16);
        return this;
    }

    /** One channel's residuals, coded with the stream's parameters and the element's factor. */
    AlacBitWriter residuals(AlacDecoder.Config config, int width, int historyFactor,
            int... values) {
        AlacResidualWriter.write(this, values, config.bitDepth + width - 1,
                config.historyMult * historyFactor / 4, config.initialHistory, config.riceLimit);
        return this;
    }

    AlacBitWriter endMark() { return write(7, 3); }

    /** The packet, its last byte padded with zeros. */
    byte[] toPacket() {
        byte[] packet = bytes.toByteArray();
        if (pendingBits == 0) return packet;
        byte[] padded = new byte[packet.length + 1];
        System.arraycopy(packet, 0, padded, 0, packet.length);
        padded[packet.length] = (byte) (pending << (8 - pendingBits));
        return padded;
    }
}
