package tv.mooncast.receiver.card;

/**
 * The curves of CSS the design moves its cards on, each a cubic Bézier from 0,0 to 1,1
 * through two inner points (CSS Easing Functions, "ease", "ease-in", "ease-out"). They are
 * computed here without Android, for the frames of an animator and for their tests; an
 * animator of Android drives them linearly and asks {@link #at} where each frame is.
 */
public enum CardCurve {
    /** A card that comes in: fast, then slower and slower. */
    EASE_OUT(0, 0, 0.58, 1),
    /** A card that goes: slow, then faster and faster. */
    EASE_IN(0.42, 0, 1, 1),
    /** A wait that fades in, a failure that comes and goes. */
    EASE(0.25, 0.1, 0.25, 1),
    /** The landscape dissolve, matching the launcher's FastOutSlowIn tween. */
    FAST_OUT_SLOW_IN(0.4, 0, 0.2, 1);

    /** Far finer than a step of an alpha or a pixel of a rise. */
    private static final double CLOSE = 1e-7;

    private final double x1;
    private final double y1;
    private final double x2;
    private final double y2;

    CardCurve(double x1, double y1, double x2, double y2) {
        this.x1 = x1;
        this.y1 = y1;
        this.x2 = x2;
        this.y2 = y2;
    }

    /** How far the curve is when {@code fraction} of its time has gone, from 0 to 1. */
    public float at(float fraction) {
        if (!(fraction > 0)) return 0;
        if (fraction >= 1) return 1;
        // Across, the curve grows with its parameter: halving finds where it is.
        double low = 0;
        double high = 1;
        while (high - low > CLOSE) {
            double middle = (low + high) / 2;
            if (bezier(middle, x1, x2) < fraction) low = middle;
            else high = middle;
        }
        return (float) bezier((low + high) / 2, y1, y2);
    }

    /** One coordinate of the curve at {@code t}, its two inner points at {@code a} and {@code b}. */
    private static double bezier(double t, double a, double b) {
        double rest = 1 - t;
        return 3 * rest * rest * t * a + 3 * rest * t * t * b + t * t * t;
    }
}
