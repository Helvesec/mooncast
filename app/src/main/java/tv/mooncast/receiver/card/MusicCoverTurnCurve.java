package tv.mooncast.receiver.card;

/** The cover turns at a constant middle speed, easing through its first and last thirty degrees. */
public final class MusicCoverTurnCurve {
    private static final float RAMP = 30f + 30f * (float) Math.log(5f);
    private static final float TOTAL = 300f + 2f * RAMP;

    private MusicCoverTurnCurve() { }

    /** Normalized angle for a normalized time, including both flat rest frames. */
    public static float at(float fraction) {
        float distance = Math.max(0f, Math.min(1f, fraction)) * TOTAL;
        float angle;
        if (distance < 30f) angle = distance * .2f;
        else if (distance < RAMP) angle = 6f * (float) Math.exp((distance - 30f) / 30f);
        else if (distance < TOTAL - RAMP) angle = distance - (RAMP - 30f);
        else if (distance < TOTAL - 30f)
            angle = 360f - 6f * (float) Math.exp((TOTAL - distance - 30f) / 30f);
        else angle = 360f - (TOTAL - distance) * .2f;
        return angle / 360f;
    }

    /** The flat fallback mirrors its back and retains a visible sliver when seen edge-on. */
    public static float width(float degrees) {
        float width = (float) Math.cos(degrees * ((float) Math.PI / 180f));
        return Math.abs(width) < .01f ? (width < 0f ? -.01f : .01f) : width;
    }

    /** The flat cover becomes a lens only over the first and last thirty degrees. */
    public static float effect(float degrees) {
        float turned = ((degrees % 360f) + 360f) % 360f;
        float ramp = Math.max(0f, Math.min(1f, Math.min(turned, 360f - turned) / 30f));
        return ramp * ramp * (3f - 2f * ramp);
    }
}
