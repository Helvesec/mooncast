package tv.mooncast.receiver;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.content.res.Resources;
import android.util.Property;
import android.view.View;
import android.view.animation.PathInterpolator;

/**
 * How the glass of the side panel comes and goes, as the panel of the reference player does
 * ({@code values/hud_panel.xml}): it comes in fading and sliding from a tenth of its width to
 * the right, and goes fading and sliding a tenth of its width to the left, then is gone. It
 * stands at the right in every language, and so moves the same way in every language. A page
 * changed, a look chosen or rows refreshed do not move it; without animators it is there or
 * gone at once.
 */
final class HudPanelMotion {
    /** The standard curve of the reference player: fast out, slow in. */
    private static final TimeInterpolator CURVE = new PathInterpolator(0.4f, 0, 0.2f, 1);

    private final View glass;
    private final Resources resources;
    private AnimatorSet running;
    private boolean leaving;

    HudPanelMotion(View glass) {
        this.glass = glass;
        resources = glass.getResources();
    }

    /** Whether the glass is not up, or going: shown now, it comes in anew. */
    boolean away() { return glass.getVisibility() != View.VISIBLE || leaving; }

    /** Brings the glass in, from where it is if it was going. */
    void come() {
        cancel();
        glass.setVisibility(View.VISIBLE);
        if (!ValueAnimator.areAnimatorsEnabled()) {
            rest();
            return;
        }
        glass.setAlpha(0);
        glass.setTranslationX(shift());
        play(move(View.ALPHA, 1, R.integer.hud_panel_in_fade_millis),
                move(View.TRANSLATION_X, 0, R.integer.hud_panel_in_slide_millis), false);
    }

    /** Takes the glass away; it is gone once it has faded. */
    void go() {
        cancel();
        if (!ValueAnimator.areAnimatorsEnabled()) {
            gone();
            return;
        }
        leaving = true;
        play(move(View.ALPHA, 0, R.integer.hud_panel_out_fade_millis),
                move(View.TRANSLATION_X, -shift(), R.integer.hud_panel_out_slide_millis), true);
    }

    /** A tenth of the width of the glass, or of the width it takes before it is laid out. */
    private float shift() {
        int width = glass.getWidth() > 0 ? glass.getWidth()
                : resources.getDimensionPixelSize(R.dimen.hud_panel_width);
        return width / 10f;
    }

    private ObjectAnimator move(Property<View, Float> property, float to, int millis) {
        ObjectAnimator move = ObjectAnimator.ofFloat(glass, property, to);
        move.setDuration(resources.getInteger(millis));
        move.setInterpolator(CURVE);
        return move;
    }

    private void play(Animator fade, Animator slide, boolean thenGone) {
        AnimatorSet set = new AnimatorSet();
        set.playTogether(fade, slide);
        set.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator ended) {
                if (running != set) return;
                running = null;
                if (thenGone) gone();
            }
        });
        running = set;
        set.start();
    }

    private void cancel() {
        AnimatorSet old = running;
        running = null;
        leaving = false;
        if (old != null) old.cancel();
    }

    private void gone() {
        leaving = false;
        glass.setVisibility(View.GONE);
        rest();
    }

    private void rest() {
        glass.setAlpha(1);
        glass.setTranslationX(0);
    }
}
