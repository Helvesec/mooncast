package tv.mooncast.receiver.hud;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The halo of the focus breathes as in the reference layout: from 60 % to
 * full in 1.1 s on the curve FastOutSlowIn, back as long, again and again; still and full
 * when Android's animations are off.
 */
public class HaloPulseTest {
    private static final float NEAR = 1e-4f;

    /**
     * FastOutSlowIn read off its curve point by point, as finely as a hundred thousandth of
     * its course: the cubic Bézier 0,0 0.4,0 0.2,1 1,1.
     */
    private static float curve(float fraction) {
        float best = 0;
        double closest = Double.MAX_VALUE;
        for (int i = 0; i <= 100_000; i++) {
            double t = i / 100_000.0;
            double rest = 1 - t;
            double x = 3 * rest * rest * t * 0.4 + 3 * rest * t * t * 0.2 + t * t * t;
            if (Math.abs(x - fraction) < closest) {
                closest = Math.abs(x - fraction);
                best = (float) (3 * rest * t * t + t * t * t);
            }
        }
        return best;
    }

    @Test public void theCurveIsFastOutSlowIn() {
        assertEquals(0, FastOutSlowIn.at(0), 0);
        assertEquals(1, FastOutSlowIn.at(1), 0);
        for (float fraction = 0.05f; fraction < 1; fraction += 0.05f) {
            assertEquals("at " + fraction, curve(fraction), FastOutSlowIn.at(fraction), 1e-4f);
        }
        // Half the time gone, more than three quarters of the way done.
        assertEquals(0.7756f, FastOutSlowIn.at(0.5f), NEAR);
        assertEquals(0, FastOutSlowIn.at(-1), 0);
        assertEquals(1, FastOutSlowIn.at(2), 0);
    }

    @Test public void theHaloRisesFromSixtyPercentToFullInOnePointOneSeconds() {
        assertEquals(0.6f, HaloPulse.light(0, 1), NEAR);
        assertEquals(0.6f + 0.4f * curve(0.25f), HaloPulse.light(275, 1), NEAR);
        assertEquals(0.6f + 0.4f * curve(0.5f), HaloPulse.light(550, 1), NEAR);
        assertEquals(1, HaloPulse.light(1100, 1), NEAR);
    }

    @Test public void itFallsBackAsLongAndBreathesAgain() {
        assertEquals(1 - 0.4f * curve(0.5f), HaloPulse.light(1650, 1), NEAR);
        assertEquals(0.6f, HaloPulse.light(2200, 1), NEAR);
        // The same breath every 2.2 s, as long as the control keeps the focus.
        for (long millis = 0; millis < 2200; millis += 37) {
            assertEquals(HaloPulse.light(millis, 1), HaloPulse.light(millis + 10 * 2200, 1), NEAR);
        }
        float lowest = 1;
        float highest = 0;
        for (long millis = 0; millis < 6600; millis += 16) {
            float light = HaloPulse.light(millis, 1);
            lowest = Math.min(lowest, light);
            highest = Math.max(highest, light);
        }
        assertEquals(0.6f, lowest, 0.001f);
        assertEquals(1, highest, 0.001f);
    }

    @Test public void itBreathesAsSlowlyAsAndroidSaysAnimationsGo() {
        assertEquals(1, HaloPulse.light(2200, 2), NEAR);
        assertEquals(HaloPulse.light(550, 1), HaloPulse.light(1100, 2), NEAR);
        assertEquals(HaloPulse.light(550, 1), HaloPulse.light(275, 0.5f), NEAR);
    }

    @Test public void withTheAnimationsOffItIsFullAndStill() {
        for (long millis = 0; millis < 3000; millis += 100) {
            assertEquals(1, HaloPulse.light(millis, 0), 0);
        }
        // A scale that is no number is no reason to stop it.
        assertEquals(0.6f, HaloPulse.light(0, Float.NaN), NEAR);
        assertEquals(1, HaloPulse.light(1100, Float.NaN), NEAR);
        assertEquals(1, HaloPulse.light(1100, -1), NEAR);
    }

    /**
     * The halo breathes on a control with the focus that is seen; a screen stopped under a
     * paused video, the device asleep, keeps the focus on its button and stops the breath.
     * With Android's animations off it never breathes; a scale that is no number does.
     */
    @Test public void theHaloBreathesOnlyWhereItIsSeen() {
        assertTrue(HaloPulse.breathes(true, true, 1));
        assertFalse("the screen is stopped", HaloPulse.breathes(true, false, 1));
        assertFalse("no focus", HaloPulse.breathes(false, true, 1));
        assertFalse(HaloPulse.breathes(false, false, 1));
        assertFalse("animations off", HaloPulse.breathes(true, true, 0));
        assertTrue(HaloPulse.breathes(true, true, Float.NaN));
        assertTrue(HaloPulse.breathes(true, true, 0.5f));
    }

    @Test public void theBlueAndTheRimFollowTheBreath() {
        assertEquals(0.95f * 0.6f, HaloPulse.haloAlpha(0.6f, 1), NEAR);
        assertEquals(0.95f, HaloPulse.haloAlpha(1, 1), NEAR);
        assertEquals(0.7f + 0.3f * 0.6f, HaloPulse.rimAlpha(0.6f, 1), NEAR);
        assertEquals(1, HaloPulse.rimAlpha(1, 1), NEAR);
        // A halo half faded is half as strong, and one gone is not drawn.
        assertEquals(0.95f / 2, HaloPulse.haloAlpha(1, 0.5f), NEAR);
        assertEquals(0.5f, HaloPulse.rimAlpha(1, 0.5f), NEAR);
        assertEquals(0, HaloPulse.haloAlpha(1, 0), 0);
        assertEquals(0, HaloPulse.rimAlpha(1, -1), 0);
        assertEquals(0.95f, HaloPulse.haloAlpha(1, 3), NEAR);
    }

    /** As Compose makes a colour of an alpha: round(alpha × 255). */
    @Test public void aColourTakesTheAlphaAsComposeMakesIt() {
        assertEquals(0xF23A8DFF, HudColour.of(0x3A8DFF, 0.95f));
        assertEquals(0x4DFFFFFF, HudColour.of(0xFFFFFF, 0.3f));
        assertEquals(0x003A8DFF, HudColour.of(0xFF3A8DFF, 0));
        assertEquals(0xFFC4E2FF, HudColour.of(0xC4E2FF, 1.5f));
        assertTrue(HudColour.of(0xC4E2FF, 0.0019f) >>> 24 == 0);
    }
}
