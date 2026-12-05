package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertArrayEquals;

import org.junit.Test;

public class Pcm16Test {
    @Test public void bigEndianBytesBecomeSamples() {
        byte[] wire = {0x01, 0x02, (byte) 0xFF, (byte) 0xFE, (byte) 0x80, 0x00, 0x7F, (byte) 0xFF};
        assertArrayEquals(new short[] {0x0102, -2, Short.MIN_VALUE, Short.MAX_VALUE},
                Pcm16.fromBigEndian(wire));
    }

    @Test public void aTrailingOddByteIsLeftOut() {
        assertArrayEquals(new short[] {0x0102}, Pcm16.fromBigEndian(new byte[] {1, 2, 3}));
    }
}
