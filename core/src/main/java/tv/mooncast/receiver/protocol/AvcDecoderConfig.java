package tv.mooncast.receiver.protocol;

import java.util.ArrayList;
import java.util.List;

/**
 * Bounded AVCDecoderConfigurationRecord (avcC) reader. The record describes AVC
 * samples; it does not establish that an AirPlay packet contains such a record.
 * The returned CSD uses the start-code form required by Android MediaCodec.
 * See ISO/IEC 14496-15, AVCDecoderConfigurationRecord, and Android MediaCodec
 * codec-specific data documentation.
 */
public final class AvcDecoderConfig {
    public static final int MAX_CONFIG_BYTES = 128 * 1024;
    public static final int MAX_CSD_BYTES = 64 * 1024;
    private static final int MAX_SETS_PER_KIND = 32;
    private static final byte[] START_CODE = {0, 0, 0, 1};

    public final int profileIdc;
    public final int profileCompatibility;
    public final int levelIdc;
    public final int nalLengthBytes;
    private final byte[] spsCsd;
    private final byte[] ppsCsd;
    private final int spsCount;
    private final int ppsCount;

    private AvcDecoderConfig(int profileIdc, int profileCompatibility, int levelIdc,
            int nalLengthBytes, byte[] spsCsd, byte[] ppsCsd, int spsCount, int ppsCount) {
        this.profileIdc = profileIdc;
        this.profileCompatibility = profileCompatibility;
        this.levelIdc = levelIdc;
        this.nalLengthBytes = nalLengthBytes;
        this.spsCsd = spsCsd;
        this.ppsCsd = ppsCsd;
        this.spsCount = spsCount;
        this.ppsCount = ppsCount;
    }

    public byte[] spsCsd() { return spsCsd.clone(); }
    public byte[] ppsCsd() { return ppsCsd.clone(); }
    public int spsCount() { return spsCount; }
    public int ppsCount() { return ppsCount; }

    /**
     * Dimensions and display crop must come from a validated SPS parser or
     * separately negotiated control data; the avcC header does not carry them.
     */
    public static AvcDecoderConfig parse(byte[] record) throws AvcParseException {
        if (record == null || record.length == 0 || record.length > MAX_CONFIG_BYTES) {
            throw new AvcParseException(AvcParseException.Reason.INVALID_SIZE);
        }
        Cursor input = new Cursor(record);
        if (input.u8() != 1) {
            throw new AvcParseException(AvcParseException.Reason.INVALID_VERSION);
        }
        int profile = input.u8();
        int compatibility = input.u8();
        int level = input.u8();
        int lengthField = input.u8();
        if ((lengthField & 0xfc) != 0xfc) {
            throw new AvcParseException(AvcParseException.Reason.INVALID_FLAGS);
        }
        int nalLengthBytes = (lengthField & 3) + 1;
        if (nalLengthBytes == 3) {
            throw new AvcParseException(AvcParseException.Reason.UNSUPPORTED_NAL_LENGTH);
        }
        int spsField = input.u8();
        if ((spsField & 0xe0) != 0xe0) {
            throw new AvcParseException(AvcParseException.Reason.INVALID_FLAGS);
        }
        int spsCount = spsField & 0x1f;
        if (spsCount == 0) {
            throw new AvcParseException(AvcParseException.Reason.MISSING_PARAMETER_SETS);
        }
        List<byte[]> sps = readSets(input, spsCount, 7);
        int ppsCount = input.u8();
        if (ppsCount == 0) {
            throw new AvcParseException(AvcParseException.Reason.MISSING_PARAMETER_SETS);
        }
        List<byte[]> pps = readSets(input, ppsCount, 8);

        // For the high profiles the record may go on with an extension that carries SPS
        // extension units; its first three bytes then have their reserved bits set. A sender
        // may instead append bytes that are no such extension: an iPhone ends its record with
        // 02 00 00 00. The parameter sets are complete without them, so they are left alone.
        if (supportsExtension(profile) && input.startsExtension()) {
            input.u8();
            input.u8();
            input.u8();
            int extensionCount = input.u8();
            sps.addAll(readSets(input, extensionCount, 13));
            if (input.remaining() != 0) {
                throw new AvcParseException(AvcParseException.Reason.INVALID_SIZE);
            }
        }
        return new AvcDecoderConfig(profile, compatibility, level, nalLengthBytes,
                toCsd(sps), toCsd(pps), spsCount, ppsCount);
    }

    private static boolean supportsExtension(int profile) {
        return profile == 100 || profile == 110 || profile == 122 || profile == 144;
    }

    private static List<byte[]> readSets(Cursor input, int count, int requiredNalType)
            throws AvcParseException {
        if (count > MAX_SETS_PER_KIND) {
            throw new AvcParseException(AvcParseException.Reason.TOO_MANY_NALS);
        }
        List<byte[]> sets = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            int length = input.u16();
            if (length == 0) {
                throw new AvcParseException(AvcParseException.Reason.INVALID_NAL);
            }
            byte[] nal = input.bytes(length);
            if ((nal[0] & 0x80) != 0 || (nal[0] & 0x1f) != requiredNalType) {
                throw new AvcParseException(AvcParseException.Reason.INVALID_NAL);
            }
            sets.add(nal);
        }
        return sets;
    }

    private static byte[] toCsd(List<byte[]> sets) throws AvcParseException {
        long length = 0;
        for (byte[] set : sets) length += START_CODE.length + set.length;
        if (length > MAX_CSD_BYTES) {
            throw new AvcParseException(AvcParseException.Reason.INVALID_SIZE);
        }
        byte[] result = new byte[(int) length];
        int offset = 0;
        for (byte[] set : sets) {
            System.arraycopy(START_CODE, 0, result, offset, START_CODE.length);
            offset += START_CODE.length;
            System.arraycopy(set, 0, result, offset, set.length);
            offset += set.length;
        }
        return result;
    }

    private static final class Cursor {
        private final byte[] data;
        private int offset;

        Cursor(byte[] data) { this.data = data; }
        int remaining() { return data.length - offset; }

        /** True when the next bytes have the reserved bits of the high-profile extension. */
        boolean startsExtension() {
            return remaining() >= 4 && (data[offset] & 0xfc) == 0xfc
                    && (data[offset + 1] & 0xf8) == 0xf8 && (data[offset + 2] & 0xf8) == 0xf8;
        }

        int u8() throws AvcParseException {
            require(1);
            return data[offset++] & 0xff;
        }

        int u16() throws AvcParseException {
            require(2);
            int value = ((data[offset] & 0xff) << 8) | (data[offset + 1] & 0xff);
            offset += 2;
            return value;
        }

        byte[] bytes(int length) throws AvcParseException {
            require(length);
            byte[] value = new byte[length];
            System.arraycopy(data, offset, value, 0, length);
            offset += length;
            return value;
        }

        private void require(int length) throws AvcParseException {
            if (length > remaining()) {
                throw new AvcParseException(AvcParseException.Reason.TRUNCATED);
            }
        }
    }
}
