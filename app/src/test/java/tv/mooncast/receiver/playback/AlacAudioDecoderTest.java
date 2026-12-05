package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.AudioFormat;

public class AlacAudioDecoderTest {
    private static final int FRAME = 352;
    private static final AudioFormat FORMAT =
            new AudioFormat(AudioFormat.Codec.ALAC, 44100, 2, FRAME);

    /** What a decoder answered: tags and samples, in the order given. */
    private static final class Answers implements AudioDecoder.Output {
        final List<Long> tags = new ArrayList<>();
        final List<short[]> pcm = new ArrayList<>();

        @Override public void onPcm(long tag, short[] interleaved) {
            tags.add(tag);
            pcm.add(interleaved);
        }
    }

    @Test public void theFactoryGivesAnAlacStreamItsDecoder() throws Exception {
        AudioDecoder decoder = AudioDecoders.create(FORMAT);
        assertTrue(decoder instanceof AlacAudioDecoder);
    }

    @Test public void aFrameAnswersAtOnceWithItsTagAndItsSamples() throws Exception {
        short[] left = ramp(100, 3);
        short[] right = ramp(-20000, 7);
        Answers answers = new Answers();
        AudioDecoder decoder = new AlacAudioDecoder(FORMAT);
        decoder.decode(uncompressedPacket(left, right), 41, answers);

        assertEquals(List.of(41L), answers.tags);
        short[] expected = new short[FRAME * 2];
        for (int i = 0; i < FRAME; i++) {
            expected[2 * i] = left[i];
            expected[2 * i + 1] = right[i];
        }
        assertArrayEquals(expected, answers.pcm.get(0));
    }

    @Test public void eachAnswerKeepsItsSamplesWhenTheNextFrameIsDecoded() throws Exception {
        Answers answers = new Answers();
        AudioDecoder decoder = new AlacAudioDecoder(FORMAT);
        decoder.decode(uncompressedPacket(ramp(1, 1), ramp(2, 1)), 0, answers);
        decoder.decode(uncompressedPacket(ramp(1000, 1), ramp(2000, 1)), 1, answers);
        assertEquals(1, answers.pcm.get(0)[0]);
        assertEquals(1000, answers.pcm.get(1)[0]);
    }

    @Test public void aBrokenFrameIsReportedAndTheNextOneStillDecodes() throws Exception {
        Answers answers = new Answers();
        AudioDecoder decoder = new AlacAudioDecoder(FORMAT);
        byte[] whole = uncompressedPacket(ramp(5, 0), ramp(6, 0));
        byte[] cut = Arrays.copyOf(whole, whole.length / 2);
        assertThrows(AudioDecoderException.class, () -> decoder.decode(cut, 0, answers));
        assertTrue(answers.tags.isEmpty());

        decoder.decode(whole, 1, answers);
        assertEquals(List.of(1L), answers.tags);
        assertEquals(5, answers.pcm.get(0)[0]);
        assertEquals(6, answers.pcm.get(0)[1]);
    }

    private static short[] ramp(int start, int step) {
        short[] samples = new short[FRAME];
        for (int i = 0; i < FRAME; i++) samples[i] = (short) (start + i * step);
        return samples;
    }

    /**
     * A stereo frame whose samples are stored as they are: a pair element, no stated length,
     * the "not compressed" flag, the samples of both channels in turn, and the end mark.
     */
    private static byte[] uncompressedPacket(short[] left, short[] right) {
        Bits bits = new Bits();
        bits.put(1, 3);   // a pair of channels
        bits.put(0, 4);   // instance tag
        bits.put(0, 12);  // reserved
        bits.put(0, 1);   // the frame has the configured length
        bits.put(0, 2);   // no bytes sent apart
        bits.put(1, 1);   // not compressed
        for (int i = 0; i < left.length; i++) {
            bits.put(left[i], 16);
            bits.put(right[i], 16);
        }
        bits.put(7, 3);   // end mark
        return bits.bytes();
    }

    /** Writes bits most significant first. */
    private static final class Bits {
        private final byte[] bytes = new byte[2048];
        private int count;

        void put(int value, int width) {
            for (int i = width - 1; i >= 0; i--) {
                if ((value >>> i & 1) != 0) bytes[count / 8] |= (byte) (0x80 >>> count % 8);
                count++;
            }
        }

        byte[] bytes() { return Arrays.copyOf(bytes, (count + 7) / 8); }
    }
}
