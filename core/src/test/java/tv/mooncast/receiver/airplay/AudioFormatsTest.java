package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

public final class AudioFormatsTest {
    @Test public void eachDecodedFormatBitGivesItsCodecRateAndFrameSize() {
        assertFormat(AudioFormat.Codec.PCM, 44100, 352, offer("audioFormat", 1L << 11));
        assertFormat(AudioFormat.Codec.PCM, 48000, 352, offer("audioFormat", 1L << 15));
        assertFormat(AudioFormat.Codec.ALAC, 44100, 352, offer("audioFormat", 1L << 18));
        assertFormat(AudioFormat.Codec.ALAC, 48000, 352, offer("audioFormat", 1L << 20));
        assertFormat(AudioFormat.Codec.AAC_LC, 44100, 1024, offer("audioFormat", 1L << 22));
        assertFormat(AudioFormat.Codec.AAC_LC, 48000, 1024, offer("audioFormat", 1L << 23));
        assertFormat(AudioFormat.Codec.AAC_ELD, 44100, 480, offer("audioFormat", 1L << 24));
        assertFormat(AudioFormat.Codec.AAC_ELD, 48000, 480, offer("audioFormat", 1L << 25));
    }

    @Test public void everyBitTheReceiverAnnouncesIsOneItReads() {
        for (int bit = 0; bit < 64; bit++) {
            long format = 1L << bit;
            boolean announced = (AudioFormats.DECODED & format) != 0;
            assertEquals("bit " + bit, announced,
                    AudioFormats.fromOffer(offer("audioFormat", format)) != null);
        }
    }

    @Test public void rateAndFrameSizeStatedByTheSenderWin() {
        assertFormat(AudioFormat.Codec.AAC_ELD, 48000, 512,
                offer("audioFormat", 1L << 24, "sr", 48000L, "spf", 512L));
    }

    @Test public void compressionTypeDecidesWhenNoFormatBitIsGiven() {
        assertFormat(AudioFormat.Codec.PCM, 44100, 352, offer("ct", 1L));
        assertFormat(AudioFormat.Codec.ALAC, 44100, 352, offer("ct", 2L));
        assertFormat(AudioFormat.Codec.AAC_LC, 44100, 1024, offer("ct", 4L));
        assertFormat(AudioFormat.Codec.AAC_ELD, 48000, 480, offer("ct", 8L, "sr", 48000L));
    }

    @Test public void aFormatBitWinsOverTheCompressionType() {
        assertFormat(AudioFormat.Codec.ALAC, 44100, 352, offer("audioFormat", 1L << 18, "ct", 8L));
    }

    @Test public void unknownFormatsAreRefused() {
        assertNull(AudioFormats.fromOffer(offer()));
        assertNull(AudioFormats.fromOffer(offer("ct", 3L)));
        assertNull(AudioFormats.fromOffer(offer("audioFormat", 1L << 30)));
        // A known compression type does not rescue a format bit the receiver does not decode.
        assertNull(AudioFormats.fromOffer(offer("audioFormat", 1L << 30, "ct", 2L)));
        assertNull(AudioFormats.fromOffer(offer("audioFormat", (1L << 18) | (1L << 22))));
    }

    /**
     * The output sizes its buffers by the frame length and the rate: a thousand million
     * samples a frame, in one field of a SETUP, asked it for four gigabytes.
     */
    @Test public void aRateOrAFrameLengthNoStreamHasIsRefused() {
        assertNull(AudioFormats.fromOffer(offer("ct", 1L, "spf", 1_000_000_000L)));
        assertNull(AudioFormats.fromOffer(offer("ct", 2L, "spf", 4_097L)));
        assertNull(AudioFormats.fromOffer(offer("ct", 2L, "spf", -352L)));
        assertNull(AudioFormats.fromOffer(offer("ct", 1L, "sr", 1_073_741_824L)));
        assertNull(AudioFormats.fromOffer(offer("ct", 1L, "sr", 192_001L)));
        assertNull(AudioFormats.fromOffer(offer("ct", 1L, "sr", 7_999L)));
        assertNull(AudioFormats.fromOffer(offer("ct", 1L, "sr", -44_100L)));
        // Numbers that are an ordinary rate or frame once cut to 32 bits are not one.
        assertNull(AudioFormats.fromOffer(offer("ct", 1L, "sr", (1L << 32) + 44_100)));
        assertNull(AudioFormats.fromOffer(offer("ct", 1L, "spf", (1L << 32) + 352)));
        assertNull(AudioFormats.fromOffer(offer("audioFormat", 1L << 18, "spf", 1L << 31)));

        // The bounds themselves, and a sender that states nothing or zero, are served.
        assertFormat(AudioFormat.Codec.ALAC, 192_000, 4_096,
                offer("ct", 2L, "sr", 192_000L, "spf", 4_096L));
        assertFormat(AudioFormat.Codec.PCM, 8_000, 1, offer("ct", 1L, "sr", 8_000L, "spf", 1L));
        assertFormat(AudioFormat.Codec.AAC_LC, 44100, 1024, offer("ct", 4L, "sr", 0L, "spf", 0L));
    }

    private static void assertFormat(AudioFormat.Codec codec, int rate, int samplesPerFrame,
            Map<String, Object> offer) {
        AudioFormat format = AudioFormats.fromOffer(offer);
        assertEquals(codec, format.codec);
        assertEquals(rate, format.sampleRate);
        assertEquals(samplesPerFrame, format.samplesPerFrame);
        assertEquals(2, format.channels);
    }

    private static Map<String, Object> offer(Object... keysAndValues) {
        Map<String, Object> offer = new HashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            offer.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return offer;
    }
}
