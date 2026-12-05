package tv.mooncast.receiver.volume;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.playback.VolumeGain;

/** The volume a sender sets, as the screen says it: sixteen steps, as the keys of an iPhone. */
public class VolumeShownTest {
    @Test public void fullAndAboveIsSixteenSteps() {
        assertEquals(16, VolumeShown.of(0).steps);
        assertEquals(1f, VolumeShown.of(0).share, 0f);
        assertEquals(16, VolumeShown.of(3).steps);
        assertEquals(1f, VolumeShown.of(3).share, 0f);
        assertFalse(VolumeShown.of(0).silent());
    }

    /** An iPhone goes from 0 dB down to -30 dB by steps of 1.875 dB: one step each. */
    @Test public void eachStepOfAnIphoneIsOneStep() {
        for (int n = 0; n <= 16; n++) {
            assertEquals("step " + n, 16 - n, VolumeShown.of(-1.875 * n).steps);
        }
        assertEquals(8, VolumeShown.of(-15).steps);
        assertEquals(1, VolumeShown.of(-28.125).steps);
    }

    /** The bottom of the range plays nothing, as all that lies below it, and "muted". */
    @Test public void theBottomAndBelowIsSilent() {
        assertEquals(0, VolumeShown.of(-30).steps);
        assertTrue(VolumeShown.of(-30).silent());
        assertEquals(0f, VolumeShown.of(-30).share, 0f);
        for (double below : new double[] {-30.5, -144, Double.NaN}) {
            VolumeShown shown = VolumeShown.of(below);
            assertEquals("at " + below, 0, shown.steps);
            assertEquals("at " + below, 0f, shown.share, 0f);
            assertTrue("at " + below, shown.silent());
        }
    }

    /** Less than half a step above the bottom is heard: it is drawn as a step, not as silence. */
    @Test public void whatIsHeardHasAStep() {
        for (double heard : new double[] {Math.nextUp(-30.0), -29.999999, -29.99, -29.07}) {
            assertEquals("at " + heard, 1, VolumeShown.of(heard).steps);
            assertFalse("at " + heard, VolumeShown.of(heard).silent());
        }
    }

    /** The loudspeaker is struck through where nothing is heard, and nowhere else. */
    @Test public void whatIsDrawnAsSilentIsWhatIsNotHeard() {
        agrees(Math.nextUp(-30.0));
        agrees(-29.999999);
        agrees(-144);
        agrees(Double.NaN);
        agrees(Double.NEGATIVE_INFINITY);
        agrees(Double.POSITIVE_INFINITY);
        for (int hundredths = -3100; hundredths <= 100; hundredths++) agrees(hundredths / 100.0);
    }

    private static void agrees(double decibels) {
        boolean unheard = VolumeGain.fromDecibels(decibels) == 0;
        VolumeShown shown = VolumeShown.of(decibels);
        assertEquals("at " + decibels, unheard, shown.silent());
        assertEquals("at " + decibels, unheard,
                VolumeColumn.of(shown).sign == VolumeColumn.Sign.SILENT);
    }

    /** A sender that is not an iPhone may set any value: it reads as the nearest step. */
    @Test public void aValueBetweenTwoStepsGoesToTheNearest() {
        VolumeShown shown = VolumeShown.of(-11.123877);
        assertEquals(10, shown.steps);
        assertTrue("share " + shown.share, shown.share > 0.62f && shown.share < 0.63f);
        // 9.6 steps, then 9.49: the nearest, up or down.
        assertEquals(10, VolumeShown.of(-12).steps);
        assertEquals(9, VolumeShown.of(-12.2).steps);
    }

    @Test public void twoLevelsThatReadTheSameAreEqual() {
        assertEquals(VolumeShown.of(-1.875), VolumeShown.of(-1.875));
        assertEquals(VolumeShown.of(-1.875).hashCode(), VolumeShown.of(-1.875).hashCode());
        assertEquals(VolumeShown.of(-30), VolumeShown.of(-144));
        assertEquals(VolumeShown.of(0), VolumeShown.of(6));
        assertNotEquals(VolumeShown.of(-1.875), VolumeShown.of(-3.75));
        // The same step, but not the same place on a drawing that is not in steps.
        assertNotEquals(VolumeShown.of(-11.1), VolumeShown.of(-11.2));
    }

    @Test public void itReadsInTheLogAsStepsOrSilence() {
        assertEquals("15 of 16", VolumeShown.of(-1.875).toString());
        assertEquals("16 of 16", VolumeShown.of(0).toString());
        assertEquals("silent", VolumeShown.of(-144).toString());
    }
}
