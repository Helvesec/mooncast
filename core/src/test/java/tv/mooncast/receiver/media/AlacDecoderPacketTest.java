package tv.mooncast.receiver.media;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.util.Arrays;
import java.util.Random;
import org.junit.Test;

/**
 * Packets written by hand, for the layouts the encoders at hand do not produce and for the
 * packets that must be refused. The expectations here are this decoder's reading of the
 * format; {@link AlacCraftedPacketTest} holds the hand-built packets that the macOS decoder
 * was given too, with what it rendered.
 */
public final class AlacDecoderPacketTest {
    private static final String STEREO = "96 352 0 16 40 10 14 2 255 0 0 44100";
    private static final String MONO = "96 352 0 16 40 10 14 1 255 0 0 44100";

    @Test public void verbatimAirPlayPacketOf352StereoFrames() throws Exception {
        short[] expected = new short[352 * 2];
        Random random = new Random(352);
        for (int i = 0; i < expected.length; i++) expected[i] = (short) random.nextInt();
        expected[0] = Short.MIN_VALUE;
        expected[1] = Short.MAX_VALUE;
        expected[2] = -1;

        AlacBitWriter packet = new AlacBitWriter().elementHeader(1, -1, true);
        for (short sample : expected) packet.write(sample, 16);
        byte[] bytes = packet.endMark().toPacket();
        assertEquals(3 + 352 * 4 + 1, bytes.length);

        short[] pcm = new short[352 * 2];
        assertEquals(352, decoder(STEREO).decode(bytes, 0, bytes.length, pcm));
        assertArrayEquals(expected, pcm);
    }

    @Test public void packetIsReadFromItsOffsetAndNotPastItsLength() throws Exception {
        byte[] packet = new AlacBitWriter().elementHeader(1, 2, true)
                .write(100, 16).write(-100, 16).write(7, 16).write(-7, 16).endMark().toPacket();
        byte[] framed = new byte[packet.length + 9];
        Arrays.fill(framed, (byte) 0xff);
        System.arraycopy(packet, 0, framed, 5, packet.length);

        short[] pcm = new short[352 * 2];
        assertEquals(2, decoder(STEREO).decode(framed, 5, packet.length, pcm));
        assertArrayEquals(new short[] {100, -100, 7, -7}, Arrays.copyOf(pcm, 4));
        // One sample short: the 0xff bytes that follow in the array must not stand in for it.
        assertReason(AlacException.Reason.TRUNCATED, STEREO, framed, 5, packet.length - 3);
    }

    @Test public void monoPacketThatStatesItsLength() throws Exception {
        byte[] packet = new AlacBitWriter().elementHeader(0, 3, true)
                .write(-32768, 16).write(32767, 16).write(1, 16).endMark().toPacket();
        short[] pcm = new short[352];
        assertEquals(3, decoder(MONO).decode(packet, 0, packet.length, pcm));
        assertArrayEquals(new short[] {-32768, 32767, 1}, Arrays.copyOf(pcm, 3));
    }

    @Test public void twoSingleChannelElementsFillAStereoFrame() throws Exception {
        byte[] packet = new AlacBitWriter()
                .elementHeader(0, 2, true).write(11, 16).write(12, 16)
                .elementHeader(0, 2, true).write(-21, 16).write(-22, 16)
                .endMark().toPacket();
        short[] pcm = new short[352 * 2];
        assertEquals(2, decoder(STEREO).decode(packet, 0, packet.length, pcm));
        assertArrayEquals(new short[] {11, -21, 12, -22}, Arrays.copyOf(pcm, 4));
    }

    @Test public void fillAndDataElementsAreSkipped() throws Exception {
        byte[] packet = new AlacBitWriter()
                .write(6, 3).write(2, 4).write(0xabcd, 16) // fill, 2 bytes
                .write(6, 3).write(15, 4).write(3, 8).write(-1, 32).write(-1, 32)
                .write(-1, 32).write(-1, 32).write(-1, 8) // fill, 15 + 3 - 1 = 17 bytes
                .write(4, 3).write(0, 4).write(0, 1).write(2, 8).write(0x5a5a, 16) // data
                .write(4, 3).write(0, 4).write(1, 1).write(1, 8) // data, 1 byte after
                .bits("11").write(0x77, 8) // the 2 bits that reach the next byte boundary
                .write(4, 3).write(0, 4).write(0, 1).write(255, 8).write(2, 8) // data, 257 bytes
                .write(new byte[257])
                .elementHeader(1, 1, true).write(1234, 16).write(-4321, 16)
                .endMark().toPacket();
        short[] pcm = new short[352 * 2];
        assertEquals(1, decoder(STEREO).decode(packet, 0, packet.length, pcm));
        assertArrayEquals(new short[] {1234, -4321}, Arrays.copyOf(pcm, 2));
    }

    @Test public void packetWithoutEndMarkStillDecodes() throws Exception {
        byte[] packet = new AlacBitWriter().elementHeader(1, 1, true)
                .write(5, 16).write(6, 16).toPacket();
        short[] pcm = new short[352 * 2];
        assertEquals(1, decoder(STEREO).decode(packet, 0, packet.length, pcm));
        assertArrayEquals(new short[] {5, 6}, Arrays.copyOf(pcm, 2));
    }

    /**
     * The four residuals 3, 1, 1, -2 as Rice codes with parameter 1, the value the initial
     * history gives and these magnitudes keep. With the differencing flag they are steps
     * between samples; without it, and with no predictor, they are the samples.
     */
    @Test public void differencedResidualsAreSummed() throws Exception {
        String residuals = "1111110 110 110 1110";
        short[] pcm = new short[352];
        byte[] plain = compressedMono(4, 0, residuals);
        assertEquals(4, decoder(MONO).decode(plain, 0, plain.length, pcm));
        assertArrayEquals(new short[] {3, 1, 1, -2}, Arrays.copyOf(pcm, 4));

        byte[] differenced = compressedMono(4, 1, residuals);
        assertEquals(4, decoder(MONO).decode(differenced, 0, differenced.length, pcm));
        assertArrayEquals(new short[] {3, 4, 5, 3}, Arrays.copyOf(pcm, 4));
    }

    private static byte[] compressedMono(int frames, int differencing, String residuals) {
        return new AlacBitWriter().elementHeader(0, frames, false)
                .write(0, 8).write(0, 8) // no mix
                .write(differencing, 4).write(0, 4) // denominator shift
                .write(4, 3).write(0, 5) // history factor 4/4, predictor order 0
                .bits(residuals).endMark().toPacket();
    }

    @Test public void malformedPacketsAreRejectedWithTheirReason() throws Exception {
        assertReason(AlacException.Reason.TRUNCATED, STEREO, new byte[0]);
        assertReason(AlacException.Reason.TRUNCATED, STEREO, new byte[] {0x20});
        // End mark before any channel.
        assertReason(AlacException.Reason.CORRUPT, STEREO, new AlacBitWriter().endMark());
        // End mark after padding and data that carried no channel.
        assertReason(AlacException.Reason.CORRUPT, STEREO, new AlacBitWriter()
                .write(6, 3).write(1, 4).write(0, 8)
                .write(4, 3).write(0, 4).write(0, 1).write(1, 8).write(0, 8).endMark());
        // A pair where one channel is configured, and a third channel where two are.
        assertReason(AlacException.Reason.CORRUPT, MONO, new AlacBitWriter()
                .elementHeader(1, 1, true).write(1, 16).write(2, 16).endMark());
        assertReason(AlacException.Reason.CORRUPT, STEREO, new AlacBitWriter()
                .elementHeader(0, 1, true).write(1, 16)
                .elementHeader(1, 1, true).write(2, 16).write(3, 16).endMark());
        // Reserved header bits.
        assertReason(AlacException.Reason.CORRUPT, STEREO, new AlacBitWriter()
                .write(1, 3).write(0, 4).write(1, 12).write(1, 4).write(0, 32));
        // More frames than the stream's frame length, then a length with its top bit set.
        assertReason(AlacException.Reason.CORRUPT, STEREO, new AlacBitWriter()
                .elementHeader(1, 353, true).write(0, 32));
        assertReason(AlacException.Reason.CORRUPT, STEREO, new AlacBitWriter()
                .write(1, 3).write(0, 4).write(0, 12).write(1, 1).write(0, 2).write(1, 1)
                .write(0x80000000, 32).write(0, 32));
        // Two elements that disagree on the frame count.
        assertReason(AlacException.Reason.CORRUPT, STEREO, new AlacBitWriter()
                .elementHeader(0, 2, true).write(1, 16).write(2, 16)
                .elementHeader(0, 1, true).write(3, 16).endMark());
        // A mixed pair whose weighted side is shifted by more bits than the product has.
        assertReason(AlacException.Reason.CORRUPT, STEREO, new AlacBitWriter()
                .elementHeader(1, 1, false).mix(32, 1).predictor(0, 0, 4, 0)
                .predictor(0, 0, 4, 0).bits("0 0"));
        assertReason(AlacException.Reason.CORRUPT, STEREO, new AlacBitWriter()
                .elementHeader(1, 1, false).mix(66, -4).predictor(0, 0, 4, 0)
                .predictor(0, 0, 4, 0).bits("0 0"));
        // Verbatim samples cut short.
        assertReason(AlacException.Reason.TRUNCATED, STEREO, new AlacBitWriter()
                .elementHeader(1, 2, true).write(1, 16).write(2, 16).write(3, 16));
        // A zero residual ("0") drops the history low enough for a run code; its 16-bit
        // escape then announces 400 zeros in a packet of 352 frames.
        assertReason(AlacException.Reason.CORRUPT, MONO, new AlacBitWriter()
                .elementHeader(0, -1, false).write(0, 16).write(0, 8).write(4, 3).write(0, 5)
                .bits("0 111111111").write(400, 16));
    }

    @Test public void unsupportedFeaturesAreNamed() throws Exception {
        // Coupling and program configuration elements.
        assertReason(AlacException.Reason.UNSUPPORTED, STEREO, new AlacBitWriter().write(2, 3)
                .write(0, 29));
        assertReason(AlacException.Reason.UNSUPPORTED, STEREO, new AlacBitWriter().write(5, 3)
                .write(0, 29));
        // Low bytes carried apart from the coded samples.
        assertReason(AlacException.Reason.UNSUPPORTED, STEREO, new AlacBitWriter()
                .write(1, 3).write(0, 4).write(0, 12).write(0, 1).write(1, 2).write(0, 1)
                .write(0, 32));
    }

    /** ffmpeg writes zero entropy parameters when told to store every frame verbatim. */
    @Test public void verbatimOnlyStreamDecodesAndRefusesACompressedFrame() throws Exception {
        String verbatimOnly = "96 352 0 16 0 0 0 1 0 0 0 44100";
        byte[] packet = new AlacBitWriter().elementHeader(0, 2, true)
                .write(-9, 16).write(9, 16).endMark().toPacket();
        short[] pcm = new short[352];
        assertEquals(2, decoder(verbatimOnly).decode(packet, 0, packet.length, pcm));
        assertArrayEquals(new short[] {-9, 9}, Arrays.copyOf(pcm, 2));
        // One zero residual: without a Rice parameter there is no telling how it is coded.
        byte[] compressed = compressedMono(1, 0, "0");
        assertReason(AlacException.Reason.CORRUPT, verbatimOnly, compressed);
        assertEquals(1, decoder(MONO).decode(compressed, 0, compressed.length, pcm));
        assertEquals(0, pcm[0]);
    }

    @Test public void callerMistakesAreNotReportedAsBadPackets() throws Exception {
        AlacDecoder decoder = decoder(STEREO);
        byte[] packet = new AlacBitWriter().elementHeader(1, 1, true)
                .write(5, 16).write(6, 16).endMark().toPacket();
        assertThrows(IllegalArgumentException.class,
                () -> decoder.decode(packet, 0, packet.length, new short[352 * 2 - 1]));
        assertThrows(IllegalArgumentException.class,
                () -> decoder.decode(packet, 1, packet.length, new short[352 * 2]));
        assertThrows(IllegalArgumentException.class,
                () -> decoder.decode(packet, -1, 2, new short[352 * 2]));
        assertThrows(IllegalArgumentException.class,
                () -> decoder.decode(null, 0, 0, new short[352 * 2]));
    }

    private static AlacDecoder decoder(String fmtp) throws AlacException {
        return new AlacDecoder(AlacDecoder.fromFmtp(fmtp));
    }

    private static void assertReason(AlacException.Reason expected, String fmtp,
            AlacBitWriter packet) throws AlacException {
        assertReason(expected, fmtp, packet.toPacket());
    }

    private static void assertReason(AlacException.Reason expected, String fmtp, byte[] packet)
            throws AlacException {
        assertReason(expected, fmtp, packet, 0, packet.length);
    }

    private static void assertReason(AlacException.Reason expected, String fmtp, byte[] packet,
            int offset, int length) throws AlacException {
        AlacDecoder decoder = decoder(fmtp);
        short[] pcm = new short[decoder.config().frameLength * decoder.config().channels];
        AlacException thrown = assertThrows(AlacException.class,
                () -> decoder.decode(packet, offset, length, pcm));
        assertEquals(thrown.getMessage(), expected, thrown.reason);
    }
}
