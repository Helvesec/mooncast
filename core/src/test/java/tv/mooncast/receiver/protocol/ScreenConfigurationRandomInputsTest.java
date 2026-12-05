package tv.mooncast.receiver.protocol;

import static org.junit.Assert.assertTrue;

import java.util.HexFormat;
import org.junit.Test;
import tv.mooncast.receiver.RandomInputs;
import tv.mooncast.receiver.media.AvcSpsDimensions;

/**
 * The readers of what a screen stream carries fed at random: the configuration of the
 * picture (avcC) with the size its parameter sets tell, and the pictures themselves. See
 * {@link RandomInputs}.
 */
public final class ScreenConfigurationRandomInputsTest {
    /** Configurations of real encoders: an iPhone that mirrors, libx264 at four sizes. */
    private static final String[] CONFIGURATIONS = {
        "01640020ffe1001227640020ac13145020022788966e021a020401000428ee3cb002000000",
        "0142c01fffe100176742c01fda014016ec0440000003004000000f03c60ca801000568ce025c80",
        "0164001fffe1001a6764001face4014016faac0440000003004000000f03c60c448001000668ebe3cb22"
                + "c0fdf8f800",
        "01640028ffe1001b67640028acb20088078f2f8088000003000800000301e078c1924001000668ebc3cb"
                + "22c0fdf8f800",
        "01640033ffe1001967640033acb200780087d80880000003008000001e078c192401000668ebc3cb22c0"
                + "fdf8f800",
    };

    /** Pictures as a stream carries them: units each behind its length on four bytes. */
    private static final String[] PICTURES = {
        "0000000565888420ff000000030600010200000004419a2466",
        "0000000209f000000008258880001fffe0a0bb",
        "00000001060000000141",
    };

    private static byte[][] samples(String[] hex) {
        byte[][] samples = new byte[hex.length][];
        for (int i = 0; i < hex.length; i++) samples[i] = HexFormat.of().parseHex(hex[i]);
        return samples;
    }

    @Test public void whateverItsBytesAConfigurationIsReadOrRefusedAsItsReadersSay()
            throws Exception {
        RandomInputs.Fed fed = RandomInputs.feed("the reader of screen configurations", 30_000,
                RandomInputs.from(samples(CONFIGURATIONS)), AvcParseException.class, input -> {
                    AvcDecoderConfig config = AvcDecoderConfig.parse(input);
                    try {
                        AvcSpsDimensions.parseCsd(config.spsCsd(), config.spsCount());
                    } catch (IllegalArgumentException refused) {
                        // How the reader of sizes refuses parameter sets, and how a
                        // session takes it: the format is not understood.
                        throw new AvcParseException(AvcParseException.Reason.INVALID_NAL);
                    }
                });
        assertTrue("some are read and some refused: " + fed,
                fed.refused > 0 && fed.refused < fed.inputs);
    }

    @Test public void whateverItsBytesAPictureIsConvertedOrRefusedAsItsReaderSays()
            throws Exception {
        AvcDecoderConfig config = AvcDecoderConfig.parse(
                HexFormat.of().parseHex(CONFIGURATIONS[0]));
        RandomInputs.Fed fed = RandomInputs.feed("the reader of screen pictures", 30_000,
                RandomInputs.from(samples(PICTURES)), AvcParseException.class,
                input -> AvccAccessUnit.convert(input, config).annexB());
        assertTrue("some are read and some refused: " + fed,
                fed.refused > 0 && fed.refused < fed.inputs);
    }
}
