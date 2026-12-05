package tv.mooncast.receiver.card;

/** The music keeps its artwork while another app card makes its own words readable. */
final class MusicWordCover {
    private static final long MILLIS = 180;
    private float from = 1;
    private float target = 1;
    private long began;

    void covered(boolean covered, long now, boolean animate) {
        float next = covered ? 0 : 1;
        if (next == target) return;
        from = alpha(now, animate);
        target = next;
        began = now;
        if (!animate) from = target;
    }

    float alpha(long now, boolean animate) {
        if (!animate || now - began >= MILLIS) return target;
        return from + (target - from) * CardCurve.FAST_OUT_SLOW_IN.at(
                Math.max(0, now - began) / (float) MILLIS);
    }

    boolean moving(long now, boolean animate) {
        return animate && from != target && now - began < MILLIS;
    }
}
