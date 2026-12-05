package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Measured smoke suppresses scene detail; the system-blurred mode keeps more translucency. */
public final class MusicBubbleGlassRecipeTest {
    @Test public void theSmokeKeepsTheReferenceColourWithoutGoingOpaque() {
        assertEquals(0xFA102D2A, MusicBubbleGlassRecipe.TINT_TOP);
        assertEquals(0xFA102D2A, MusicBubbleGlassRecipe.TINT_BOTTOM);
        for (int tint : new int[] {MusicBubbleGlassRecipe.TINT_TOP,
                MusicBubbleGlassRecipe.TINT_BOTTOM}) {
            assertTrue((tint >>> 24) >= 250);
            assertTrue((tint >>> 24) < 255);
        }
        // The palm scene's measured mean is (26,39,14); the reference interior is
        // (16.7,44.4,40.4). Neither the private cover nor its text enters this fixture.
        int middle = MusicBubbleGlassRecipe.over(0xff1a270e, .6f);
        assertEquals(17, middle >>> 16 & 255, 1);
        assertEquals(44, middle >>> 8 & 255, 1);
        assertEquals(40, middle & 255, 1);
    }

    @Test public void theBubbleKeepsItsOwnRimAndSheenWithoutChangingTheScreen() {
        assertEquals(0x80FFFFFF, MusicBubbleGlassRecipe.RIM_TOP);
        assertEquals(0x40FFFFFF, MusicBubbleGlassRecipe.RIM_BOTTOM);
        assertEquals(0x03FFFFFF, MusicBubbleGlassRecipe.SHEEN_TOP);
        assertEquals(0x2EFFFFFF, MusicBubbleGlassRecipe.TRACK);
        assertEquals(19, MusicBubbleGlassRecipe.CORNER_DP, 0);
    }

    @Test public void whiteTextIsReadableEvenOverAWhiteAppWithoutHidingThatApp() {
        for (int step = 0; step <= 100; step++) {
            float down = step / 100f;
            int light = MusicBubbleGlassRecipe.over(0xffffffff, down);
            int dark = MusicBubbleGlassRecipe.over(0xff000000, down);
            int secondary = MusicGlassRecipe.composite(0xf2ffffff, light);
            assertTrue("white text at " + down, contrast(0xffffffff, light) >= 4.5);
            assertTrue("secondary text at " + down, contrast(secondary, light) >= 4.5);
            assertTrue("the window is still translucent", (light & 255) > (dark & 255));
            assertTrue("a white-to-black detail is almost suppressed",
                    (light & 255) - (dark & 255) <= 16);
        }
    }

    @Test public void aNeutralHostHasNoBlueDominanceAndBlurKeepsMoreOfItsScene() {
        for (int behind : new int[] {0xff000000, 0xff808080, 0xffffffff}) {
            for (boolean blurred : new boolean[] {false, true}) {
                int colour = MusicBubbleGlassRecipe.over(behind, .6f, blurred);
                assertTrue((colour >>> 8 & 255) >= (colour & 255));
                assertTrue((colour & 255) > (colour >>> 16 & 255));
            }
        }
        assertTrue((MusicBubbleGlassRecipe.BLURRED_TOP >>> 24)
                < (MusicBubbleGlassRecipe.TINT_TOP >>> 24));
    }

    @Test public void theSmokeSuppressesThePalmsLocalContrastToTheReferenceLevel() {
        // Dark and light foliage samples bracketing the measured 5th–95th percentiles.
        int low = MusicBubbleGlassRecipe.over(0xff060903, .6f);
        int high = MusicBubbleGlassRecipe.over(0xff465523, .6f);
        double ratio = (luma(high) + .05) / (luma(low) + .05);
        assertTrue("reference local contrast is about1.05", ratio <= 1.07);
    }

    private static double contrast(int foreground, int background) {
        return (luma(foreground) + .05) / (luma(background) + .05);
    }

    private static double luma(int colour) {
        return .2126 * linear(colour >>> 16 & 255) + .7152 * linear(colour >>> 8 & 255)
                + .0722 * linear(colour & 255);
    }

    private static double linear(int channel) {
        double value = channel / 255.0;
        return value <= .04045 ? value / 12.92 : Math.pow((value + .055) / 1.055, 2.4);
    }
}
