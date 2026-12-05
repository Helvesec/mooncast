package tv.mooncast.receiver.harness;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * An H.264 elementary stream read from an Annex B file and cut into what a sender puts on the
 * wire: one decoder configuration record, then one access unit per picture.
 *
 * <p>Parameter sets travel in the configuration record only, as a sender does; access unit
 * delimiters are dropped. Everything else (slices, supplemental information) stays, in file
 * order, so a receiver can be checked byte for byte against {@link AccessUnit#annexB()}.
 */
public final class H264Clip {
    private static final int NAL_SLICE = 1;
    private static final int NAL_IDR_SLICE = 5;
    private static final int NAL_SPS = 7;
    private static final int NAL_PPS = 8;
    private static final int NAL_DELIMITER = 9;
    private static final byte[] START_CODE = {0, 0, 0, 1};

    /** One coded picture. */
    public static final class AccessUnit {
        private final List<byte[]> units;
        public final boolean keyFrame;

        private AccessUnit(List<byte[]> units, boolean keyFrame) {
            this.units = units;
            this.keyFrame = keyFrame;
        }

        /** Each NAL unit behind a four-byte big-endian length: the form sent to a receiver. */
        public byte[] lengthPrefixed() {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            for (byte[] unit : units) {
                out.write(unit.length >>> 24);
                out.write(unit.length >>> 16);
                out.write(unit.length >>> 8);
                out.write(unit.length);
                out.write(unit, 0, unit.length);
            }
            return out.toByteArray();
        }

        /** Each NAL unit behind a four-byte start code: the form a receiver hands to a decoder. */
        public byte[] annexB() {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            for (byte[] unit : units) {
                out.write(START_CODE, 0, START_CODE.length);
                out.write(unit, 0, unit.length);
            }
            return out.toByteArray();
        }
    }

    private final byte[] sps;
    private final byte[] pps;
    private final List<AccessUnit> accessUnits;

    private H264Clip(byte[] sps, byte[] pps, List<AccessUnit> accessUnits) {
        this.sps = sps;
        this.pps = pps;
        this.accessUnits = Collections.unmodifiableList(accessUnits);
    }

    public static H264Clip read(File file) throws IOException {
        return parse(Files.readAllBytes(file.toPath()));
    }

    public static H264Clip parse(byte[] annexB) throws ClipFormatException {
        byte[] sps = null;
        byte[] pps = null;
        List<AccessUnit> pictures = new ArrayList<>();
        List<byte[]> current = new ArrayList<>();
        boolean currentHasSlice = false;
        boolean currentHasIdr = false;
        for (byte[] unit : split(annexB)) {
            int type = unit[0] & 0x1f;
            boolean slice = type == NAL_SLICE || type == NAL_IDR_SLICE;
            // A picture ends where something that can only open the next one appears: a
            // delimiter, a parameter set or supplemental information after its slices, or a
            // slice that starts again at the first macroblock.
            boolean opensPicture = slice ? startsAtFirstMacroblock(unit) : type > NAL_IDR_SLICE;
            if (currentHasSlice && opensPicture) {
                pictures.add(new AccessUnit(current, currentHasIdr));
                current = new ArrayList<>();
                currentHasSlice = false;
                currentHasIdr = false;
            }
            if (type == NAL_SPS) {
                if (sps != null && !Arrays.equals(sps, unit)) {
                    throw new ClipFormatException("The stream changes its sequence parameters");
                }
                sps = unit;
            } else if (type == NAL_PPS) {
                if (pps != null && !Arrays.equals(pps, unit)) {
                    throw new ClipFormatException("The stream changes its picture parameters");
                }
                pps = unit;
            } else if (type != NAL_DELIMITER) {
                current.add(unit);
                currentHasSlice |= slice;
                currentHasIdr |= type == NAL_IDR_SLICE;
            }
        }
        if (currentHasSlice) pictures.add(new AccessUnit(current, currentHasIdr));
        if (sps == null || pps == null) {
            throw new ClipFormatException("No sequence and picture parameter sets in the stream");
        }
        if (sps.length < 4) throw new ClipFormatException("Sequence parameter set too short");
        if (pictures.isEmpty()) throw new ClipFormatException("No picture in the stream");
        if (!pictures.get(0).keyFrame) {
            throw new ClipFormatException("The stream does not start with a key frame");
        }
        return new H264Clip(sps, pps, pictures);
    }

    public List<AccessUnit> accessUnits() { return accessUnits; }

    /**
     * The decoder configuration record ("avcC") for this stream: profile, compatibility and
     * level copied from the sequence parameter set, four-byte NAL lengths, one set of each kind.
     */
    public byte[] decoderConfiguration() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(1);
        out.write(sps[1]);
        out.write(sps[2]);
        out.write(sps[3]);
        out.write(0xfc | 3);
        out.write(0xe0 | 1);
        out.write(sps.length >>> 8);
        out.write(sps.length);
        out.write(sps, 0, sps.length);
        out.write(1);
        out.write(pps.length >>> 8);
        out.write(pps.length);
        out.write(pps, 0, pps.length);
        return out.toByteArray();
    }

    /** The sequence parameter set behind a start code, as a receiver reports it. */
    public byte[] spsAnnexB() { return withStartCode(sps); }

    /** The picture parameter set behind a start code, as a receiver reports it. */
    public byte[] ppsAnnexB() { return withStartCode(pps); }

    private static byte[] withStartCode(byte[] unit) {
        byte[] out = Arrays.copyOf(START_CODE, START_CODE.length + unit.length);
        System.arraycopy(unit, 0, out, START_CODE.length, unit.length);
        return out;
    }

    /**
     * The slice header begins with {@code first_mb_in_slice} as an Exp-Golomb code, and the
     * code of zero is a single 1 bit: the top bit of the byte after the NAL header.
     */
    private static boolean startsAtFirstMacroblock(byte[] slice) {
        return slice.length > 1 && (slice[1] & 0x80) != 0;
    }

    /** NAL units between start codes of three or four bytes, without their trailing zero bytes. */
    private static List<byte[]> split(byte[] stream) throws ClipFormatException {
        List<byte[]> units = new ArrayList<>();
        int start = -1;
        int i = 0;
        while (i + 2 < stream.length) {
            if (stream[i] == 0 && stream[i + 1] == 0 && stream[i + 2] == 1) {
                if (start >= 0) addUnit(units, stream, start, i);
                start = i + 3;
                i += 3;
            } else {
                i++;
            }
        }
        if (start < 0) throw new ClipFormatException("No start code: not an Annex B stream");
        addUnit(units, stream, start, stream.length);
        return units;
    }

    private static void addUnit(List<byte[]> units, byte[] stream, int from, int to)
            throws ClipFormatException {
        // Zero bytes before a start code belong to that start code, never to the unit: a unit
        // always ends with the stop bit of its payload.
        while (to > from && stream[to - 1] == 0) to--;
        if (to == from) return;
        if ((stream[from] & 0x80) != 0) throw new ClipFormatException("Malformed NAL unit header");
        units.add(Arrays.copyOfRange(stream, from, to));
    }
}
