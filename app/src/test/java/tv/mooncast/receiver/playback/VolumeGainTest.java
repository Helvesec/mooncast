package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class VolumeGainTest {
    @Test public void aSoundSilencedByThisDeviceIsNotHeardWhateverItsVolume() {
        assertEquals(0f, VolumeGain.heard(1f, true), 0f);
        assertEquals(0.25f, VolumeGain.heard(0.25f, false), 0f);
    }

    @Test public void zeroDecibelsIsFullVolume() {
        assertEquals(1f, VolumeGain.fromDecibels(0), 0f);
    }

    @Test public void minusSixDecibelsIsAboutHalf() {
        assertEquals(0.5012f, VolumeGain.fromDecibels(-6), 1e-4f);
    }

    @Test public void minusTwentyDecibelsIsATenth() {
        assertEquals(0.1f, VolumeGain.fromDecibels(-20), 1e-6f);
    }

    /** The lowest step of the volume keys of an iPhone: what is drawn there is silence. */
    @Test public void theBottomOfTheRangeIsSilence() {
        assertEquals(0f, VolumeGain.fromDecibels(-30), 0f);
        assertTrue(VolumeGain.silent(-30));
        assertTrue(VolumeGain.silent(Math.nextDown(-30.0)));
    }

    @Test public void theStepAboveTheBottomKeepsItsPlaceOnTheScale() {
        assertEquals(0.03924f, VolumeGain.fromDecibels(-28.125), 1e-5f);
        assertFalse(VolumeGain.silent(-28.125));
    }

    /** Only the bottom itself is silence: however little above it, the scale goes on. */
    @Test public void aHairAboveTheBottomIsStillHeard() {
        for (double above : new double[] {Math.nextUp(-30.0), -29.999999, -29.99}) {
            assertEquals("at " + above, 0.03162f, VolumeGain.fromDecibels(above), 5e-5f);
            assertFalse("at " + above, VolumeGain.silent(above));
        }
    }

    @Test public void minus144IsMuted() {
        assertEquals(0f, VolumeGain.fromDecibels(-144), 0f);
    }

    @Test public void belowTheRangeIsSilence() {
        assertEquals(0f, VolumeGain.fromDecibels(-30.5), 0f);
    }

    @Test public void aboveTheRangeIsFullVolume() {
        assertEquals(1f, VolumeGain.fromDecibels(3), 0f);
    }

    @Test public void notANumberIsSilence() {
        assertEquals(0f, VolumeGain.fromDecibels(Double.NaN), 0f);
    }
}
