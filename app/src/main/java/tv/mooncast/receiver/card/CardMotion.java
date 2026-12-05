package tv.mooncast.receiver.card;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.res.Resources;
import android.view.View;
import android.view.animation.LinearInterpolator;
import tv.mooncast.receiver.R;

/**
 * How a card comes and goes, as the design moves it: it comes in over
 * 180 ms, from nothing to whole, rising 4.3 dp into its place, on
 * {@link CardCurve#EASE_OUT}; it goes over 180 ms, from whole to nothing, sinking 3.4 dp,
 * on {@link CardCurve#EASE_IN}. A wait shows nothing for 500 ms, then fades in
 * over 200 ms on {@link CardCurve#EASE}, so that a short one never blinks.
 *
 * <p>Each move is an animator of Android that runs linearly in time and asks the curve
 * where each frame is. Android stretches its times by the animator duration scale of its
 * settings, and when animations are off it puts the view at once where the move ends: the
 * cards then appear and go without moving, as the design does under
 * prefers-reduced-motion. Nothing here reads that setting: the animators of Android
 * honour it themselves.
 */
public final class CardMotion {
    /** Halvings that find where a move stands, to well under a part in a million. */
    private static final int FRACTION_STEPS = 30;

    /**
     * The three moves, each with its times and its distance, resources of the app, its
     * curve, and what a frame of it is: how whole the view is, and how far below its place
     * it stands, as a share of the distance (the y of Android grows downwards).
     */
    public enum Move {
        /** "from{opacity:0;transform:translateY(.45cqw)}": rising from below. */
        ENTER(R.integer.card_enter_millis, NONE, R.dimen.card_enter_rise, CardCurve.EASE_OUT) {
            @Override public float alpha(float fraction) {
                return curve.at(fraction);
            }

            @Override public float below(float fraction) {
                return 1 - curve.at(fraction);
            }
        },
        /** "to{opacity:0;transform:translateY(.35cqw)}": sinking below. */
        LEAVE(R.integer.card_leave_millis, NONE, R.dimen.card_leave_fall, CardCurve.EASE_IN) {
            @Override public float alpha(float fraction) {
                return 1 - curve.at(fraction);
            }

            @Override public float below(float fraction) {
                return curve.at(fraction);
            }
        },
        /** The code fades all the way out, slowing before its window is removed. */
        SOFT_LEAVE(R.integer.card_leave_millis, NONE, R.dimen.card_leave_fall,
                CardCurve.FAST_OUT_SLOW_IN) {
            @Override public float alpha(float fraction) { return 1 - curve.at(fraction); }
            @Override public float below(float fraction) { return curve.at(fraction); }
        },
        /** "indicator-in 200ms 500ms ease": nothing for a while, then a fade, still. */
        WAIT(R.integer.card_wait_fade_millis, R.integer.card_wait_delay_millis, NONE,
                CardCurve.EASE) {
            @Override public float alpha(float fraction) {
                return curve.at(fraction);
            }

            @Override public float below(float fraction) {
                return 0;
            }
        };

        /** How long the move takes, a resource of the app. */
        public final int millis;
        /** How long it waits before it starts, a resource of the app, or {@link #NONE}. */
        public final int delay;
        /** How far it moves the view, a resource of the app, or {@link #NONE}. */
        public final int distance;
        final CardCurve curve;

        Move(int millis, int delay, int distance, CardCurve curve) {
            this.millis = millis;
            this.delay = delay;
            this.distance = distance;
            this.curve = curve;
        }

        /** How whole the view is, {@code fraction} of the time of the move gone. */
        public abstract float alpha(float fraction);

        /** How far below its place the view is then, as a share of the distance. */
        public abstract float below(float fraction);

        /**
         * How much of the time of the move is gone when it has made what it moves
         * {@code alpha} whole: where a move that takes over from another starts, so that a
         * card called back as it goes comes in again from where it is, and does not jump.
         */
        public float fractionAt(float alpha) {
            float wanted = Math.max(0, Math.min(1, alpha));
            boolean rising = alpha(1) > alpha(0);
            float low = 0;
            float high = 1;
            for (int i = 0; i < FRACTION_STEPS; i++) {
                float middle = (low + high) / 2;
                float at = alpha(middle);
                if (rising ? at < wanted : at > wanted) low = middle;
                else high = middle;
            }
            return low;
        }
    }

    /**
     * What a move moves, told each frame how whole it is and how far under its place it
     * stands, in pixels: a view, or the window of a card ({@link CardWindow}).
     */
    public interface Moved {
        void frame(float alpha, float below);
    }

    /** No resource: a move that does not wait, or does not move its view. */
    public static final int NONE = 0;

    private final Resources resources;

    public CardMotion(Resources resources) {
        this.resources = resources;
    }

    /** Brings {@code card} in. It starts at once from nothing, a little below its place. */
    public Animator enter(View card) {
        return enter(on(card, true), 0);
    }

    /**
     * Brings in what {@code moved} moves, from {@code from} whole: from nothing for a card
     * that was not there, from where it is for one called back as it went.
     */
    public Animator enter(Moved moved, float from) {
        return run(moved, Move.ENTER, Move.ENTER.fractionAt(from), null);
    }

    /**
     * Takes {@code card} away, then runs {@code gone} unless the move was cancelled: whoever
     * cancels it has something else in mind for the card.
     */
    public Animator leave(View card, Runnable gone) {
        return leave(on(card, true), 1, gone);
    }

    /**
     * Takes away what {@code moved} moves, from {@code from} whole, then runs {@code gone}
     * unless the move was cancelled.
     */
    public Animator leave(Moved moved, float from, Runnable gone) {
        return run(moved, Move.LEAVE, Move.LEAVE.fractionAt(from), gone);
    }

    /** A code slows near zero instead of leaving a visible final step before removal. */
    public Animator leaveSoftly(Moved moved, float from, Runnable gone) {
        return run(moved, Move.SOFT_LEAVE, Move.SOFT_LEAVE.fractionAt(from), gone);
    }

    /** Shows {@code wait} after the delay of a wait, fading it in. */
    public Animator appearAfterWait(View wait) {
        return run(on(wait, false), Move.WAIT, 0, null);
    }

    /**
     * How long a move of {@code millis} still takes once {@code fraction} of its time is
     * gone.
     */
    public static long remaining(long millis, float fraction) {
        return Math.round(millis * (1 - fraction));
    }

    /** A view moved: faded, and lowered when the move has a distance. */
    private static Moved on(View view, boolean lowered) {
        return (alpha, below) -> {
            view.setAlpha(alpha);
            if (lowered) view.setTranslationY(below);
        };
    }

    private Animator run(Moved moved, Move move, float start, Runnable then) {
        float distance = move.distance == NONE ? 0 : resources.getDimension(move.distance);
        frame(moved, move, distance, start);
        ValueAnimator animator = ValueAnimator.ofFloat(start, 1);
        animator.setDuration(remaining(resources.getInteger(move.millis), start));
        animator.setStartDelay(move.delay == NONE ? 0 : resources.getInteger(move.delay));
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(
                each -> frame(moved, move, distance, (float) each.getAnimatedValue()));
        if (then != null) {
            animator.addListener(new AnimatorListenerAdapter() {
                private boolean cancelled;

                @Override public void onAnimationCancel(Animator cancelledOne) {
                    cancelled = true;
                }

                @Override public void onAnimationEnd(Animator ended) {
                    if (!cancelled) then.run();
                }
            });
        }
        animator.start();
        return animator;
    }

    private static void frame(Moved moved, Move move, float distance, float fraction) {
        moved.frame(move.alpha(fraction), distance * move.below(fraction));
    }
}
