package tv.mooncast.receiver.hud;

/**
 * The curve the reference layout moves its HUD on (FastOutSlowInEasing of Compose): a cubic Bézier
 * from 0,0 to 1,1 through 0.4,0 and 0.2,1. It leaves fast and arrives slowly. Android has
 * the same curve as {@code new PathInterpolator(0.4f, 0f, 0.2f, 1f)} for an animator; this
 * one is computed without Android, for what is drawn frame by frame and for its tests.
 */
public final class FastOutSlowIn {
    private static final double X1 = 0.4;
    private static final double Y1 = 0;
    private static final double X2 = 0.2;
    private static final double Y2 = 1;
    /** Far finer than a pixel of a halo or a step of an alpha. */
    private static final double CLOSE = 1e-7;

    private FastOutSlowIn() {}

    /** How far the curve is when {@code fraction} of its time has gone, from 0 to 1. */
    public static float at(float fraction) {
        if (!(fraction > 0)) return 0;
        if (fraction >= 1) return 1;
        // The time of the curve grows with its parameter: halving finds it.
        double low = 0;
        double high = 1;
        while (high - low > CLOSE) {
            double middle = (low + high) / 2;
            if (bezier(middle, X1, X2) < fraction) low = middle;
            else high = middle;
        }
        return (float) bezier((low + high) / 2, Y1, Y2);
    }

    /** One coordinate of the curve at {@code t}, its two inner points at {@code a} and {@code b}. */
    private static double bezier(double t, double a, double b) {
        double rest = 1 - t;
        return 3 * rest * rest * t * a + 3 * rest * t * t * b + t * t * t;
    }
}
