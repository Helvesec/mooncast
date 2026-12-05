package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class MusicGlassRecipeTest {
    @Test public void theGlassShadesItsCentreWithoutAColourOfItsOwn() {
        for (int colour : new int[] {MusicGlassRecipe.TINT_TOP, MusicGlassRecipe.TINT_BOTTOM}) {
            assertEquals("neutral shade", 0, colour & 0x00ffffff);
            assertTrue((colour >>> 24) >= 16 && (colour >>> 24) <= 26);
        }
        for (int colour : new int[] {MusicGlassRecipe.RIM_TOP, MusicGlassRecipe.RIM_BOTTOM,
                MusicGlassRecipe.INNER_TOP, MusicGlassRecipe.INNER_BOTTOM,
                MusicGlassRecipe.SHEEN_TOP}) {
            assertEquals("neutral light", 0x00ffffff, colour & 0x00ffffff);
        }
        assertTrue((MusicGlassRecipe.SHEEN_TOP >>> 24) <= 8);
        assertEquals(0xff3a8dff, MusicGlassRecipe.HALO);
        assertEquals(0xffc4e2ff, MusicGlassRecipe.HALO_RIM);
        assertEquals(22, MusicGlassRecipe.CORNER_DP, 0);
        assertEquals(1, MusicGlassRecipe.RIM_DP, 0);
        assertTrue((MusicGlassRecipe.RIM_TOP >>> 24) > (MusicGlassRecipe.RIM_BOTTOM >>> 24));
    }

    @Test public void theCentralVeilReducesReferenceLuminanceByTenToTwentyPercent() {
        int green = 0xff384b3d;
        for (int step = 40; step <= 80; step++) {
            int glass = MusicGlassRecipe.over(green, step / 100f);
            double share = luma(glass) / luma(green);
            assertTrue("the centre is shaded, not lit", share <= .90);
            assertTrue("a veil, not an opaque plate", share >= .78);
        }
    }

    @Test public void neutralArtworkRemainsNeutralAtEveryHeight() {
        for (int shade : new int[] {0, 32, 64, 128, 192, 255}) {
            int grey = 0xff000000 | shade << 16 | shade << 8 | shade;
            for (int step = 0; step <= 100; step++) {
                int glass = MusicGlassRecipe.over(grey, step / 100f);
                assertEquals(glass >>> 16 & 255, glass >>> 8 & 255);
                assertEquals(glass >>> 8 & 255, glass & 255);
            }
        }
    }

    @Test public void theBottomHasNoSheenAndTheArtworkStillChangesTheGlass() {
        int light = MusicGlassRecipe.over(0xffffffff, 1);
        int dark = MusicGlassRecipe.over(0xff000000, 1);
        assertEquals(MusicGlassRecipe.composite(MusicGlassRecipe.TINT_BOTTOM, 0xffffffff), light);
        assertEquals(MusicGlassRecipe.composite(MusicGlassRecipe.TINT_BOTTOM, 0xff000000), dark);
        assertTrue("The translucent glass keeps the cover's light", luma(light) > luma(dark));
        assertEquals(0xff112233, MusicGlassRecipe.composite(0xff112233, 0xfffedcba));
        assertEquals(0xfffedcba, MusicGlassRecipe.composite(0x00112233, 0xfffedcba));
    }

    private static double luma(int colour) {
        return .2126 * linear(colour >>> 16 & 255) + .7152 * linear(colour >>> 8 & 255)
                + .0722 * linear(colour & 255);
    }

    private static double linear(int component) {
        double value = component / 255.0;
        return value <= .04045 ? value / 12.92 : Math.pow((value + .055) / 1.055, 2.4);
    }
}
