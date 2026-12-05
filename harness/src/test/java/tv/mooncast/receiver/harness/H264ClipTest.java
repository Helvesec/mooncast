package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.util.List;
import org.junit.Test;

/** The sender's reading of an Annex B file, on a stream small enough to write by hand. */
public final class H264ClipTest {
    private static final byte[] DELIMITER = {0x09, (byte) 0xf0};
    private static final byte[] SPS = {0x67, 0x64, 0x00, 0x1e, (byte) 0xac};
    private static final byte[] PPS = {0x68, (byte) 0xee, 0x3c};
    private static final byte[] SEI = {0x06, 0x05, 0x01, (byte) 0x80};
    /** Slices: the top bit of the second byte says the slice starts at the first macroblock. */
    private static final byte[] KEY_SLICE_FIRST = {0x65, (byte) 0x88, 0x11};
    private static final byte[] KEY_SLICE_SECOND = {0x65, 0x10, 0x22};
    private static final byte[] SLICE_A = {0x41, (byte) 0x9a, 0x33};
    private static final byte[] SLICE_B = {0x41, (byte) 0x9a, 0x44};
    private static final byte[] SLICE_C = {0x41, (byte) 0x9a, 0x55};

    @Test public void picturesAreCutWhereTheNextOneCanOnlyBegin() throws Exception {
        H264Clip clip = H264Clip.parse(stream(
                long4(DELIMITER), long4(SPS), long4(PPS), short3(SEI),
                short3(KEY_SLICE_FIRST), short3(KEY_SLICE_SECOND),
                long4(DELIMITER), short3(SLICE_A),
                short3(SLICE_B),
                long4(SPS), long4(PPS), short3(SEI), short3(SLICE_C)));

        List<H264Clip.AccessUnit> pictures = clip.accessUnits();
        assertEquals(4, pictures.size());
        assertTrue(pictures.get(0).keyFrame);
        assertArrayEquals("a picture of two slices stays whole, behind its supplemental data",
                stream(long4(SEI), long4(KEY_SLICE_FIRST), long4(KEY_SLICE_SECOND)),
                pictures.get(0).annexB());
        assertArrayEquals(stream(long4(SLICE_A)), pictures.get(1).annexB());
        assertArrayEquals("a slice that starts again at the first macroblock is a new picture",
                stream(long4(SLICE_B)), pictures.get(2).annexB());
        assertArrayEquals("repeated parameter sets are not sent with the picture",
                stream(long4(SEI), long4(SLICE_C)), pictures.get(3).annexB());
        assertFalse(pictures.get(1).keyFrame || pictures.get(2).keyFrame || pictures.get(3).keyFrame);
    }

    @Test public void accessUnitsAreSentAsLengthPrefixedUnits() throws Exception {
        H264Clip clip = H264Clip.parse(stream(long4(SPS), long4(PPS), long4(SEI),
                long4(KEY_SLICE_FIRST)));

        assertArrayEquals(new byte[] {0, 0, 0, 4, 0x06, 0x05, 0x01, (byte) 0x80,
            0, 0, 0, 3, 0x65, (byte) 0x88, 0x11}, clip.accessUnits().get(0).lengthPrefixed());
    }

    @Test public void theDecoderConfigurationCarriesBothParameterSets() throws Exception {
        H264Clip clip = H264Clip.parse(stream(long4(SPS), long4(PPS), long4(KEY_SLICE_FIRST)));

        assertArrayEquals(new byte[] {
            1, 0x64, 0x00, 0x1e, (byte) 0xff, (byte) 0xe1,
            0, 5, 0x67, 0x64, 0x00, 0x1e, (byte) 0xac,
            1, 0, 3, 0x68, (byte) 0xee, 0x3c}, clip.decoderConfiguration());
        assertArrayEquals(stream(long4(SPS)), clip.spsAnnexB());
        assertArrayEquals(stream(long4(PPS)), clip.ppsAnnexB());
    }

    @Test public void streamsTheSenderCannotPlayAreRefused() {
        assertThrows("no start code", ClipFormatException.class,
                () -> H264Clip.parse(new byte[] {1, 2, 3, 4, 5}));
        assertThrows("no parameter sets", ClipFormatException.class,
                () -> H264Clip.parse(stream(long4(KEY_SLICE_FIRST))));
        assertThrows("no picture", ClipFormatException.class,
                () -> H264Clip.parse(stream(long4(SPS), long4(PPS))));
        assertThrows("no key frame first", ClipFormatException.class,
                () -> H264Clip.parse(stream(long4(SPS), long4(PPS), long4(SLICE_A))));
        byte[] otherSps = {0x67, 0x42, 0x00, 0x1e, (byte) 0xac};
        assertThrows("parameters that change", ClipFormatException.class,
                () -> H264Clip.parse(stream(long4(SPS), long4(PPS), long4(KEY_SLICE_FIRST),
                        long4(otherSps), long4(SLICE_A))));
    }

    private static byte[] long4(byte[] unit) {
        return stream(new byte[] {0, 0, 0, 1}, unit);
    }

    private static byte[] short3(byte[] unit) {
        return stream(new byte[] {0, 0, 1}, unit);
    }

    private static byte[] stream(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) out.write(part, 0, part.length);
        return out.toByteArray();
    }
}
