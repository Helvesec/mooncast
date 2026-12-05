package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.util.Arrays;
import java.util.HexFormat;
import org.junit.Test;
import tv.mooncast.receiver.protocol.AvcDecoderConfig;

public final class AvcSpsDimensionsTest {
    // ffprobe independently reports 1280x720, High 1280x720, High 1278x718.
    // The first avcC is from app/src/debug/assets/synthetic-720p30.mp4.
    // The others were generated with ffmpeg/libx264; no encoder code is included.
    private static final String BASELINE =
            "0142c01fffe100176742c01fda014016ec0440000003004000000f03c60ca8"
                    + "01000568ce025c80";
    private static final String HIGH =
            "0164001fffe100196764001face4014016ec0440000003004000000f03c60c44"
                    + "8001000668ebe3cb22c0fdf8f800";
    private static final String HIGH_CROP =
            "0164001fffe1001a6764001face4014016faac0440000003004000000f03c60c"
                    + "448001000668ebe3cb22c0fdf8f800";

    @Test public void matchesIndependentBaselineHighAndCroppedDimensions() throws Exception {
        assertDimensions(BASELINE, 1280, 720);
        assertDimensions(HIGH, 1280, 720);
        assertDimensions(HIGH_CROP, 1278, 718);
    }

    // Generated with ffmpeg/libx264 from a test pattern; ffprobe reports the same sizes.
    private static final String FULL_HD =
            "01640028ffe1001b67640028acb200f0044fcb8088000003000800000301e078c1"
                    + "924001000668ebc3cb22c0fdf8f800";
    private static final String PORTRAIT =
            "01640028ffe1001b67640028acb20088078f2f8088000003000800000301e078c1"
                    + "924001000668ebc3cb22c0fdf8f800";
    private static final String ULTRA_HD =
            "01640033ffe1001967640033acb200780087d80880000003008000001e078c1924"
                    + "01000668ebc3cb22c0fdf8f800";

    // Sent by an iPhone 18 on iOS 27.2 when it mirrors its screen.
    private static final String IPHONE =
            "01640020ffe1001227640020ac13145020022788966e021a020401000428ee3cb002000000";

    @Test public void readsTheSizeAnIphoneMirrorsAt() throws Exception {
        AvcDecoderConfig config = AvcDecoderConfig.parse(HexFormat.of().parseHex(IPHONE));
        AvcSpsDimensions size = AvcSpsDimensions.parseCsd(config.spsCsd(), config.spsCount());
        // A portrait screen fitted into the height of the 1920x1080 display the receiver offers.
        assertEquals(498, size.width);
        assertEquals(1080, size.height);
    }

    @Test public void acceptsSizesAboveHdAndPortrait() throws Exception {
        assertDimensions(FULL_HD, 1920, 1080);
        assertDimensions(PORTRAIT, 1080, 1920);
        assertDimensions(ULTRA_HD, 3840, 2160);
    }

    @Test public void parsesMinimalProgressiveSpsAndRejectsFields() {
        AvcSpsDimensions plain = parseNal(minimalSps(40, 30, true, 0, 0));
        assertEquals(640, plain.width);
        assertEquals(480, plain.height);

        AvcSpsDimensions cropped = parseNal(minimalSps(40, 30, true, 1, 1));
        assertEquals(638, cropped.width);
        assertEquals(478, cropped.height);

        assertThrows(IllegalArgumentException.class,
                () -> parseNal(minimalSps(40, 30, false, 0, 0)));
        assertThrows(IllegalArgumentException.class,
                () -> parseNal(minimalSps(40, 30, true, 320, 0)));
    }

    @Test public void rejectsTruncatedPrefixAndInvalidEscape() throws Exception {
        byte[] sps = AvcDecoderConfig.parse(HexFormat.of().parseHex(HIGH)).spsCsd();
        assertThrows(IllegalArgumentException.class,
                () -> AvcSpsDimensions.parseCsd(Arrays.copyOf(sps, 10), 1));
        byte[] invalidEscape = sps.clone();
        int escape = -1;
        for (int i = 4; i < sps.length - 3; i++) {
            if (sps[i] == 0 && sps[i + 1] == 0 && sps[i + 2] == 3) {
                escape = i + 3;
                break;
            }
        }
        if (escape < 0) throw new AssertionError("Fixture lacks an escape byte");
        invalidEscape[escape] = 4;
        assertThrows(IllegalArgumentException.class,
                () -> AvcSpsDimensions.parseCsd(invalidEscape, 1));
    }

    @Test public void rejectsContradictorySpsInOneDecoderConfiguration() throws Exception {
        byte[] first = AvcDecoderConfig.parse(HexFormat.of().parseHex(HIGH)).spsCsd();
        byte[] second = AvcDecoderConfig.parse(HexFormat.of().parseHex(HIGH_CROP)).spsCsd();
        byte[] both = new byte[first.length + second.length];
        System.arraycopy(first, 0, both, 0, first.length);
        System.arraycopy(second, 0, both, first.length, second.length);
        assertThrows(IllegalArgumentException.class,
                () -> AvcSpsDimensions.parseCsd(both, 2));
    }

    private static void assertDimensions(String avcCHex, int width, int height) throws Exception {
        AvcDecoderConfig config = AvcDecoderConfig.parse(HexFormat.of().parseHex(avcCHex));
        AvcSpsDimensions actual = AvcSpsDimensions.parseCsd(config.spsCsd(), config.spsCount());
        assertEquals(width, actual.width);
        assertEquals(height, actual.height);
    }

    private static AvcSpsDimensions parseNal(byte[] nal) {
        byte[] csd = new byte[4 + nal.length];
        csd[3] = 1;
        System.arraycopy(nal, 0, csd, 4, nal.length);
        return AvcSpsDimensions.parseCsd(csd, 1);
    }

    /** Small independent fixture writer for the H.264 baseline SPS syntax. */
    private static byte[] minimalSps(int widthMbs, int heightMbs, boolean progressive,
            int cropRight, int cropBottom) {
        StringBuilder bits = new StringBuilder();
        appendBits(bits, 66, 8); // Baseline profile
        appendBits(bits, 0, 8);  // compatibility flags
        appendBits(bits, 30, 8); // level
        appendUe(bits, 0); // SPS ID
        appendUe(bits, 0); // log2_max_frame_num_minus4
        appendUe(bits, 0); // POC type
        appendUe(bits, 0); // log2_max_pic_order_cnt_lsb_minus4
        appendUe(bits, 1); // max_num_ref_frames
        bits.append('0'); // gaps_in_frame_num_value_allowed_flag
        appendUe(bits, widthMbs - 1);
        appendUe(bits, heightMbs - 1);
        bits.append(progressive ? '1' : '0');
        if (!progressive) bits.append('0'); // mb_adaptive_frame_field_flag
        bits.append('1'); // direct_8x8_inference_flag
        boolean cropped = cropRight != 0 || cropBottom != 0;
        bits.append(cropped ? '1' : '0');
        if (cropped) {
            appendUe(bits, 0);
            appendUe(bits, cropRight);
            appendUe(bits, 0);
            appendUe(bits, cropBottom);
        }
        bits.append('0'); // vui_parameters_present_flag
        bits.append('1'); // rbsp_stop_one_bit
        while ((bits.length() & 7) != 0) bits.append('0');
        byte[] nal = new byte[1 + bits.length() / 8];
        nal[0] = 0x67;
        for (int i = 0; i < bits.length(); i += 8) {
            nal[1 + i / 8] = (byte) Integer.parseInt(bits.substring(i, i + 8), 2);
        }
        return nal;
    }

    private static void appendUe(StringBuilder bits, int value) {
        String binary = Integer.toBinaryString(value + 1);
        for (int i = 1; i < binary.length(); i++) bits.append('0');
        bits.append(binary);
    }

    private static void appendBits(StringBuilder bits, int value, int count) {
        for (int i = count - 1; i >= 0; i--) bits.append(((value >>> i) & 1) == 1 ? '1' : '0');
    }
}
