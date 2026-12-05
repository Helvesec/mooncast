package tv.mooncast.receiver.media;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Just enough of Apple's Core Audio Format to take an ALAC stream out of the file an encoder
 * wrote: the format description, the magic cookie, the packet table and the packets.
 */
final class AlacCafFile {
    final double sampleRate;
    final String formatId;
    final int framesPerPacket;
    final int channels;
    final byte[] cookie;
    /** Frames to keep once the encoder's padding is removed. */
    final long validFrames;
    final int primingFrames;
    final int remainderFrames;
    final List<byte[]> packets;

    private AlacCafFile(double sampleRate, String formatId, int framesPerPacket, int channels,
            byte[] cookie, long validFrames, int primingFrames, int remainderFrames,
            List<byte[]> packets) {
        this.sampleRate = sampleRate;
        this.formatId = formatId;
        this.framesPerPacket = framesPerPacket;
        this.channels = channels;
        this.cookie = cookie;
        this.validFrames = validFrames;
        this.primingFrames = primingFrames;
        this.remainderFrames = remainderFrames;
        this.packets = packets;
    }

    static AlacCafFile parse(byte[] file) throws IOException {
        ByteBuffer in = ByteBuffer.wrap(file);
        if (in.remaining() < 8 || in.getInt() != fourCc("caff") || in.getShort() != 1) {
            throw new IOException("not a CAF version 1 file");
        }
        in.getShort(); // file flags

        double sampleRate = 0;
        String formatId = null;
        int bytesPerPacket = 0;
        int framesPerPacket = 0;
        int channels = 0;
        byte[] cookie = null;
        long packetCount = -1;
        long validFrames = -1;
        int primingFrames = 0;
        int remainderFrames = 0;
        long[] packetSizes = null;
        byte[] data = null;

        while (in.remaining() >= 12) {
            int type = in.getInt();
            long size = in.getLong();
            // The audio data chunk may be left open-ended when it is the last one.
            if (size == -1 && type == fourCc("data")) size = in.remaining();
            if (size < 0 || size > in.remaining()) throw new IOException("chunk passes the end");
            ByteBuffer chunk = in.slice();
            chunk.limit((int) size);
            in.position(in.position() + (int) size);

            if (type == fourCc("desc")) {
                sampleRate = chunk.getDouble();
                byte[] id = new byte[4];
                chunk.get(id);
                formatId = new String(id, java.nio.charset.StandardCharsets.US_ASCII);
                chunk.getInt(); // format flags
                bytesPerPacket = chunk.getInt();
                framesPerPacket = chunk.getInt();
                channels = chunk.getInt();
            } else if (type == fourCc("kuki")) {
                cookie = new byte[chunk.remaining()];
                chunk.get(cookie);
            } else if (type == fourCc("pakt")) {
                packetCount = chunk.getLong();
                validFrames = chunk.getLong();
                primingFrames = chunk.getInt();
                remainderFrames = chunk.getInt();
                if (packetCount < 0 || packetCount > chunk.remaining()) {
                    throw new IOException("packet table announces " + packetCount + " packets");
                }
                packetSizes = new long[(int) packetCount];
                for (int i = 0; i < packetSizes.length; i++) packetSizes[i] = varint(chunk);
            } else if (type == fourCc("data")) {
                chunk.getInt(); // edit count
                data = new byte[chunk.remaining()];
                chunk.get(data);
            }
        }
        if (formatId == null || cookie == null || packetSizes == null || data == null) {
            throw new IOException("missing desc, kuki, pakt or data chunk");
        }
        if (bytesPerPacket != 0 || framesPerPacket == 0) {
            throw new IOException("expected variable bytes and constant frames per packet");
        }

        List<byte[]> packets = new ArrayList<>(packetSizes.length);
        int at = 0;
        for (long size : packetSizes) {
            if (size > data.length - at) throw new IOException("packet passes the end of data");
            byte[] packet = new byte[(int) size];
            System.arraycopy(data, at, packet, 0, packet.length);
            packets.add(packet);
            at += packet.length;
        }
        return new AlacCafFile(sampleRate, formatId, framesPerPacket, channels, cookie,
                validFrames, primingFrames, remainderFrames, packets);
    }

    /**
     * The file {@link #parse} reads, written back: what lets the macOS decoder be asked what it
     * makes of packets no encoder produced.
     *
     * @param validFrames frames the packets hold, at most the configured length for each
     */
    static byte[] write(AlacDecoder.Config config, long validFrames, List<byte[]> packets) {
        byte[] cookie = cookie(config);
        ByteArrayOutputStream table = new ByteArrayOutputStream();
        int dataBytes = 0;
        for (byte[] packet : packets) {
            for (int shift = 28; shift > 0; shift -= 7) {
                if (packet.length >>> shift != 0) table.write(0x80 | (packet.length >>> shift));
            }
            table.write(packet.length & 0x7f);
            dataBytes += packet.length;
        }
        ByteBuffer out = ByteBuffer.allocate(8 + 12 + 32 + 12 + cookie.length + 12 + 24
                + table.size() + 12 + 4 + dataBytes);
        out.putInt(fourCc("caff")).putShort((short) 1).putShort((short) 0);
        out.putInt(fourCc("desc")).putLong(32).putDouble(config.sampleRate);
        // Format flag 1 says the source was 16 bits wide; the two zeros leave the packet size
        // and the bits per channel open, as for any compressed format.
        out.putInt(fourCc("alac")).putInt(1).putInt(0).putInt(config.frameLength);
        out.putInt(config.channels).putInt(0);
        out.putInt(fourCc("kuki")).putLong(cookie.length).put(cookie);
        out.putInt(fourCc("pakt")).putLong(24 + table.size()).putLong(packets.size());
        out.putLong(validFrames).putInt(0);
        out.putInt((int) (packets.size() * (long) config.frameLength - validFrames));
        out.put(table.toByteArray());
        out.putInt(fourCc("data")).putLong(4 + dataBytes).putInt(0);
        for (byte[] packet : packets) out.put(packet);
        return out.array();
    }

    /** The 24-byte configuration a file carries for this stream. */
    static byte[] cookie(AlacDecoder.Config config) {
        ByteBuffer out = ByteBuffer.allocate(24);
        out.putInt(config.frameLength).put((byte) 0).put((byte) config.bitDepth);
        out.put((byte) config.historyMult).put((byte) config.initialHistory);
        out.put((byte) config.riceLimit).put((byte) config.channels);
        out.putShort((short) config.maxRun).putInt(0).putInt(0).putInt(config.sampleRate);
        return out.array();
    }

    /** Seven bits per byte, most significant group first, top bit set on all but the last. */
    private static long varint(ByteBuffer in) {
        long value = 0;
        int b;
        do {
            b = in.get() & 0xff;
            value = (value << 7) | (b & 0x7f);
        } while ((b & 0x80) != 0);
        return value;
    }

    private static int fourCc(String code) {
        return (code.charAt(0) << 24) | (code.charAt(1) << 16) | (code.charAt(2) << 8)
                | code.charAt(3);
    }
}
