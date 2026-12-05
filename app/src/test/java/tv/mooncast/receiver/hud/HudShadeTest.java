package tv.mooncast.receiver.hud;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * The veil of the HUD is the one the design read in the reference layout: "Vertical :
 * 52 % en haut, 12 % à 18 % de la hauteur, 30 % à 40 %, 65 % à 72 %, 78 % en bas.
 * Horizontal : rien jusqu'à 58 % de la largeur, 32 % au bord droit."
 */
public class HudShadeTest {
    private static int black(double alpha) {
        return (int) (alpha * 255 + 0.5) << 24;
    }

    @Test public void downTheScreenItHasFiveStops() {
        assertArrayEquals(new float[] {0f, 0.18f, 0.40f, 0.72f, 1f}, HudShade.downStops(), 0);
        assertArrayEquals(new int[] {black(0.52), black(0.12), black(0.30), black(0.65),
                black(0.78)}, HudShade.downColours());
    }

    @Test public void acrossItIsNothingUntilFiftyEightPercentThenDarkerToTheRight() {
        assertArrayEquals(new float[] {0f, 0.58f, 1f}, HudShade.acrossStops(), 0);
        assertArrayEquals(new int[] {black(0), black(0), black(0.32)},
                HudShade.acrossColours());
    }

    @Test public void eachStopHasItsColourAndTheyGoDownTheScreen() {
        assertEquals(HudShade.downStops().length, HudShade.downColours().length);
        assertEquals(HudShade.acrossStops().length, HudShade.acrossColours().length);
        float[] stops = HudShade.downStops();
        for (int i = 1; i < stops.length; i++) assertEquals(true, stops[i] > stops[i - 1]);
    }

    /** What a caller does with the stops it is given is not the veil's. */
    @Test public void theStopsGivenAreACopy() {
        HudShade.downStops()[1] = 0.5f;
        assertEquals(0.18f, HudShade.downStops()[1], 0);
    }
}
