package tv.mooncast.receiver.music;

/** A smoked fallback, or a translucent tint over the system's real background blur. */
public final class MusicBubbleGlassRecipe {
    public static final int TINT_TOP = 0xFA102D2A;
    public static final int TINT_BOTTOM = 0xFA102D2A;
    public static final int BLURRED_TOP = 0xD910302E;
    public static final int BLURRED_BOTTOM = 0xD910302E;
    public static final float CORNER_DP = 19;
    public static final int RIM_TOP = 0x80FFFFFF;
    public static final int RIM_BOTTOM = 0x40FFFFFF;
    public static final int SHEEN_TOP = 0x03FFFFFF;
    public static final int LEFT_LIGHT = 0x18FFFFFF;
    public static final int RIGHT_LIGHT = 0x1AFFFFFF;
    public static final int GLOW_TOP = 0x08FFFFFF;
    public static final int GLOW_BOTTOM = 0x05FFFFFF;
    public static final int TRACK = 0x2EFFFFFF;
    public static final int PROGRESS = 0xFF63D4F4;
    public static final int THUMB = 0xFF80DFFC;

    private MusicBubbleGlassRecipe() { }

    /** The middle of the smoke, outside the local edge light and corner reflection. */
    public static int over(int behind, float down) {
        return over(behind, down, false);
    }

    public static int over(int behind, float down, boolean blurred) {
        float position = Math.max(0, Math.min(1, down));
        int tinted = MusicGlassRecipe.composite(
                MusicGlassRecipe.blend(blurred ? BLURRED_TOP : TINT_TOP,
                        blurred ? BLURRED_BOTTOM : TINT_BOTTOM, position), behind);
        int sheen = Math.round((SHEEN_TOP >>> 24)
                * Math.max(0, 1 - position / MusicGlassRecipe.SHEEN_DEPTH));
        return MusicGlassRecipe.composite(sheen << 24 | 0xffffff, tinted);
    }
}
