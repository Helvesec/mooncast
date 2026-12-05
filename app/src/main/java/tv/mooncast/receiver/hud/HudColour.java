package tv.mooncast.receiver.hud;

/** The colours of the reference layout as colours of Android. */
public final class HudColour {
    private HudColour() {}

    /**
     * {@code rgb} at {@code alpha}, from 0 to 1, as an ARGB colour of Android: the alpha is
     * the byte Compose makes of it, round(alpha × 255).
     */
    public static int of(int rgb, float alpha) {
        int byteOf = (int) (Math.max(0, Math.min(1, alpha)) * 255 + 0.5f);
        return byteOf << 24 | rgb & 0xFFFFFF;
    }
}
