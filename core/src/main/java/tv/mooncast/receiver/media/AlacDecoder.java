package tv.mooncast.receiver.media;

/**
 * Decodes Apple Lossless packets to interleaved 16-bit PCM, for the audio-only AirPlay stream
 * (352 stereo samples per packet) and for the same codec in files.
 *
 * <p>Checked bit for bit against packets produced by the macOS
 * encoder and, for the layouts no encoder writes, against what the macOS decoder renders. One
 * instance decodes one stream on one thread; it owns its work buffers so that a packet costs
 * no allocation.
 *
 * <p>A packet is a sequence of elements, each carrying one channel or a pair, closed by an end
 * mark. Decoding stops as soon as every configured channel has been produced: nothing after
 * that point can carry audio, and a sender that leaves the end mark out is still played. An
 * end mark that comes earlier leaves the remaining channels silent, as the macOS decoder
 * plays such a packet; before any channel it leaves no frame count to go by, and the packet
 * is refused.
 */
public final class AlacDecoder {
    private static final int ELEMENT_SINGLE = 0;
    private static final int ELEMENT_PAIR = 1;
    private static final int ELEMENT_COUPLING = 2;
    private static final int ELEMENT_LFE = 3;
    private static final int ELEMENT_DATA = 4;
    private static final int ELEMENT_PROGRAM_CONFIG = 5;
    private static final int ELEMENT_FILL = 6;
    private static final int ELEMENT_END = 7;

    private static final int MAX_ORDER = 31;
    /** Bounds the work buffers a configuration can ask for; files use 4096. */
    private static final int MAX_FRAME_LENGTH = 1 << 16;
    private static final int MAX_CHANNELS = 8;
    /**
     * The longest Rice code is nine prefix bits and the parameter. Up to 16 that is 25 bits,
     * what any decoder holds in a 32-bit window whatever the bit it starts on; beyond, the
     * macOS decoder reads the code short, and no encoder goes there (they stop at 14).
     */
    private static final int MAX_RICE_LIMIT = 16;
    private static final int CONFIG_BYTES = 24;
    private static final int ATOM_HEADER_BYTES = 12;

    /** Stream parameters, from the codec's magic cookie or from the SDP of an AirPlay sender. */
    public static final class Config {
        /** Sample frames in every packet that does not state its own length. */
        public final int frameLength;
        public final int bitDepth;
        /** Weight of a new residual in the Rice parameter's running average ("pb"). */
        public final int historyMult;
        /** Starting value of that average ("mb"). */
        public final int initialHistory;
        /** Largest Rice parameter ("kb"). */
        public final int riceLimit;
        public final int channels;
        /** Carried by the format and unused by decoding. */
        public final int maxRun;
        public final int sampleRate;

        private Config(int frameLength, int bitDepth, int historyMult, int initialHistory,
                int riceLimit, int channels, int maxRun, int sampleRate) {
            this.frameLength = frameLength;
            this.bitDepth = bitDepth;
            this.historyMult = historyMult;
            this.initialHistory = initialHistory;
            this.riceLimit = riceLimit;
            this.channels = channels;
            this.maxRun = maxRun;
            this.sampleRate = sampleRate;
        }
    }

    /**
     * Reads the 24-byte codec configuration, alone or wrapped the way files store it: an
     * optional {@code frma} atom, then an {@code alac} atom header, then the configuration.
     */
    public static Config fromMagicCookie(byte[] cookie) throws AlacException {
        if (cookie == null) throw invalidConfig("no magic cookie");
        int offset = 0;
        if (hasAtom(cookie, offset, "frma")) offset += ATOM_HEADER_BYTES;
        if (hasAtom(cookie, offset, "alac")) offset += ATOM_HEADER_BYTES;
        if (cookie.length - offset < CONFIG_BYTES) {
            throw invalidConfig("magic cookie of " + cookie.length + " bytes is too short");
        }
        long frameLength = uint32(cookie, offset);
        int version = cookie[offset + 4] & 0xff;
        int bitDepth = cookie[offset + 5] & 0xff;
        int historyMult = cookie[offset + 6] & 0xff;
        int initialHistory = cookie[offset + 7] & 0xff;
        int riceLimit = cookie[offset + 8] & 0xff;
        int channels = cookie[offset + 9] & 0xff;
        int maxRun = ((cookie[offset + 10] & 0xff) << 8) | (cookie[offset + 11] & 0xff);
        // Bytes 12 to 19 are the largest packet and the average bit rate, both advisory.
        long sampleRate = uint32(cookie, offset + 20);
        return checked(frameLength, version, bitDepth, historyMult, initialHistory, riceLimit,
                channels, maxRun, sampleRate);
    }

    /**
     * Reads the numbers that follow {@code a=fmtp:} in the SDP of an AirPlay sender, for example
     * {@code "96 352 0 16 40 10 14 2 255 0 0 44100"}: payload type, then the fields of the magic
     * cookie in order.
     */
    public static Config fromFmtp(String parameters) throws AlacException {
        if (parameters == null) throw invalidConfig("no fmtp parameters");
        String[] fields = parameters.trim().split("\\s+");
        if (fields.length != 12) {
            throw invalidConfig("fmtp has " + fields.length + " fields instead of 12");
        }
        long[] values = new long[fields.length];
        for (int i = 0; i < fields.length; i++) {
            try {
                values[i] = Long.parseLong(fields[i]);
            } catch (NumberFormatException e) {
                throw invalidConfig("fmtp field " + i + " is not a number");
            }
            if (values[i] < 0 || values[i] > 0xffffffffL) {
                throw invalidConfig("fmtp field " + i + " is out of range");
            }
        }
        for (int i = 2; i <= 8; i++) {
            if (values[i] > 0xffff) throw invalidConfig("fmtp field " + i + " is out of range");
        }
        return checked(values[1], (int) values[2], (int) values[3], (int) values[4],
                (int) values[5], (int) values[6], (int) values[7], (int) values[8], values[11]);
    }

    /**
     * The configuration of a sender that announces only its packet size and sample rate, as
     * AirPlay does outside SDP: 16 bits and the entropy parameters Apple's encoder writes for
     * every stream, the ones of the fmtp line above.
     */
    public static Config standard(int frameLength, int channels, int sampleRate)
            throws AlacException {
        return checked(frameLength, 0, 16, 40, 10, 14, channels, 255, sampleRate);
    }

    private static Config checked(long frameLength, int version, int bitDepth, int historyMult,
            int initialHistory, int riceLimit, int channels, int maxRun, long sampleRate)
            throws AlacException {
        if (frameLength < 1 || frameLength > MAX_FRAME_LENGTH) {
            throw invalidConfig("frame length " + frameLength);
        }
        if (channels < 1 || channels > MAX_CHANNELS) {
            throw invalidConfig("channel count " + channels);
        }
        if (riceLimit > 255 || historyMult > 255 || initialHistory > 255) {
            throw invalidConfig("entropy parameters " + historyMult + " " + initialHistory
                    + " " + riceLimit);
        }
        if (sampleRate < 1 || sampleRate > Integer.MAX_VALUE) {
            throw invalidConfig("sample rate " + sampleRate);
        }
        if (version != 0) {
            throw new AlacException(AlacException.Reason.UNSUPPORTED,
                    "stream version " + version);
        }
        if (bitDepth != 16) {
            throw new AlacException(AlacException.Reason.UNSUPPORTED,
                    bitDepth + "-bit samples; only 16-bit streams are decoded");
        }
        if (riceLimit > MAX_RICE_LIMIT) {
            throw new AlacException(AlacException.Reason.UNSUPPORTED,
                    "Rice parameters up to " + riceLimit + "; they are decoded up to "
                            + MAX_RICE_LIMIT);
        }
        return new Config((int) frameLength, bitDepth, historyMult, initialHistory, riceLimit,
                channels, maxRun, (int) sampleRate);
    }

    private static boolean hasAtom(byte[] bytes, int offset, String type) {
        if (bytes.length - offset < ATOM_HEADER_BYTES + CONFIG_BYTES) return false;
        for (int i = 0; i < 4; i++) {
            if (bytes[offset + 4 + i] != type.charAt(i)) return false;
        }
        return true;
    }

    private static long uint32(byte[] bytes, int offset) {
        return ((bytes[offset] & 0xffL) << 24) | ((bytes[offset + 1] & 0xffL) << 16)
                | ((bytes[offset + 2] & 0xffL) << 8) | (bytes[offset + 3] & 0xffL);
    }

    private static AlacException invalidConfig(String detail) {
        return new AlacException(AlacException.Reason.INVALID_CONFIG, detail);
    }

    private final Config config;
    private final AlacBitReader bits = new AlacBitReader();
    private final int[] residuals;
    /** The two channels of an element before unmixing; a single channel uses the first. */
    private final int[] first;
    private final int[] second;
    private final short[][] coefficients = new short[2][MAX_ORDER];
    private final int[] order = new int[2];
    private final int[] differenced = new int[2];
    private final int[] denominatorShift = new int[2];
    private final int[] historyFactor = new int[2];
    /** How the encoder mixed the pair being decoded; a zero weight means it did not. */
    private int mixBits;
    private int mixWeight;

    public AlacDecoder(Config config) {
        if (config == null) throw new IllegalArgumentException("config");
        this.config = config;
        this.residuals = new int[config.frameLength];
        this.first = new int[config.frameLength];
        this.second = new int[config.frameLength];
    }

    public Config config() { return config; }

    /**
     * Decodes one packet into {@code pcm} as interleaved 16-bit samples, channels in the order
     * the packet carries them; channels the packet ends without are written as silence.
     *
     * @param pcm at least {@code frameLength * channels} long, whatever the packet holds
     * @return the number of sample frames written, {@code frameLength} unless the packet states
     *         a shorter length
     * @throws AlacException if the packet is truncated, corrupt or uses an unsupported feature;
     *         {@code pcm} then holds nothing usable
     */
    public int decode(byte[] packet, int offset, int length, short[] pcm) throws AlacException {
        if (packet == null || offset < 0 || length < 0 || length > packet.length - offset) {
            throw new IllegalArgumentException("packet range");
        }
        if (pcm == null || pcm.length < config.frameLength * config.channels) {
            throw new IllegalArgumentException("pcm shorter than one full frame");
        }
        if (length > AlacBitReader.MAX_BYTES) {
            throw new AlacException(AlacException.Reason.CORRUPT, "packet of " + length + " bytes");
        }
        bits.reset(packet, offset, length);
        int channel = 0;
        int frames = -1;
        while (channel < config.channels) {
            int element = bits.read(3);
            int width;
            switch (element) {
                case ELEMENT_SINGLE:
                case ELEMENT_LFE:
                    width = 1;
                    break;
                case ELEMENT_PAIR:
                    width = 2;
                    break;
                case ELEMENT_DATA:
                    skipData();
                    continue;
                case ELEMENT_FILL:
                    skipFill();
                    continue;
                case ELEMENT_END:
                    if (channel == 0) {
                        throw new AlacException(AlacException.Reason.CORRUPT,
                                "packet ends before any channel");
                    }
                    writeSilence(pcm, channel, frames);
                    return frames;
                case ELEMENT_COUPLING:
                case ELEMENT_PROGRAM_CONFIG:
                default:
                    throw new AlacException(AlacException.Reason.UNSUPPORTED,
                            "element type " + element);
            }
            if (width > config.channels - channel) {
                throw new AlacException(AlacException.Reason.CORRUPT,
                        "more channels than the " + config.channels + " configured");
            }
            int count = decodeElement(width);
            if (frames >= 0 && count != frames) {
                throw new AlacException(AlacException.Reason.CORRUPT,
                        "elements of " + frames + " and " + count + " frames in one packet");
            }
            frames = count;
            if (width == 2) writePair(pcm, channel, count);
            else writeSingle(pcm, channel, count);
            channel += width;
        }
        return frames;
    }

    /** Leaves the element's channels in {@link #first} and {@link #second}, still mixed. */
    private int decodeElement(int width) throws AlacException {
        bits.skip(4); // instance tag, only meaningful to a multichannel layout
        if (bits.read(12) != 0) {
            throw new AlacException(AlacException.Reason.CORRUPT, "reserved header bits set");
        }
        boolean hasLength = bits.read(1) != 0;
        int shiftedBytes = bits.read(2);
        boolean verbatim = bits.read(1) != 0;
        if (shiftedBytes != 0) {
            // Low bytes sent apart from the coded samples: an encoder does it above 16 bits.
            throw new AlacException(AlacException.Reason.UNSUPPORTED,
                    "samples split in " + shiftedBytes + " shifted bytes");
        }
        int count = config.frameLength;
        if (hasLength) {
            count = bits.read(32);
            if (count < 0 || count > config.frameLength) {
                throw new AlacException(AlacException.Reason.CORRUPT, "frame of "
                        + Integer.toUnsignedString(count) + " samples, above the configured "
                        + config.frameLength);
            }
        }
        if (verbatim) readVerbatim(width, count);
        else readCompressed(width, count);
        return count;
    }

    private void readVerbatim(int width, int count) throws AlacException {
        int depth = config.bitDepth;
        if (width == 2) {
            for (int i = 0; i < count; i++) {
                first[i] = bits.readSigned(depth);
                second[i] = bits.readSigned(depth);
            }
        } else {
            for (int i = 0; i < count; i++) first[i] = bits.readSigned(depth);
        }
        mixBits = 0;
        mixWeight = 0;
    }

    private void readCompressed(int width, int count) throws AlacException {
        if (config.riceLimit == 0) {
            // What an encoder that only writes verbatim frames puts in its configuration.
            throw new AlacException(AlacException.Reason.CORRUPT,
                    "compressed frame in a stream configured without a Rice parameter");
        }
        mixBits = bits.read(8);
        mixWeight = bits.readSigned(8);
        if (width == 2 && mixWeight != 0 && mixBits > 31) {
            // Past the width of the product there is no shift to agree on: the macOS decoder
            // itself renders such a pair three ways, by the frame count and the shift.
            throw new AlacException(AlacException.Reason.CORRUPT,
                    "pair mixed with a shift of " + mixBits + " bits");
        }
        for (int c = 0; c < width; c++) {
            differenced[c] = bits.read(4);
            denominatorShift[c] = bits.read(4);
            historyFactor[c] = bits.read(3);
            order[c] = bits.read(5);
            short[] taps = coefficients[c];
            for (int j = 0; j < order[c]; j++) taps[j] = (short) bits.read(16);
        }
        // The side channel of a pair is a difference and needs one more bit.
        int sampleBits = config.bitDepth + (width - 1);
        for (int c = 0; c < width; c++) {
            AlacResiduals.read(bits, residuals, count, sampleBits,
                    config.historyMult * historyFactor[c] / 4, config.initialHistory,
                    config.riceLimit);
            if (differenced[c] != 0) {
                AlacPredictor.rebuild(residuals, residuals, count, null,
                        AlacPredictor.FIRST_ORDER, sampleBits, 0);
            }
            AlacPredictor.rebuild(residuals, c == 0 ? first : second, count, coefficients[c],
                    order[c], sampleBits, denominatorShift[c]);
        }
    }

    private void writeSingle(short[] pcm, int channel, int count) {
        int step = config.channels;
        for (int i = 0, at = channel; i < count; i++, at += step) {
            pcm[at] = (short) first[i];
        }
    }

    /** Fills the channels from {@code channel} on, the ones a packet ended without. */
    private void writeSilence(short[] pcm, int channel, int count) {
        int step = config.channels;
        for (int i = 0, frame = 0; i < count; i++, frame += step) {
            for (int at = frame + channel; at < frame + step; at++) pcm[at] = 0;
        }
    }

    /**
     * Undoes the weighted mid/side mix the encoder chose for this element, if any.
     *
     * <p>A pair is coded one bit wider than its samples, so a damaged packet can decode to
     * values no 16-bit source held. They are clipped, each channel on its own, as the macOS
     * decoder clips a full AirPlay packet: a loud sample that folded over would change sign.
     */
    private void writePair(short[] pcm, int channel, int count) {
        int step = config.channels;
        if (mixWeight != 0) {
            for (int i = 0, at = channel; i < count; i++, at += step) {
                int side = second[i];
                int left = first[i] + side - ((mixWeight * side) >> mixBits);
                pcm[at] = clip(left);
                pcm[at + 1] = clip(left - side);
            }
        } else {
            for (int i = 0, at = channel; i < count; i++, at += step) {
                pcm[at] = clip(first[i]);
                pcm[at + 1] = clip(second[i]);
            }
        }
    }

    private static short clip(int sample) {
        return (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, sample));
    }

    /** A data element carries bytes for some other consumer. */
    private void skipData() throws AlacException {
        bits.skip(4);
        boolean aligned = bits.read(1) != 0;
        int count = bits.read(8);
        if (count == 255) count += bits.read(8);
        if (aligned) bits.skip(bits.remaining() & 7);
        bits.skip(count * 8);
    }

    /** A fill element is padding. */
    private void skipFill() throws AlacException {
        int count = bits.read(4);
        if (count == 15) count += bits.read(8) - 1;
        bits.skip(count * 8);
    }
}
