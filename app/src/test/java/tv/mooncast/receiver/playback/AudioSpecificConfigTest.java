package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

public class AudioSpecificConfigTest {
    @Test public void eld44100Stereo480() throws Exception {
        assertArrayEquals(bytes(0xF8, 0xE8, 0x50, 0x00),
                AudioSpecificConfig.aacEld(44100, 2, 480));
    }

    @Test public void eld48000Stereo480() throws Exception {
        assertArrayEquals(bytes(0xF8, 0xE6, 0x50, 0x00),
                AudioSpecificConfig.aacEld(48000, 2, 480));
    }

    @Test public void eldFramesOf512ClearTheFrameLengthFlag() throws Exception {
        assertArrayEquals(bytes(0xF8, 0xE8, 0x40, 0x00),
                AudioSpecificConfig.aacEld(44100, 2, 512));
    }

    @Test public void lc44100Stereo1024() throws Exception {
        assertArrayEquals(bytes(0x12, 0x10), AudioSpecificConfig.aacLc(44100, 2, 1024));
    }

    @Test public void lc48000Stereo1024() throws Exception {
        assertArrayEquals(bytes(0x11, 0x90), AudioSpecificConfig.aacLc(48000, 2, 1024));
    }

    @Test public void lcFramesOf960SetTheFrameLengthFlag() throws Exception {
        assertArrayEquals(bytes(0x12, 0x14), AudioSpecificConfig.aacLc(44100, 2, 960));
    }

    @Test public void aRateOutsideTheTableIsWrittenInFull() throws Exception {
        // 00010 1111 + 24 bits of 44000 (0x00ABE0) + 0010 + 000: exactly five bytes.
        assertArrayEquals(bytes(0x17, 0x80, 0x55, 0xF0, 0x10),
                AudioSpecificConfig.aacLc(44000, 2, 1024));
    }

    @Test public void anEldFrameLengthThatDoesNotExistIsRefused() {
        try {
            AudioSpecificConfig.aacEld(44100, 2, 1024);
            fail("1024 samples is not an AAC-ELD frame length");
        } catch (UnsupportedAudioException expected) {
            assertTrue(expected.getMessage().contains("1024"));
        }
    }

    @Test(expected = UnsupportedAudioException.class)
    public void noChannelIsRefused() throws Exception {
        AudioSpecificConfig.aacLc(44100, 0, 1024);
    }

    private static byte[] bytes(int... values) {
        byte[] bytes = new byte[values.length];
        for (int i = 0; i < values.length; i++) bytes[i] = (byte) values[i];
        return bytes;
    }
}
