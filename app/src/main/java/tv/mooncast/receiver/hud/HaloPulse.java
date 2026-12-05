package tv.mooncast.receiver.hud;

/**
 * How lit the halo of the focus is, as the reference layout makes it breathe: it rises
 * from 60 % to full in 1.1 s and falls back as long, on {@link FastOutSlowIn}, for as long
 * as the control keeps the focus. The halo is then that blue at 95 % of how lit it is, and
 * its rim at 70 % plus 30 % of it. A {@code strength} from 0 to 1 scales both, so that the
 * halo fades with what it is drawn on. Computed without Android; {@link FocusHalo} draws it.
 *
 * <p>the reference layout draws the breath on every second frame of the display only
 * ({@link #FRAMES_PER_STEP}): a frame that lands late then leaves no buffer waiting, and
 * the slow curve looks the same at 30 a second.
 *
 * <p>It breathes only where it is seen ({@link #breathes}): Compose stops the clock of its
 * frames when its screen is stopped, and so the halo of the reference layout.
 */
public final class HaloPulse {
    /** the reference layout: how lit the halo is when it takes the focus, and at its lowest. */
    static final float DIM = 0.6f;
    /** the reference layout: how lit it is at its highest. */
    static final float LIT = 1f;
    /** the reference layout: how long it rises, and then falls. */
    static final long BREATH_MILLIS = 1100;
    /** the reference layout: the blue of a blurred halo at full light. */
    static final float HALO = 0.95f;
    /** the reference layout: the rim, at rest and what the breath adds to it. */
    static final float RIM_REST = 0.7f;
    static final float RIM_BREATH = 0.3f;
    /** the reference layout: a display frame in two shows a new step of the breath. */
    public static final int FRAMES_PER_STEP = 2;

    private HaloPulse() {}

    /**
     * How lit the halo is {@code millis} after its control took the focus, from 0.6 to 1.
     * The breath lasts {@code durationScale} times as long, as every animation of Android
     * does (the animator duration scale of its settings). A scale of 0, which a television
     * with its animations off has, leaves the halo lit and still; a scale
     * that is no number counts as 1.
     */
    public static float light(long millis, float durationScale) {
        float scale = Float.isFinite(durationScale) && durationScale >= 0 ? durationScale : 1;
        if (scale == 0) return LIT;
        double breath = BREATH_MILLIS * (double) scale;
        double into = Math.max(0, millis) % (2 * breath);
        if (into < breath) return DIM + (LIT - DIM) * FastOutSlowIn.at((float) (into / breath));
        return LIT - (LIT - DIM) * FastOutSlowIn.at((float) ((into - breath) / breath));
    }

    /**
     * Whether the halo is drawn anew at each frame of the display: while its control has the
     * focus and is seen, on a window shown, itself and all that holds it visible. A device
     * asleep under a paused video stops its screen and keeps it, the HUD up and the focus on
     * its button: nothing is to wake the main thread at each frame for as long as it sleeps.
     * With Android's animations off it is lit and still ({@link #light}).
     */
    public static boolean breathes(boolean focused, boolean seen, float durationScale) {
        return focused && seen && durationScale != 0;
    }

    /** The alpha of the blurred blue, the reference layout. */
    public static float haloAlpha(float light, float strength) {
        return HALO * light * shown(strength);
    }

    /** The alpha of the rim, the reference layout. */
    public static float rimAlpha(float light, float strength) {
        return (RIM_REST + light * RIM_BREATH) * shown(strength);
    }

    private static float shown(float strength) {
        return Math.max(0, Math.min(1, strength));
    }
}
