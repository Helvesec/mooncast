package tv.mooncast.receiver.media;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

/**
 * Hand-built packets with a second opinion. No encoder at hand writes these layouts, but the
 * macOS decoder reads them: each case is committed under {@code resources/alac/crafted} as the
 * CAF file this test builds and the WAV that afconvert decoded from it, and the decoder must
 * render the same samples.
 *
 * <p>To add a case, run this test with {@code ALAC_CRAFTED=<dir>}: it then writes the CAF
 * files there and compares nothing. {@code make-vectors.sh crafted <dir>} has afconvert decode
 * them, and both files of the case go under {@code resources/alac/crafted}.
 */
public final class AlacCraftedPacketTest {
    private static final String MONO = "96 352 0 16 40 10 14 1 255 0 0 44100";
    private static final String STEREO = "96 352 0 16 40 10 14 2 255 0 0 44100";

    /**
     * The writer itself: Rice codes short and escaped, runs of zeros, a value right after a
     * run. Once the macOS decoder reads these as written, the other cases can lean on it.
     */
    @Test public void residualsWrittenByHandAreReadAsTheMacDecoderReadsThem() throws Exception {
        AlacDecoder.Config mono = AlacDecoder.fromFmtp(MONO);
        assertRendered("rice_mono", mono, 12, new AlacBitWriter()
                .elementHeader(0, 12, false).mix(0, 0).predictor(0, 0, 4, 0)
                .residuals(mono, 1, 4, 3, 1, 0, 0, -2, 500, 0, 0, 0, 40, -41, -32768)
                .endMark().toPacket());

        AlacDecoder.Config stereo = AlacDecoder.fromFmtp(STEREO);
        assertRendered("rice_pair", stereo, 6, new AlacBitWriter()
                .elementHeader(1, 6, false).mix(0, 0).predictor(0, 0, 4, 0).predictor(0, 0, 4, 0)
                .residuals(stereo, 2, 4, 3, 1, 0, 0, -2, 32767)
                .residuals(stereo, 2, 4, -7, 0, 0, 0, 0, -32768)
                .endMark().toPacket());
    }

    /**
     * A stereo stream may send one channel and close the packet. The macOS decoder plays it
     * with the other channel silent, whatever a previous packet left in the buffer.
     */
    @Test public void channelsAPacketEndsWithoutAreSilent() throws Exception {
        AlacDecoder.Config stereo = AlacDecoder.fromFmtp(STEREO);
        byte[] oneOfTwo = new AlacBitWriter().elementHeader(0, 3, true)
                .write(11, 16).write(-12, 16).write(13, 16).endMark().toPacket();
        assertRendered("end_after_one_channel", stereo, 3, oneOfTwo);

        AlacDecoder decoder = new AlacDecoder(stereo);
        short[] pcm = new short[352 * 2];
        Arrays.fill(pcm, (short) 0x5555);
        assertEquals(3, decoder.decode(oneOfTwo, 0, oneOfTwo.length, pcm));
        assertArrayEquals(new short[] {11, 0, -12, 0, 13, 0, 0x5555},
                Arrays.copyOf(pcm, 7));

        AlacDecoder.Config three = AlacDecoder.fromFmtp("96 352 0 16 40 10 14 3 255 0 0 44100");
        byte[] oneOfThree = new AlacBitWriter().elementHeader(0, 2, true)
                .write(7, 16).write(8, 16).endMark().toPacket();
        short[] wide = new short[352 * 3];
        Arrays.fill(wide, (short) 0x5555);
        assertEquals(2, new AlacDecoder(three).decode(oneOfThree, 0, oneOfThree.length, wide));
        assertArrayEquals(new short[] {7, 0, 0, 8, 0, 0, 0x5555}, Arrays.copyOf(wide, 7));
    }

    /**
     * A pair's residuals are 17 bits wide: a damaged packet can decode outside the 16-bit
     * range, mixed or not. The macOS decoder clips there, and clips the right channel from the
     * unclipped left one. Sixteen frames, not fewer: it clips the frames it handles four at a
     * time, as in a whole AirPlay packet, and folds the odd ones left over, which nothing here
     * copies.
     */
    @Test public void pairSamplesOutsideTheRangeAreClipped() throws Exception {
        AlacDecoder.Config stereo = AlacDecoder.fromFmtp(STEREO);
        int[] mid = {32767, -32768, 30000, -30000, 0, 0, 65535, -65536,
            32760, -32760, 100, -100, 20000, -20000, 32767, -32768};
        int[] side = {10, -11, 60000, -60000, 40000, -40000, 65535, -65536,
            -7, 7, 50, -50, -30000, 30000, -3, 4};
        byte[] mixed = mixedPair(stereo, 1, 1, mid, side);
        byte[] plain = mixedPair(stereo, 0, 0, mid, side);
        assertRendered("clipped_pairs", stereo, 32, mixed, plain);

        short[] pcm = new short[352 * 2];
        new AlacDecoder(stereo).decode(mixed, 0, mixed.length, pcm);
        // 30000 + 60000 - 30000 is clipped; the right channel, 60000 less, is not.
        assertArrayEquals(new short[] {32767, 0, -32768, 0}, Arrays.copyOfRange(pcm, 4, 8));
        new AlacDecoder(stereo).decode(plain, 0, plain.length, pcm);
        assertArrayEquals(new short[] {30000, 32767, -30000, -32768},
                Arrays.copyOfRange(pcm, 4, 8));
    }

    /**
     * The longest codes of the largest Rice parameter the decoder accepts: eight prefix ones,
     * the closing zero and 16 bits, starting on every bit of a byte. Three full-scale values
     * before each one bring the parameter up to 16; the long code then resets the average.
     */
    @Test public void longestCodesOfTheLargestRiceParameterAreReadWhole() throws Exception {
        AlacDecoder.Config mono = AlacDecoder.fromFmtp("96 352 0 16 255 255 16 1 255 0 0 44100");
        int[] residuals = new int[32];
        for (int group = 0; group < 8; group++) {
            Arrays.fill(residuals, 4 * group, 4 * group + 3, -32768);
            // Folded, 8 * 65535 plus a rest: the prefix of eight and all 16 bits of the tail.
            int folded = 8 * 0xffff + 0x5555 + group;
            residuals[4 * group + 3] = (folded >>> 1) ^ -(folded & 1);
        }
        byte[] packet = new AlacBitWriter()
                .elementHeader(0, 32, false).mix(0, 0).predictor(0, 0, 7, 0)
                .residuals(mono, 1, 7, residuals).endMark().toPacket();
        // After 87 header bits, 8 groups of 85: an escape of 25 bits, codes of 18 and 17 as
        // the parameter climbs, then the 25-bit code. 85 is odd, so each starts on another bit.
        assertEquals((87 + 8 * 85 + 3 + 7) / 8, packet.length);
        assertRendered("rice_limit_16", mono, 32, packet);
    }

    /**
     * The mix shift is a whole byte in the header. Up to 31 it is applied as written; above,
     * {@code AlacDecoderPacketTest} shows the pair refused. Unmixed, the pair never uses it,
     * and neither decoder minds what the byte holds.
     */
    @Test public void mixShiftIsAppliedUpToTheWidthOfTheProduct() throws Exception {
        AlacDecoder.Config stereo = AlacDecoder.fromFmtp(STEREO);
        int[] mid = {100, -100, 7, -7, 3000, -3000, 1, -1, 0, 5, -5, 20, 900, -900, 31, -31};
        int[] side = {9, -9, 100, -100, 5, -5, 20000, -20000, 1, -1, 64, -64, 2, -2, 0, 0};
        assertRendered("mix_shift", stereo, 48,
                mixedPair(stereo, 30, 127, mid, side),
                mixedPair(stereo, 31, -128, mid, side),
                mixedPair(stereo, 66, 0, mid, side));
    }

    /** The weight is a signed byte: read unsigned, -4 would weigh the side 252 times. */
    @Test public void mixWeightMayBeNegative() throws Exception {
        AlacDecoder.Config stereo = AlacDecoder.fromFmtp(STEREO);
        int[] mid = {100, -100, 7, -7, 3000, -3000, 1, -1, 0, 5, -5, 20, 900, -900, 31, -31};
        int[] side = {9, -9, 100, -100, 5, -5, 2000, -2000, 1, -1, 64, -64, 2, -2, 0, 0};
        assertRendered("negative_mix_weight", stereo, 16, mixedPair(stereo, 2, -4, mid, side));
    }

    /**
     * Each element scales the stream's history multiplier by a factor in quarters. Encoders
     * always write 4; here the same residuals are coded under 0, 1 and 7, and only a decoder
     * that follows the factor finds where each code ends.
     */
    @Test public void historyFactorScalesTheRunningAverage() throws Exception {
        AlacDecoder.Config mono = AlacDecoder.fromFmtp(MONO);
        int[] residuals = {3, 1, 0, 0, -2, 500, 0, 0, 0, 40, -41, 700, 650, -3, 2, 1};
        byte[][] packets = new byte[3][];
        int[] factors = {0, 1, 7};
        for (int i = 0; i < factors.length; i++) {
            packets[i] = new AlacBitWriter().elementHeader(0, 16, false).mix(0, 0)
                    .predictor(0, 0, factors[i], 0).residuals(mono, 1, factors[i], residuals)
                    .endMark().toPacket();
        }
        assertTrue(packets[0].length != packets[2].length);
        assertRendered("history_factor", mono, 48, packets);
    }

    /**
     * An order of 31 in the header is not a 31-tap filter: the 31 coefficients are there and
     * unused, and the residuals are plain differences that wrap at the sample width. The
     * mono packet is 40 frames long because a filter starts with differences too, and only
     * parts from them after its order plus one. In the pair the width is 17 bits: 30000 three
     * times over wraps before it is clipped.
     */
    @Test public void orderThirtyOneStandsForPlainDifferences() throws Exception {
        int[] unused = new int[31];
        for (int i = 0; i < unused.length; i++) unused[i] = 1000 * (i - 15) + 7;

        AlacDecoder.Config mono = AlacDecoder.fromFmtp(MONO);
        int[] steps = new int[40];
        for (int i = 0; i < steps.length; i++) steps[i] = (i % 5 - 2) * (700 * i + 13);
        byte[] single = new AlacBitWriter().elementHeader(0, 40, false).mix(0, 0)
                .predictor(0, 4, 4, 31, unused).residuals(mono, 1, 4, steps)
                .endMark().toPacket();
        assertRendered("order_31_mono", mono, 40, single);

        AlacDecoder.Config stereo = AlacDecoder.fromFmtp(STEREO);
        byte[] pair = new AlacBitWriter().elementHeader(1, 16, false).mix(0, 0)
                .predictor(0, 4, 4, 31, unused).predictor(0, 4, 4, 31, unused)
                .residuals(stereo, 2, 4, 30000, 30000, 30000, -50000, -50000, 100, 1100, -7,
                        20000, 20000, 20000, 20000, -3, 3, -60000, -60000)
                .residuals(stereo, 2, 4, 5, -3, 100, -100, 0, 0, 0, 9, -9, 1000, -2000, 1, 1, 1,
                        -1, -1)
                .endMark().toPacket();
        assertRendered("order_31_pair", stereo, 16, pair);
    }

    /**
     * A non-zero mode sums the residuals, wrapping at the sample width, before the predictor
     * reads them. The sums here pass 16 bits, and the predictor adapts on the sign of what it
     * is given: without the wrap it would steer its coefficients the other way.
     */
    @Test public void differencedResidualsWrapBeforeThePredictor() throws Exception {
        AlacDecoder.Config mono = AlacDecoder.fromFmtp(MONO);
        int[] residuals = {20000, 15000, 100, -50, 30, 30000, 10, -10, 5, -5, 1, 0};
        byte[] summed = new AlacBitWriter().elementHeader(0, 12, false).mix(0, 0)
                .predictor(1, 0, 4, 0).residuals(mono, 1, 4, residuals).endMark().toPacket();
        byte[] predicted = new AlacBitWriter().elementHeader(0, 12, false).mix(0, 0)
                .predictor(15, 4, 4, 2, 24, -8).residuals(mono, 1, 4, residuals)
                .endMark().toPacket();
        assertRendered("differenced", mono, 24, summed, predicted);
    }

    /** A low-frequency element carries one channel like any other single element. */
    @Test public void lowFrequencyElementIsOneChannel() throws Exception {
        AlacDecoder.Config stereo = AlacDecoder.fromFmtp(STEREO);
        assertRendered("lfe_element", stereo, 3, new AlacBitWriter()
                .elementHeader(0, 3, true).write(11, 16).write(-12, 16).write(13, 16)
                .elementHeader(3, 3, true).write(-21, 16).write(22, 16).write(-23, 16)
                .endMark().toPacket());
    }

    /** The instance tag tells a multichannel layout its elements apart; it changes nothing. */
    @Test public void instanceTagsAreIgnored() throws Exception {
        AlacDecoder.Config stereo = AlacDecoder.fromFmtp(STEREO);
        assertRendered("instance_tags", stereo, 4,
                new AlacBitWriter().elementHeader(1, 9, 2, true)
                        .write(1, 16).write(-2, 16).write(3, 16).write(-4, 16)
                        .endMark().toPacket(),
                new AlacBitWriter()
                        .elementHeader(0, 15, 2, true).write(5, 16).write(-6, 16)
                        .elementHeader(0, 1, 2, true).write(7, 16).write(-8, 16)
                        .endMark().toPacket());
    }

    /** Sixteen frames coded without prediction, mixed as the header says. */
    private static byte[] mixedPair(AlacDecoder.Config stereo, int mixBits, int mixWeight,
            int[] mid, int[] side) {
        return new AlacBitWriter().elementHeader(1, 16, false).mix(mixBits, mixWeight)
                .predictor(0, 0, 4, 0).predictor(0, 0, 4, 0)
                .residuals(stereo, 2, 4, mid).residuals(stereo, 2, 4, side).endMark().toPacket();
    }

    /**
     * @param frames the sample frames the packets hold together
     */
    private static void assertRendered(String name, AlacDecoder.Config config, int frames,
            byte[]... packets) throws Exception {
        byte[] caf = AlacCafFile.write(config, frames, List.of(packets));
        String regenerate = System.getenv("ALAC_CRAFTED");
        if (regenerate != null && !regenerate.isEmpty()) {
            Files.write(Path.of(regenerate, name + ".caf"), caf);
            return;
        }
        assertArrayEquals(name + ": the committed file is not the one this test builds", caf,
                AlacReference.resource("crafted/" + name + ".caf"));
        short[] rendered = AlacWavFile.parse(AlacReference.resource("crafted/" + name + ".wav"))
                .samples;
        assertArrayEquals(name, rendered, AlacReference.decode(AlacCafFile.parse(caf)));
    }
}
