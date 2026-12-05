package tv.mooncast.receiver.card;

import tv.mooncast.receiver.R;

/**
 * The sums of the thin ring of a wait (.loader, the design), without Android. CSS
 * draws it as the border of a round box: the whole circle faint, and its top border, the
 * quarter between the two upper diagonals, light. The box turns once a second, clockwise,
 * at an even pace. {@link ThinRingDrawable} draws it.
 */
public final class ThinRing {
    /**
     * Where the light quarter starts at rest, in the degrees of Android, clockwise from
     * three o'clock: 45 degrees before twelve.
     */
    public static final float ARC_START = 225;
    /** The top border of a round box: a quarter of it. */
    public static final float ARC_SWEEP = 90;

    /** How the ring looks, whether it turns, and its colours, resources of the app. */
    public enum Look {
        /** Turning, a turn a second, faint and light. */
        TURNING(true, R.color.card_ring_track, R.color.card_ring_arc),
        /** Still, lighter, as under prefers-reduced-motion. */
        STILL(false, R.color.card_ring_track_still, R.color.card_ring_arc_still);

        public final boolean turns;
        /** The colour of the whole circle. */
        public final int track;
        /** The colour of the light quarter. */
        public final int arc;

        Look(boolean turns, int track, int arc) {
            this.turns = turns;
            this.track = track;
            this.arc = arc;
        }
    }

    private ThinRing() {}

    /**
     * How the ring looks when Android moves things ({@code animatorsEnabled}), or not:
     * animations off in its settings, or their duration scale at nothing.
     */
    public static Look look(boolean animatorsEnabled) {
        return animatorsEnabled ? Look.TURNING : Look.STILL;
    }

    /** Where the light quarter starts when {@code turn} of a turn is made, from 0 to 1. */
    public static float arcStart(float turn) {
        float start = (ARC_START + 360 * turn) % 360;
        return start < 0 ? start + 360 : start;
    }

    /** {@code colour}, an ARGB of Android, under an alpha of {@code alpha} out of 255. */
    public static int faded(int colour, int alpha) {
        int faded = Math.round((colour >>> 24) * alpha / 255f);
        return faded << 24 | colour & 0xFFFFFF;
    }

    /**
     * The radius of the middle of the stroke of a ring {@code size} across with its stroke
     * of {@code stroke}: CSS counts the size of the box with its border inside.
     */
    public static float radius(float size, float stroke) {
        return (size - stroke) / 2;
    }
}
