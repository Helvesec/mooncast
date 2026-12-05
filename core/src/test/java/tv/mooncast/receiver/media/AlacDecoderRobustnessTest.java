package tv.mooncast.receiver.media;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeTrue;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.Test;

/**
 * Packets arrive from the network: whatever they hold, decoding ends, and ends either with
 * samples or with an {@link AlacException}. The time limits are what catches a loop.
 */
public final class AlacDecoderRobustnessTest {
    private static final String[] STREAMS = {
        "music_stereo_44100.af352", "music_mono_44100.af352", "bursts_stereo_44100.af352",
        "silence_stereo_44100.af352", "music_stereo_44100.ff", "noise_mono_48000.af4096",
    };

    /**
     * After the last residual a packet only holds the end mark and padding, 10 bits at most.
     * A cut inside those may still decode, to the same samples; any deeper cut must fail.
     */
    @Test(timeout = 120_000) public void everyTruncationFailsCleanlyOrLosesNothing()
            throws Exception {
        for (String name : STREAMS) {
            AlacCafFile caf = AlacReference.vector(name);
            AlacDecoder decoder = new AlacDecoder(AlacDecoder.fromMagicCookie(caf.cookie));
            int channels = decoder.config().channels;
            short[] whole = new short[decoder.config().frameLength * channels];
            short[] cut = new short[whole.length];
            for (byte[] packet : caf.packets) {
                int frames = decoder.decode(packet, 0, packet.length, whole);
                for (int length = 0; length < packet.length; length++) {
                    String where = name + " cut to " + length + " of " + packet.length;
                    try {
                        assertEquals(where, frames, decoder.decode(packet, 0, length, cut));
                    } catch (AlacException expected) {
                        continue;
                    }
                    assertTrue(where + " decoded", length >= packet.length - 2);
                    assertArrayEquals(where, java.util.Arrays.copyOf(whole, frames * channels),
                            java.util.Arrays.copyOf(cut, frames * channels));
                }
            }
        }
    }

    @Test(timeout = 120_000) public void damagedPacketsNeverEscapeAsAnythingButAlacException()
            throws Exception {
        Random random = new Random(20261114);
        int rejected = 0;
        int decoded = 0;
        for (String name : STREAMS) {
            AlacCafFile caf = AlacReference.vector(name);
            AlacDecoder decoder = new AlacDecoder(AlacDecoder.fromMagicCookie(caf.cookie));
            int frameLength = decoder.config().frameLength;
            short[] pcm = new short[frameLength * decoder.config().channels];
            for (int round = 0; round < 6000; round++) {
                byte[] packet = caf.packets.get(random.nextInt(caf.packets.size())).clone();
                int changes = 1 + random.nextInt(4);
                for (int i = 0; i < changes; i++) {
                    int at = random.nextInt(packet.length);
                    if (random.nextBoolean()) packet[at] ^= (byte) (1 << random.nextInt(8));
                    else packet[at] = (byte) random.nextInt();
                }
                int length = random.nextInt(8) == 0 ? random.nextInt(packet.length + 1)
                        : packet.length;
                try {
                    int frames = decoder.decode(packet, 0, length, pcm);
                    assertTrue(name + ": " + frames, frames >= 0 && frames <= frameLength);
                    decoded++;
                } catch (AlacException expected) {
                    rejected++;
                }
            }
        }
        // Both outcomes must occur, or the loop above exercised only one of them.
        assertTrue("rejected " + rejected + ", decoded " + decoded, rejected > 1000);
        assertTrue("rejected " + rejected + ", decoded " + decoded, decoded > 1000);
    }

    @Test(timeout = 120_000) public void randomBytesNeverEscapeAsAnythingButAlacException()
            throws Exception {
        Random random = new Random(352);
        String[] configs = {
            "96 352 0 16 40 10 14 2 255 0 0 44100",
            "96 352 0 16 40 10 14 1 255 0 0 44100",
            "96 4096 0 16 40 10 14 2 255 0 0 48000",
            "96 16 0 16 255 255 16 8 255 0 0 48000",
            "96 4096 0 16 0 0 1 2 255 0 0 48000",
        };
        for (String fmtp : configs) {
            AlacDecoder decoder = new AlacDecoder(AlacDecoder.fromFmtp(fmtp));
            int frameLength = decoder.config().frameLength;
            short[] pcm = new short[frameLength * decoder.config().channels];
            for (int round = 0; round < 20000; round++) {
                byte[] packet = new byte[random.nextInt(600)];
                random.nextBytes(packet);
                // Random bytes rarely pass the header: give most of them a plausible one.
                if (packet.length > 3 && round % 4 != 0) {
                    packet[0] = (byte) (random.nextInt(2) << 5);
                    packet[1] = 0;
                    packet[2] &= 0x13;
                }
                try {
                    int frames = decoder.decode(packet, 0, packet.length, pcm);
                    assertTrue(fmtp + ": " + frames, frames >= 0 && frames <= frameLength);
                } catch (AlacException expected) {
                    // The usual outcome.
                }
            }
        }
    }

    /** The audio thread decodes some 125 packets a second; none may feed the collector. */
    @Test public void steadyStateDecodingAllocatesNothing() throws Exception {
        java.lang.management.ThreadMXBean standard = ManagementFactory.getThreadMXBean();
        assumeTrue(standard instanceof com.sun.management.ThreadMXBean);
        com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) standard;
        assumeTrue(threads.isThreadAllocatedMemorySupported());
        threads.setThreadAllocatedMemoryEnabled(true);

        List<byte[]> packets = new ArrayList<>();
        AlacCafFile caf = AlacReference.vector("music_stereo_44100.af352");
        packets.addAll(caf.packets);
        packets.addAll(AlacReference.vector("bursts_stereo_44100.af352").packets);
        packets.addAll(AlacReference.vector("noise_stereo_44100.af352").packets);
        AlacDecoder decoder = new AlacDecoder(AlacDecoder.fromMagicCookie(caf.cookie));
        short[] pcm = new short[352 * 2];
        byte[][] stream = packets.toArray(new byte[0][]);

        long frames = 0;
        for (int round = 0; round < 200; round++) frames += decodeAll(decoder, stream, pcm);
        long thread = Thread.currentThread().getId();
        long before = threads.getThreadAllocatedBytes(thread);
        int rounds = 200;
        for (int round = 0; round < rounds; round++) frames += decodeAll(decoder, stream, pcm);
        long allocated = threads.getThreadAllocatedBytes(thread) - before;

        if (frames == 0) fail("nothing decoded");
        // The smallest object is 16 bytes: one per packet would show as 16 * packets.
        long packetsDecoded = (long) rounds * stream.length;
        assertTrue(allocated + " bytes allocated over " + packetsDecoded + " packets",
                allocated < packetsDecoded);
    }

    private static long decodeAll(AlacDecoder decoder, byte[][] stream, short[] pcm)
            throws AlacException {
        long frames = 0;
        for (byte[] packet : stream) frames += decoder.decode(packet, 0, packet.length, pcm);
        return frames;
    }
}
