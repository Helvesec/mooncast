package tv.mooncast.receiver.media;

import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.RandomInputs;

/** The ALAC decoder fed at random: see {@link RandomInputs}. */
public final class AlacRandomInputsTest {
    /** Streams of real encoders: stereo and mono, frames of 352 and of 4096 samples. */
    private static final String[] STREAMS = {
        "music_stereo_44100.af352", "music_mono_44100.af352", "bursts_stereo_44100.af352",
        "silence_stereo_44100.af352", "noise_mono_48000.af4096",
    };

    /** Some packets of {@code caf}, spread over the stream. */
    private static byte[][] packets(AlacCafFile caf) {
        List<byte[]> some = new ArrayList<>();
        int step = Math.max(1, caf.packets.size() / 12);
        for (int i = 0; i < caf.packets.size(); i += step) some.add(caf.packets.get(i));
        return some.toArray(new byte[0][]);
    }

    @Test public void whateverItsBitsAPacketIsDecodedOrRefusedAsTheDecoderSays()
            throws Exception {
        long refused = 0;
        long inputs = 0;
        for (String name : STREAMS) {
            AlacCafFile caf = AlacReference.vector(name);
            AlacDecoder decoder = new AlacDecoder(AlacDecoder.fromMagicCookie(caf.cookie));
            int frameLength = decoder.config().frameLength;
            short[] pcm = new short[frameLength * decoder.config().channels];
            // The long frames take ten times the time of the short ones.
            RandomInputs.Fed fed = RandomInputs.feed("the ALAC decoder, " + name,
                    frameLength > 352 ? 1_500 : 6_000, RandomInputs.from(packets(caf)),
                    AlacException.class, input -> {
                        int frames = decoder.decode(input, 0, input.length, pcm);
                        assertTrue(frames + " frames", frames >= 0 && frames <= frameLength);
                    });
            refused += fed.refused;
            inputs += fed.inputs;
        }
        assertTrue("some are decoded and some refused: " + refused + " of " + inputs,
                refused > 0 && refused < inputs);
    }

    @Test public void whateverItsBytesADescriptionOfAStreamIsReadOrRefusedAsItsReaderSays()
            throws Exception {
        AlacCafFile caf = AlacReference.vector(STREAMS[0]);
        byte[] packet = caf.packets.get(caf.packets.size() / 2);
        RandomInputs.Fed fed = RandomInputs.feed("the reader of ALAC stream descriptions",
                6_000, RandomInputs.from(caf.cookie), AlacException.class, input -> {
                    AlacDecoder.Config config = AlacDecoder.fromMagicCookie(input);
                    // A description that is taken makes a decoder that decodes, or refuses.
                    AlacDecoder decoder = new AlacDecoder(config);
                    decoder.decode(packet, 0, packet.length,
                            new short[config.frameLength * config.channels]);
                });
        assertTrue("some are read and some refused: " + fed,
                fed.refused > 0 && fed.refused < fed.inputs);
    }
}
