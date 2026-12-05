package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;

/** Compares what the decoder makes of an encoder's file with the PCM the encoder was given. */
final class AlacReference {
    private AlacReference() {}

    static byte[] resource(String name) throws IOException {
        try (InputStream in = AlacReference.class.getResourceAsStream("/alac/" + name)) {
            if (in == null) throw new FileNotFoundException("test resource alac/" + name);
            return in.readAllBytes();
        }
    }

    /** The committed vector {@code signal.encoding}, as its encoder wrote it. */
    static AlacCafFile vector(String name) throws IOException {
        return AlacCafFile.parse(resource(name + ".caf"));
    }

    /** The PCM the committed vector {@code signal.encoding} was encoded from. */
    static AlacWavFile source(String name) throws IOException {
        return AlacWavFile.parse(resource(name.substring(0, name.indexOf('.')) + ".wav"));
    }

    /** Decodes every packet and keeps the frames the packet table declares valid. */
    static short[] decode(AlacCafFile caf) throws AlacException {
        AlacDecoder decoder = new AlacDecoder(AlacDecoder.fromMagicCookie(caf.cookie));
        int channels = decoder.config().channels;
        short[] packetPcm = new short[decoder.config().frameLength * channels];
        short[] all = new short[caf.packets.size() * packetPcm.length];
        int used = 0;
        for (byte[] packet : caf.packets) {
            int frames = decoder.decode(packet, 0, packet.length, packetPcm);
            System.arraycopy(packetPcm, 0, all, used, frames * channels);
            used += frames * channels;
        }
        int decodedFrames = used / channels;
        long valid = caf.validFrames >= 0 ? caf.validFrames : decodedFrames;
        // Some writers count the padding of the last packet, others leave it out of the table.
        if (caf.primingFrames + valid > decodedFrames) {
            fail("packet table declares " + valid + " valid frames after " + caf.primingFrames
                    + ", decoded " + decodedFrames);
        }
        short[] kept = new short[(int) valid * channels];
        System.arraycopy(all, caf.primingFrames * channels, kept, 0, kept.length);
        return kept;
    }

    /** Fails with the first differing sample, which says more than two unequal arrays. */
    static void assertLossless(String name, byte[] cafBytes, byte[] wavBytes)
            throws IOException, AlacException {
        AlacCafFile caf = AlacCafFile.parse(cafBytes);
        AlacWavFile wav = AlacWavFile.parse(wavBytes);
        assertEquals(name + ": format", "alac", caf.formatId);
        assertEquals(name + ": channels", wav.channels, caf.channels);
        assertEquals(name + ": sample rate", wav.sampleRate, (int) caf.sampleRate);
        short[] decoded = decode(caf);
        assertEquals(name + ": frames", wav.frames(), decoded.length / wav.channels);
        for (int i = 0; i < decoded.length; i++) {
            if (decoded[i] != wav.samples[i]) {
                fail(name + ": frame " + i / wav.channels + " channel " + i % wav.channels
                        + " decoded " + decoded[i] + ", original " + wav.samples[i]);
            }
        }
    }
}
