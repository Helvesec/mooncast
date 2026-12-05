package tv.mooncast.receiver.music;

/** Neutral translucent music glass, its lit edge and still halo. Values are in dp and ARGB. */
public final class MusicGlassRecipe {
    public static final int TINT_TOP = 0x12000000;
    public static final int TINT_BOTTOM = 0x18000000;
    public static final int RIM_TOP = 0x47ffffff;
    public static final int RIM_BOTTOM = 0x38ffffff;
    public static final int SHEEN_TOP = 0x03ffffff;
    public static final int INNER_TOP = 0x14ffffff;
    public static final int INNER_BOTTOM = 0x20ffffff;
    public static final float SHEEN_DEPTH = .4f;
    public static final float CORNER_DP = 22;
    public static final float RIM_DP = 1;
    public static final int HALO = 0xff3a8dff;
    public static final int HALO_RIM = 0xffc4e2ff;

    private MusicGlassRecipe() {}

    /** The interior away from the edge lights, for contrast measurements over a cover. */
    public static int over(int cover, float down) {
        float position = Math.max(0, Math.min(1, down));
        int tinted = composite(blend(TINT_TOP, TINT_BOTTOM, position), cover);
        int sheen = Math.round((SHEEN_TOP >>> 24) * Math.max(0, 1 - position / SHEEN_DEPTH));
        return composite(sheen << 24 | 0xffffff, tinted);
    }

    /** Straight ARGB interpolation for the vertical glass layers. */
    public static int blend(int top, int bottom, float share) {
        int result = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            int start = top >>> shift & 255;
            int end = bottom >>> shift & 255;
            result |= Math.round(start + (end - start) * share) << shift;
        }
        return result;
    }

    /** An alpha colour over an opaque pixel, with integer rounding. */
    public static int composite(int foreground, int background) {
        int alpha = foreground >>> 24;
        int result = 0xff000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            int front = foreground >>> shift & 255;
            int back = background >>> shift & 255;
            result |= (front * alpha + back * (255 - alpha) + 127) / 255 << shift;
        }
        return result;
    }
}
