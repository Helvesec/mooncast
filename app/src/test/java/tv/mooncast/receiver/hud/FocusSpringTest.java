package tv.mooncast.receiver.hud;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The round button of the HUD grows by 2.5 % on the spring of Compose that the reference layout gives
 * a tile with the focus: critically damped, of stiffness 1 500,
 * ended a hundredth of a unit from where it goes.
 */
public class FocusSpringTest {
    /** The spring stepped by hand, a microsecond at a time: x'' = −k·x − 2√k·x'. */
    private static double stepped(double seconds) {
        double k = 1500;
        double x = -1;
        double v = 0;
        double dt = 1e-6;
        for (double t = 0; t < seconds; t += dt) {
            double a = -k * x - 2 * Math.sqrt(k) * v;
            v += a * dt;
            x += v * dt;
        }
        return 1 + x;
    }

    @Test public void itFollowsACriticallyDampedSpringOfStiffnessFifteenHundred() {
        for (float fraction = 0.1f; fraction < 1; fraction += 0.1f) {
            assertEquals("at " + fraction, stepped(fraction * FocusSpring.MILLIS / 1000.0),
                    FocusSpring.at(fraction), 1e-3);
        }
        assertEquals(0, FocusSpring.at(0), 0);
        assertEquals(0, FocusSpring.at(-1), 0);
        assertEquals(1, FocusSpring.at(2), 0);
    }

    /** It ends once within 0.01 of where the 0.025 of the growth goes, and is put there. */
    @Test public void itEndsAHundredthOfAUnitFromWhereItGoes() {
        double left = 0.025 * (1 - FocusSpring.at(0.999f));
        assertEquals(0.01, left, 2e-4);
        assertTrue("not before", 0.025 * (1 - FocusSpring.at(0.95f)) > 0.01);
        assertEquals(1, FocusSpring.at(1), 0);
    }
}
