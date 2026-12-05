package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** How much a player holds loaded ahead, by the memory of the device: the rule. */
public class BufferLimitsTest {
    @Test public void aDeviceTheSystemSaysHasLittleMemoryHoldsLess() {
        BufferLimits stick = BufferLimits.of(true, 192, false);
        assertTrue(stick.bounded);
        assertEquals("holds 15 s of the video ahead and 24 MB at the most: the system says "
                + "this device has little memory, an app is given 192 MB here",
                stick.toString());
    }

    @Test public void aDeviceThatGivesAnAppLittleHoldsLessWhateverTheSystemSays() {
        assertEquals(128, BufferLimits.LITTLE_MEMORY_CLASS_MB);
        assertTrue(BufferLimits.of(false, 64, false).bounded);
        assertTrue(BufferLimits.of(false, 96, false).bounded);
        assertTrue(BufferLimits.of(false, 128, false).bounded);
        assertEquals("holds 15 s of the video ahead and 24 MB at the most: an app is given "
                + "96 MB here", BufferLimits.of(false, 96, false).toString());
    }

    @Test public void everyOtherDeviceIsLeftAsMedia3SetsIt() {
        for (int given : new int[] {129, 192, 256, 384, 512}) {
            assertFalse(given + " MB", BufferLimits.of(false, given, false).bounded);
        }
        assertEquals("holds as much of the video ahead as media3 sets: an app is given "
                + "256 MB here", BufferLimits.of(false, 256, false).toString());
    }

    /** What the rule bounds to: a quarter of the least a device of little memory gives. */
    @Test public void theBoundsAreFifteenSecondsAndTwentyFourMegabytes() {
        assertEquals(15_000, BufferLimits.SHORT_MS);
        assertEquals(24 * 1024 * 1024, BufferLimits.SHORT_BYTES);
        assertTrue(BufferLimits.SHORT_BYTES <= 96 * 1024 * 1024 / 4);
    }

    @Test public void aTrialHasADeviceTakenForOneOfLittleMemory() {
        BufferLimits forced = BufferLimits.of(false, 256, true);
        assertTrue(forced.bounded);
        assertEquals("holds 15 s of the video ahead and 24 MB at the most: a trial asks for "
                + "it, though an app is given 256 MB here", forced.toString());
        // One that is so already says why by itself.
        assertEquals(BufferLimits.of(true, 96, false).toString(),
                BufferLimits.of(true, 96, true).toString());
    }
}
