package tv.mooncast.receiver.media;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;
import org.junit.function.ThrowingRunnable;

/**
 * The decoder against streams it did not make: every vector under {@code resources/alac} was
 * encoded by afconvert ({@code af352}, {@code af4096}) or by ffmpeg ({@code ff}) from the WAV
 * beside it, and must come back identical to that WAV.
 */
public final class AlacDecoderTest {
    /** What an AirPlay sender announces for its audio-only stream. */
    private static final String AIRPLAY_FMTP = "96 352 0 16 40 10 14 2 255 0 0 44100";

    private static final String[] VECTORS = {
        "sweep_stereo_44100.af352", "sweep_stereo_44100.af4096", "sweep_stereo_44100.ff",
        "noise_stereo_44100.af352", "noise_stereo_44100.ff",
        "noise_mono_48000.af4096", "noise_mono_48000.ff",
        "hiss_stereo_44100.af352",
        "silence_stereo_44100.af352",
        "silence_mono_48000.af352", "silence_mono_48000.ff",
        "music_stereo_44100.af352", "music_stereo_44100.af4096", "music_stereo_44100.ff",
        "music_mono_44100.af352", "music_mono_44100.ff",
        "music_stereo_48000.af352",
        "square_stereo_44100.af352", "square_stereo_44100.ff",
        "square_mono_48000.af352",
        "clicks_stereo_44100.af352",
        "bursts_stereo_44100.af352",
        "nyquist_mono_48000.af352",
        "quiet_stereo_44100.af352",
    };

    @Test public void everyVectorDecodesToThePcmItWasEncodedFrom() throws Exception {
        for (String name : VECTORS) {
            String signal = name.substring(0, name.indexOf('.'));
            AlacReference.assertLossless(name, AlacReference.resource(name + ".caf"),
                    AlacReference.resource(signal + ".wav"));
        }
    }

    @Test public void airPlayFmtpIsTheConfigurationTheMacEncoderWritesFor352Frames()
            throws Exception {
        AlacDecoder.Config fmtp = AlacDecoder.fromFmtp(AIRPLAY_FMTP);
        assertEquals(352, fmtp.frameLength);
        assertEquals(16, fmtp.bitDepth);
        assertEquals(40, fmtp.historyMult);
        assertEquals(10, fmtp.initialHistory);
        assertEquals(14, fmtp.riceLimit);
        assertEquals(2, fmtp.channels);
        assertEquals(255, fmtp.maxRun);
        assertEquals(44100, fmtp.sampleRate);

        AlacCafFile caf = AlacReference.vector("music_stereo_44100.af352");
        assertEquals(24, caf.cookie.length);
        assertSameConfig(fmtp, AlacDecoder.fromMagicCookie(caf.cookie));
        assertSameConfig(fmtp, AlacDecoder.standard(352, 2, 44100));
    }

    @Test public void standardConfigurationIsTheMacEncodersForOtherStreamShapes()
            throws Exception {
        AlacCafFile caf = AlacReference.vector("noise_mono_48000.af4096");
        assertSameConfig(AlacDecoder.fromMagicCookie(caf.cookie),
                AlacDecoder.standard(4096, 1, 48000));
        assertReason(AlacException.Reason.INVALID_CONFIG,
                () -> AlacDecoder.standard(0, 2, 44100));
        assertReason(AlacException.Reason.INVALID_CONFIG,
                () -> AlacDecoder.standard(352, 0, 44100));
        assertReason(AlacException.Reason.INVALID_CONFIG,
                () -> AlacDecoder.standard(352, 2, 0));
    }

    /** The receiver's own path: configuration from the SDP, one decode call per packet. */
    @Test public void packetsOf352FramesDecodeWithTheFmtpConfiguration() throws Exception {
        AlacCafFile caf = AlacReference.vector("music_stereo_44100.af352");
        short[] source = AlacReference.source("music_stereo_44100.af352").samples;
        AlacDecoder decoder = new AlacDecoder(AlacDecoder.fromFmtp(" " + AIRPLAY_FMTP + "\r\n"));
        short[] pcm = new short[352 * 2];
        int frame = 0;
        for (int i = 0; i < caf.packets.size(); i++) {
            byte[] packet = caf.packets.get(i);
            int frames = decoder.decode(packet, 0, packet.length, pcm);
            if (i < caf.packets.size() - 1) assertEquals("packet " + i, 352, frames);
            assertArrayEquals("packet " + i,
                    Arrays.copyOfRange(source, frame * 2, (frame + frames) * 2),
                    Arrays.copyOf(pcm, frames * 2));
            frame += frames;
        }
        assertEquals(source.length / 2, frame);
    }

    /** A vector that stopped holding its frame kind would leave that path unproven. */
    @Test public void vectorsHoldTheFrameKindsTheyAreKeptFor() throws Exception {
        for (byte[] packet : AlacReference.vector("noise_stereo_44100.af352").packets) {
            assertTrue("full-scale noise is stored verbatim", verbatim(packet));
        }

        boolean mixed = false;
        boolean unmixed = false;
        for (byte[] packet : AlacReference.vector("sweep_stereo_44100.af352").packets) {
            if (verbatim(packet) || statesLength(packet)) continue;
            // In a compressed pair the mix weight is the second byte after the 23 header bits.
            if (bits(packet, 31, 8) != 0) mixed = true;
            else unmixed = true;
        }
        assertTrue("a pair coded as mid and side", mixed);
        assertTrue("a pair coded as left and right", unmixed);

        for (byte[] packet : AlacReference.vector("silence_stereo_44100.af352").packets) {
            assertTrue("silence is coded as runs of zeros", !verbatim(packet));
            assertTrue(packet.length + " bytes", packet.length < 64);
        }

        AlacCafFile partial = AlacReference.vector("music_stereo_44100.ff");
        assertEquals("ffmpeg wraps the configuration in atoms", 48, partial.cookie.length);
        AlacDecoder decoder = new AlacDecoder(AlacDecoder.fromMagicCookie(partial.cookie));
        assertEquals(4096, decoder.config().frameLength);
        short[] pcm = new short[4096 * 2];
        byte[] first = partial.packets.get(0);
        byte[] last = partial.packets.get(partial.packets.size() - 1);
        assertTrue(!statesLength(first));
        assertTrue(statesLength(last) && !verbatim(last));
        assertEquals(4096, decoder.decode(first, 0, first.length, pcm));
        assertEquals(5292 - 4096, decoder.decode(last, 0, last.length, pcm));
    }

    @Test public void magicCookieIsReadBareOrInsideItsAtoms() throws Exception {
        byte[] bare = AlacReference.vector("music_mono_44100.af352").cookie;
        AlacDecoder.Config expected = AlacDecoder.fromMagicCookie(bare);
        assertEquals(1, expected.channels);
        assertEquals(352, expected.frameLength);

        byte[] atom = concat(new byte[] {0, 0, 0, 36, 'a', 'l', 'a', 'c', 0, 0, 0, 0}, bare);
        assertSameConfig(expected, AlacDecoder.fromMagicCookie(atom));
        byte[] file = concat(new byte[] {0, 0, 0, 12, 'f', 'r', 'm', 'a', 'a', 'l', 'a', 'c'},
                atom);
        assertSameConfig(expected, AlacDecoder.fromMagicCookie(file));
        // Files close the cookie with an empty terminator atom.
        assertSameConfig(expected, AlacDecoder.fromMagicCookie(concat(file, new byte[8])));
    }

    @Test public void unreadableConfigurationsAreRejectedWithTheirReason() throws Exception {
        byte[] cookie = AlacReference.vector("music_stereo_44100.af352").cookie;
        assertReason(AlacException.Reason.INVALID_CONFIG, () -> AlacDecoder.fromMagicCookie(null));
        assertReason(AlacException.Reason.INVALID_CONFIG,
                () -> AlacDecoder.fromMagicCookie(Arrays.copyOf(cookie, 23)));
        assertReason(AlacException.Reason.INVALID_CONFIG,
                () -> AlacDecoder.fromMagicCookie(with(cookie, 0, 0, 4))); // no frames
        assertReason(AlacException.Reason.INVALID_CONFIG,
                () -> AlacDecoder.fromMagicCookie(with(cookie, 0, 1, 1))); // 16 million frames
        assertReason(AlacException.Reason.INVALID_CONFIG,
                () -> AlacDecoder.fromMagicCookie(with(cookie, 9, 0, 1))); // no channel
        assertReason(AlacException.Reason.INVALID_CONFIG,
                () -> AlacDecoder.fromMagicCookie(with(cookie, 20, 0, 4))); // no sample rate
        assertReason(AlacException.Reason.UNSUPPORTED,
                () -> AlacDecoder.fromMagicCookie(with(cookie, 4, 1, 1))); // later version
        assertReason(AlacException.Reason.UNSUPPORTED,
                () -> AlacDecoder.fromMagicCookie(with(cookie, 5, 24, 1))); // 24-bit samples

        assertReason(AlacException.Reason.INVALID_CONFIG, () -> AlacDecoder.fromFmtp(null));
        assertReason(AlacException.Reason.INVALID_CONFIG, () -> AlacDecoder.fromFmtp(""));
        assertReason(AlacException.Reason.INVALID_CONFIG,
                () -> AlacDecoder.fromFmtp("96 352 0 16 40 10 14 2 255 0 0"));
        assertReason(AlacException.Reason.INVALID_CONFIG,
                () -> AlacDecoder.fromFmtp("96 352 0 16 40 10 14 2 255 0 0 44100 7"));
        assertReason(AlacException.Reason.INVALID_CONFIG,
                () -> AlacDecoder.fromFmtp("96 352 0 16 40 10 14 two 255 0 0 44100"));
        assertReason(AlacException.Reason.INVALID_CONFIG,
                () -> AlacDecoder.fromFmtp("96 -352 0 16 40 10 14 2 255 0 0 44100"));
        assertReason(AlacException.Reason.INVALID_CONFIG,
                () -> AlacDecoder.fromFmtp("96 352 0 16 40 10 14 9 255 0 0 44100"));
        assertReason(AlacException.Reason.UNSUPPORTED,
                () -> AlacDecoder.fromFmtp("96 352 0 24 40 10 14 2 255 0 0 44100"));
    }

    /**
     * The cookie holds these fields on one or two bytes. A larger number in the SDP is not
     * one of them, and must not come out of a cast as a negative parameter.
     */
    @Test public void fmtpFieldsWiderThanTheCookiesAreRejected() throws Exception {
        String[] fields = "96 352 0 16 40 10 14 2 255 0 0 44100".split(" ");
        for (int field = 2; field <= 8; field++) {
            for (String wide : new String[] {"65536", "4294967295"}) {
                String[] changed = fields.clone();
                changed[field] = wide;
                assertReason(AlacException.Reason.INVALID_CONFIG,
                        () -> AlacDecoder.fromFmtp(String.join(" ", changed)));
            }
        }
        assertEquals(65535, AlacDecoder.fromFmtp("96 352 0 16 40 10 14 2 65535 0 0 44100").maxRun);
        assertReason(AlacException.Reason.INVALID_CONFIG,
                () -> AlacDecoder.fromFmtp("96 352 0 16 40 10 14 2 255 0 0 4294967296"));
    }

    /**
     * Above 16 a Rice code can be longer than the macOS decoder reads in one go, and the two
     * would part on a damaged packet; such a stream is refused rather than decoded alone.
     */
    @Test public void riceParametersAreAcceptedUpToSixteen() throws Exception {
        byte[] cookie = AlacReference.vector("music_stereo_44100.af352").cookie;
        assertEquals(16, AlacDecoder.fromMagicCookie(with(cookie, 8, 16, 1)).riceLimit);
        assertEquals(16, AlacDecoder.fromFmtp("96 352 0 16 40 10 16 2 255 0 0 44100").riceLimit);
        assertReason(AlacException.Reason.UNSUPPORTED,
                () -> AlacDecoder.fromMagicCookie(with(cookie, 8, 17, 1)));
        assertReason(AlacException.Reason.UNSUPPORTED,
                () -> AlacDecoder.fromMagicCookie(with(cookie, 8, 255, 1)));
        assertReason(AlacException.Reason.UNSUPPORTED,
                () -> AlacDecoder.fromFmtp("96 352 0 16 40 10 17 2 255 0 0 44100"));
    }

    private static void assertReason(AlacException.Reason expected, ThrowingRunnable parse) {
        AlacException thrown = assertThrows(AlacException.class, parse);
        assertEquals(thrown.getMessage(), expected, thrown.reason);
    }

    private static void assertSameConfig(AlacDecoder.Config expected, AlacDecoder.Config actual) {
        assertEquals(expected.frameLength, actual.frameLength);
        assertEquals(expected.bitDepth, actual.bitDepth);
        assertEquals(expected.historyMult, actual.historyMult);
        assertEquals(expected.initialHistory, actual.initialHistory);
        assertEquals(expected.riceLimit, actual.riceLimit);
        assertEquals(expected.channels, actual.channels);
        assertEquals(expected.maxRun, actual.maxRun);
        assertEquals(expected.sampleRate, actual.sampleRate);
    }

    private static boolean statesLength(byte[] packet) { return bits(packet, 19, 1) != 0; }

    private static boolean verbatim(byte[] packet) { return bits(packet, 22, 1) != 0; }

    private static int bits(byte[] packet, int offset, int count) {
        int value = 0;
        for (int i = offset; i < offset + count; i++) {
            value = (value << 1) | ((packet[i >> 3] >> (7 - (i & 7))) & 1);
        }
        return value;
    }

    /** A copy with {@code count} bytes at {@code offset} zeroed and the last set to a value. */
    private static byte[] with(byte[] bytes, int offset, int value, int count) {
        byte[] copy = bytes.clone();
        Arrays.fill(copy, offset, offset + count, (byte) 0);
        copy[offset + count - 1] = (byte) value;
        return copy;
    }

    private static byte[] concat(byte[] head, byte[] tail) {
        byte[] joined = Arrays.copyOf(head, head.length + tail.length);
        System.arraycopy(tail, 0, joined, head.length, tail.length);
        return joined;
    }
}
