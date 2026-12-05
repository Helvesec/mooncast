package tv.mooncast.receiver.hud;

/**
 * The spring a tile of the reference layout grows on when it takes the focus, and shrinks back on when
 * it loses it: {@code spring()} of Compose, which does not bounce
 * (damping ratio 1) and has a stiffness of 1 500. Such a spring, critically damped, is
 * 1 − (1 + ωt)·e^(−ωt) of its way at t, ω = √1500 a second. Compose gives it the time it
 * takes to come within a hundredth of a unit of its end, the threshold of an
 * {@code Animatable} of a float, and then puts it there: for the 0.025 a tile grows, from
 * 0.4 of the way left, {@link #MILLIS}. Computed without Android, for the screen to animate
 * and for its tests.
 */
public final class FocusSpring {
    /** How long the spring of a tile runs: (1 + ωt)·e^(−ωt) = 0.01 / 0.025 at t. */
    public static final long MILLIS = 52;
    /** √1500, the spring's own pace, a second. */
    private static final double OMEGA = Math.sqrt(1500);

    private FocusSpring() {}

    /**
     * How far the spring is, from 0 to 1, when {@code fraction} of {@link #MILLIS} is gone:
     * at its end it is put where it goes.
     */
    public static float at(float fraction) {
        if (!(fraction > 0)) return 0;
        if (fraction >= 1) return 1;
        double t = OMEGA * fraction * MILLIS / 1000.0;
        return (float) (1 - (1 + t) * Math.exp(-t));
    }
}
