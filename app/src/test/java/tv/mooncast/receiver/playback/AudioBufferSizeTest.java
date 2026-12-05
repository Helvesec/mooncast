package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AudioBufferSizeTest {
    @Test public void aSmallMinimumGivesTheEightyMillisecondsWanted() {
        // 80 ms of 44100 Hz stereo: 3528 frames of 4 bytes.
        assertEquals(3528 * 4, AudioBufferSize.bytes(2000, 44100, 2));
    }

    @Test public void aMinimumAboveThatLeavesRoomForTheFastestSpeed() {
        // What the emulator's output asks for: 4012 frames. Opened with exactly that, the
        // output refused to play at 1.005 ("arguments out of range").
        int minimum = 4012 * 4;
        int size = AudioBufferSize.bytes(minimum, 44100, 2);
        assertTrue("room for the fast speed: " + size,
                size >= Math.ceil(minimum * AudioSyncPolicy.FAST_SPEED));
        assertEquals(0, size % 4);
        assertTrue("still short: " + size, size <= minimum * 1.06);
    }

    @Test public void theSizeIsAWholeNumberOfFramesForMonoToo() {
        assertEquals(0, AudioBufferSize.bytes(3001, 48000, 1) % 2);
        assertTrue(AudioBufferSize.bytes(3001, 48000, 1) >= 48000 * 80 / 1000 * 2);
    }
}
