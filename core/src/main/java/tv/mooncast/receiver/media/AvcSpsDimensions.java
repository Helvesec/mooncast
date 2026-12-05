package tv.mooncast.receiver.media;

/**
 * Reads the progressive 8-bit 4:2:0 geometry prefix of H.264 sequence parameter sets.
 *
 * <p>Implementation from ITU-T H.264 (08/2024), clauses 7.3.1, 7.3.2.1.1
 * and 7.4.2.1.1 (https://www.itu.int/rec/T-REC-H.264-202408-I/en). This deliberately
 * does not parse VUI or certify the complete bitstream; MediaCodec still validates it.
 */
public final class AvcSpsDimensions {
    private static final int MAX_CODED_WIDTH = 4096;
    private static final int MAX_CODED_HEIGHT = 4096;
    private static final int MAX_REF_FRAMES = 16;

    public final int width;
    public final int height;

    private AvcSpsDimensions(int width, int height) {
        this.width = width;
        this.height = height;
    }

    /** The CSD is constructed by AvcDecoderConfig, with one start code per base SPS. */
    public static AvcSpsDimensions parseCsd(byte[] csd, int spsCount) {
        if (csd == null || spsCount < 1 || spsCount > 32) throw invalid();
        int start = 0;
        AvcSpsDimensions first = null;
        for (int i = 0; i < spsCount; i++) {
            if (!startCodeAt(csd, start)) throw invalid();
            int nalStart = start + 4;
            int next = findStartCode(csd, nalStart);
            int nalEnd = next < 0 ? csd.length : next;
            AvcSpsDimensions current = parseNal(csd, nalStart, nalEnd);
            if (first == null) first = current;
            else if (first.width != current.width || first.height != current.height) {
                throw invalid();
            }
            if (i + 1 < spsCount && next < 0) throw invalid();
            start = next;
        }
        return first;
    }

    private static AvcSpsDimensions parseNal(byte[] nal, int start, int end) {
        if (end - start < 2 || (nal[start] & 0x80) != 0
                || (nal[start] & 0x1f) != 7) throw invalid();
        Bits bits = new Bits(unescape(nal, start + 1, end));
        int profile = bits.read(8);
        int compatibility = bits.read(8);
        bits.read(8); // level_idc
        if ((compatibility & 3) != 0 || !supportedProfile(profile)) throw invalid();
        if (bits.ue() > 31) throw invalid(); // seq_parameter_set_id

        if (profile == 100) {
            if (bits.ue() != 1 || bits.ue() != 0 || bits.ue() != 0) throw invalid();
            bits.read(1); // qpprime_y_zero_transform_bypass_flag
            if (bits.read(1) != 0) skipScalingLists(bits);
        }

        if (bits.ue() > 12) throw invalid(); // log2_max_frame_num_minus4
        int pocType = bits.ue();
        if (pocType == 0) {
            if (bits.ue() > 12) throw invalid();
        } else if (pocType == 1) {
            bits.read(1); // delta_pic_order_always_zero_flag
            bits.se(); // offset_for_non_ref_pic
            bits.se(); // offset_for_top_to_bottom_field
            int count = bits.ue();
            if (count > 255) throw invalid();
            for (int i = 0; i < count; i++) bits.se();
        } else if (pocType != 2) {
            throw invalid();
        }
        if (bits.ue() > MAX_REF_FRAMES) throw invalid();
        bits.read(1); // gaps_in_frame_num_value_allowed_flag
        long codedWidth = ((long) bits.ue() + 1) * 16;
        long codedHeight = ((long) bits.ue() + 1) * 16;
        if (codedWidth > MAX_CODED_WIDTH || codedHeight > MAX_CODED_HEIGHT) throw invalid();
        if (bits.read(1) != 1) throw invalid(); // frame_mbs_only_flag; fields unsupported
        bits.read(1); // direct_8x8_inference_flag

        long left = 0;
        long right = 0;
        long top = 0;
        long bottom = 0;
        if (bits.read(1) == 1) {
            left = bits.ue();
            right = bits.ue();
            top = bits.ue();
            bottom = bits.ue();
        }
        // ChromaArrayType=1 and progressive pictures: CropUnitX=2, CropUnitY=2.
        long width = codedWidth - 2 * (left + right);
        long height = codedHeight - 2 * (top + bottom);
        if (width < 1 || height < 1) throw invalid();

        int vuiPresent = bits.read(1);
        if (vuiPresent == 0) bits.requireTrailingBits();
        else if (!bits.hasRemaining()) throw invalid();
        return new AvcSpsDimensions((int) width, (int) height);
    }

    private static boolean supportedProfile(int profile) {
        return profile == 66 || profile == 77 || profile == 88 || profile == 100;
    }

    private static void skipScalingLists(Bits bits) {
        for (int i = 0; i < 8; i++) {
            if (bits.read(1) == 0) continue;
            int last = 8;
            int next = 8;
            int size = i < 6 ? 16 : 64;
            for (int j = 0; j < size; j++) {
                if (next != 0) {
                    int delta = bits.se();
                    if (delta < -128 || delta > 127) throw invalid();
                    next = (last + delta + 256) % 256;
                }
                last = next == 0 ? last : next;
            }
        }
    }

    private static byte[] unescape(byte[] source, int start, int end) {
        byte[] decoded = new byte[end - start];
        int used = 0;
        int zeros = 0;
        for (int i = start; i < end; i++) {
            int value = source[i] & 0xff;
            if (zeros >= 2) {
                if (value == 3) {
                    if (i + 1 == end || (source[i + 1] & 0xff) > 3) throw invalid();
                    zeros = 0;
                    continue;
                }
                if (value < 3) throw invalid();
            }
            decoded[used++] = source[i];
            zeros = value == 0 ? Math.min(2, zeros + 1) : 0;
        }
        byte[] result = new byte[used];
        System.arraycopy(decoded, 0, result, 0, used);
        return result;
    }

    private static boolean startCodeAt(byte[] bytes, int offset) {
        return offset >= 0 && offset <= bytes.length - 4
                && bytes[offset] == 0 && bytes[offset + 1] == 0
                && bytes[offset + 2] == 0 && bytes[offset + 3] == 1;
    }

    private static int findStartCode(byte[] bytes, int from) {
        for (int i = from; i <= bytes.length - 4; i++) {
            if (startCodeAt(bytes, i)) return i;
        }
        return -1;
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Unsupported or malformed H.264 SPS geometry");
    }

    private static final class Bits {
        private final byte[] data;
        private int position;

        Bits(byte[] data) { this.data = data; }

        boolean hasRemaining() { return position < data.length * 8; }

        int read(int count) {
            if (count < 1 || count > 8 || data.length * 8 - position < count) throw invalid();
            int result = 0;
            for (int i = 0; i < count; i++) {
                result = (result << 1) | ((data[position >>> 3] >>> (7 - (position & 7))) & 1);
                position++;
            }
            return result;
        }

        int ue() {
            int zeroBits = 0;
            while (read(1) == 0) {
                if (++zeroBits > 30) throw invalid();
            }
            int remainder = 0;
            for (int i = 0; i < zeroBits; i++) remainder = (remainder << 1) | read(1);
            return ((1 << zeroBits) - 1) + remainder;
        }

        int se() {
            int code = ue();
            return (code & 1) == 0 ? -(code / 2) : (code + 1) / 2;
        }

        void requireTrailingBits() {
            if (read(1) != 1) throw invalid();
            while ((position & 7) != 0) {
                if (read(1) != 0) throw invalid();
            }
            if (hasRemaining()) throw invalid();
        }
    }
}
