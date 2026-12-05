package tv.mooncast.receiver.card;

/** Commands fade before the words approach their panel, and return after the words leave it. */
final class MusicControlsVisibility {
    static final long QUIET_MS = 10_000;
    static final long LEAVE_MS = 1_100;
    static final long RETURN_MS = 400;
    private long deadline;
    private long began;
    private float fromAlpha = 1;
    private float fromRest;
    private boolean showing = true;
    private boolean absent;
    private long hiddenAt;
    private float hiddenAlpha, hiddenRest;
    private boolean firstFrame;

    MusicControlsVisibility(long now) { deadline = now + QUIET_MS; }

    /** Returns whether navigation should only reveal the commands for this press. */
    boolean remote(long now, boolean animate) {
        advance(now, animate);
        boolean hidden = opacity(now, animate) < .5f;
        if (!showing || firstFrame) {
            float alpha = opacity(now, animate);
            float rest = position(now, animate);
            fromAlpha = alpha;
            fromRest = rest;
            showing = true;
            began = now;
            firstFrame = false;
        }
        deadline = now + QUIET_MS;
        return hidden;
    }

    /** Keep the last live layout while Android owns its task snapshot. */
    void hidden(long now, boolean animate) {
        if (absent) return;
        hiddenAlpha = alpha(now, animate);
        hiddenRest = rest(now, animate);
        hiddenAt = now;
        absent = true;
    }

    /** The first live image matches the snapshot; its usual recall starts after that draw. */
    void returned(long now) {
        if (!absent) return;
        absent = false;
        if (now - hiddenAt > QUIET_MS) restore(now, hiddenAlpha, hiddenRest);
    }

    void restore(long now, float alpha, float rest) {
        fromAlpha = alpha;
        fromRest = rest;
        showing = true;
        began = now;
        deadline = now + QUIET_MS;
        firstFrame = true;
    }

    boolean drawn(long now) {
        if (!firstFrame || absent) return false;
        firstFrame = false;
        began = now;
        deadline = now + QUIET_MS;
        return true;
    }

    float alpha(long now, boolean animate) {
        advance(now, animate);
        return opacity(now, animate);
    }

    /** Zero keeps the group above the panel; one puts it at its quiet, centred position. */
    float rest(long now, boolean animate) {
        advance(now, animate);
        return position(now, animate);
    }

    boolean moving(long now, boolean animate) {
        advance(now, animate);
        return !absent && animate
                && (firstFrame || now - began < opacityDuration() + positionDuration());
    }

    long untilQuiet(long now) { return Math.max(0, deadline - now); }

    private void advance(long now, boolean animate) {
        if (absent || firstFrame || !showing || now < deadline) return;
        float alpha = opacity(deadline, animate);
        float rest = position(deadline, animate);
        fromAlpha = alpha;
        fromRest = rest;
        showing = false;
        began = deadline;
    }

    private float opacity(long now, boolean animate) {
        if (absent) return hiddenAlpha;
        if (firstFrame && animate) return fromAlpha;
        if (!animate) return showing ? 1 : 0;
        long delay = showing ? positionDuration() : 0;
        return blend(fromAlpha, showing ? 1 : 0, now - began - delay, opacityDuration());
    }

    private float position(long now, boolean animate) {
        if (absent) return hiddenRest;
        if (firstFrame && animate) return fromRest;
        if (!animate) return showing ? 0 : 1;
        long delay = showing ? 0 : opacityDuration();
        return blend(fromRest, showing ? 0 : 1, now - began - delay, positionDuration());
    }

    private long opacityDuration() {
        return fromAlpha == (showing ? 1 : 0) ? 0 : showing ? RETURN_MS : LEAVE_MS;
    }

    private long positionDuration() {
        return fromRest == (showing ? 0 : 1) ? 0 : showing ? RETURN_MS : LEAVE_MS;
    }

    private static float blend(float from, float to, long elapsed, long duration) {
        if (elapsed < 0) return from;
        if (duration == 0) return to;
        float fraction = Math.max(0, elapsed) / (float) duration;
        return from + (to - from) * CardCurve.FAST_OUT_SLOW_IN.at(fraction);
    }
}
