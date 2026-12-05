package tv.mooncast.receiver.hud;

/**
 * The veil the HUD of the reference layout lays over the whole picture (the reference layout
 *): two black gradients, one over the other. Down the screen it is dark at the top,
 * light under the band of the top, then darker and darker towards the bottom, in five
 * stops; across it is nothing until 58 % of the width, then darker towards the right
 * edge. Each stop is where it is, from 0 to 1, and how dark, as an ARGB colour of Android.
 * {@link HudShadeDrawable} draws it.
 */
public final class HudShade {
    /** the reference layout. */
    private static final float[] DOWN_AT = {0f, 0.18f, 0.40f, 0.72f, 1f};
    private static final float[] DOWN_DARK = {0.52f, 0.12f, 0.30f, 0.65f, 0.78f};
    /** the reference layout. */
    private static final float[] ACROSS_AT = {0f, 0.58f, 1f};
    private static final float[] ACROSS_DARK = {0f, 0f, 0.32f};

    private HudShade() {}

    /** Where the stops down the screen are, from the top. */
    public static float[] downStops() {
        return DOWN_AT.clone();
    }

    /** The black of each stop down the screen. */
    public static int[] downColours() {
        return blacks(DOWN_DARK);
    }

    /** Where the stops across the screen are, from the left. */
    public static float[] acrossStops() {
        return ACROSS_AT.clone();
    }

    /** The black of each stop across the screen. */
    public static int[] acrossColours() {
        return blacks(ACROSS_DARK);
    }

    private static int[] blacks(float[] dark) {
        int[] colours = new int[dark.length];
        for (int i = 0; i < dark.length; i++) colours[i] = HudColour.of(0x000000, dark[i]);
        return colours;
    }
}
