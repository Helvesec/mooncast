package tv.mooncast.receiver;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.view.View;
import java.util.function.IntSupplier;
import tv.mooncast.receiver.card.CardCurve;

/**
 * The bottom controls travel together; the title and veil only fade. The full and the
 * minimal HUD lay the same veil ({@link #shareVeil}).
 */
final class HudMotion {
    private final View controls;
    private final View veil;
    private final View moving;
    private final IntSupplier height;
    private float below;
    private ValueAnimator running;
    private boolean shown;
    private Runnable moved;
    private HudMotion leader, follower;
    /** The other HUD that lays the same veil, or null. */
    private HudMotion besideOnVeil;

    HudMotion(View controls, View veil, View moving, IntSupplier height) {
        this.controls = controls;
        this.veil = veil;
        this.moving = moving;
        this.height = height;
        // Keep the full band measured while minimal: a relay must not move its button.
        visible(View.INVISIBLE);
    }

    /** Both HUDs use the measured full band, including larger type and track choices. */
    float distance() {
        return distance(height.getAsInt(),
                controls.getResources().getDimension(R.dimen.hud_fit_captions_bottom),
                controls.getResources().getDimension(R.dimen.hud_motion_caption_gap));
    }

    static float distance(int height, float least, float gap) {
        return Math.max(least, height + gap);
    }

    static float captionBottom(int bandHeight, int topPadding, float gap) {
        return Math.max(0, bandHeight - topPadding) + gap;
    }

    static int captionBoundary(float atRest, float travel, float room) {
        return Math.max(0, Math.round(atRest - travel * (1 - room)));
    }

    /**
     * The full and the minimal HUD lay the same veil, as opaque as their controls together
     * and never more than whole: it fades in and out with either alone, and stays still
     * through a relay, whose two fades add up to one, without darkening twice.
     */
    static void shareVeil(HudMotion full, HudMotion minimal) {
        full.besideOnVeil = minimal;
        minimal.besideOnVeil = full;
    }

    float offset() { return moving.getTranslationY(); }

    boolean drawn() { return controls.getVisibility() == View.VISIBLE; }

    /**
     * Both copies share the current height when one HUD takes over from the other,
     * with one position clock even when the relay reverses while both copies fade.
     */
    static void showTogether(HudMotion full, HudMotion minimal, boolean showFull,
            boolean showMinimal) {
        boolean relay = showFull && minimal.drawn() || showMinimal && full.drawn()
                || !showFull && !showMinimal && full.drawn() && minimal.drawn();
        float shared = showFull ? minimal.offset() : full.offset();
        full.leader = full.follower = minimal.leader = minimal.follower = null;
        if (!relay) {
            minimal.show(showMinimal);
            full.show(showFull);
            return;
        }
        HudMotion leading = showMinimal ? minimal : full;
        HudMotion following = showMinimal ? full : minimal;
        leading.follower = following;
        following.leader = leading;
        boolean leaving = !showFull && !showMinimal;
        following.show(showMinimal ? showFull : showMinimal, shared, leaving);
        leading.show(showMinimal ? showMinimal : showFull, shared, leaving);
    }

    /** The caption boundary follows this same frame, even during a reversed departure. */
    float room() {
        return controls.getVisibility() == View.VISIBLE ? Math.max(0, 1 - below) : 0;
    }

    void frames(Runnable listener) { moved = listener; }

    void show(boolean up) { show(up, Float.NaN); }

    private void show(boolean up, float sharedHeight) { show(up, sharedHeight, false); }

    private void show(boolean up, float sharedHeight, boolean leavingTogether) {
        if (shown == up && Float.isNaN(sharedHeight)) return;
        shown = up;
        cancel();
        boolean relay = !Float.isNaN(sharedHeight);
        boolean entering = up || relay && !leavingTogether;
        float fromBelow = relay ? sharedHeight / distance() : below;
        if (up && controls.getVisibility() != View.VISIBLE) {
            fromBelow = relay ? fromBelow : 1;
            frame(0, fromBelow);
            visible(View.VISIBLE);
        }
        float targetAlpha = up ? 1 : 0;
        float targetY = entering ? 0 : 1;
        if (!ValueAnimator.areAnimatorsEnabled()) {
            frame(targetAlpha, targetY);
            if (!up) visible(View.INVISIBLE);
            return;
        }
        float fromAlpha = controls.getAlpha();
        float fromY = fromBelow;
        ValueAnimator animation = ValueAnimator.ofFloat(0, 1);
        running = animation;
        animation.setDuration(controls.getResources().getInteger(entering
                ? R.integer.hud_enter_millis : R.integer.hud_leave_millis));
        animation.setInterpolator(entering ? CardCurve.EASE_OUT::at : CardCurve.EASE_IN::at);
        animation.addUpdateListener(each -> {
            float fraction = (float) each.getAnimatedValue();
            frame(fromAlpha + (targetAlpha - fromAlpha) * fraction,
                    fromY + (targetY - fromY) * fraction);
        });
        animation.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator ended) {
                if (running != animation) return;
                running = null;
                if (!up) visible(View.INVISIBLE);
            }
        });
        animation.start();
    }

    /** Retiring a video removes its controls immediately and cancels a pending departure. */
    void clear() {
        shown = false;
        leader = follower = null;
        cancel();
        frame(0, 0);
        visible(View.INVISIBLE);
    }

    private void cancel() {
        ValueAnimator old = running;
        running = null;
        if (old != null) old.cancel();
    }

    private void frame(float alpha, float below) {
        controls.setAlpha(alpha);
        position(leader == null ? below : leader.below);
        if (follower != null) follower.position(this.below);
        if (veil != null) veil.setAlpha(veilAlpha());
        if (moved != null) moved.run();
    }

    private void position(float below) {
        this.below = below;
        moving.setTranslationY(below * distance());
    }

    private void visible(int visibility) {
        controls.setVisibility(visibility);
        if (veil != null) veil.setVisibility(drawn() || besideDrawn()
                ? View.VISIBLE : View.INVISIBLE);
        if (moved != null) moved.run();
    }

    private float veilAlpha() {
        float alpha = drawn() ? controls.getAlpha() : 0;
        if (besideDrawn()) alpha += besideOnVeil.controls.getAlpha();
        return Math.min(1, alpha);
    }

    private boolean besideDrawn() { return besideOnVeil != null && besideOnVeil.drawn(); }
}
