package tv.mooncast.receiver.card;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.view.animation.LinearInterpolator;

/** Keeps the old glass bounds while measuring new, transparent words, then resizes smoothly. */
final class CardSizeChange {
    static final long MILLIS = 250;

    interface Surface {
        int width();
        int height();
        void pin(int width, int height);
        int desiredWidth();
        int desiredHeight();
        void release();
        void afterDraw(Runnable ready);
    }

    interface Frame { void size(int width, int height); }

    interface Motion {
        void run(int fromWidth, int fromHeight, int toWidth, int toHeight,
                Frame frame, Runnable done);
        void cancel();
    }

    private final Surface surface;
    private final Motion motion;
    private int generation;

    CardSizeChange(Surface surface, Motion motion) {
        this.surface = surface;
        this.motion = motion;
    }

    void replace(Runnable change, Runnable ready) {
        cancel(false);
        int token = generation;
        int fromWidth = surface.width();
        int from = surface.height();
        if (fromWidth <= 0 || from <= 0) {
            change.run();
            surface.release();
            ready.run();
            return;
        }
        surface.pin(fromWidth, from);
        change.run();
        int toWidth = surface.desiredWidth();
        int to = surface.desiredHeight();
        motion.run(fromWidth, from, toWidth, to, (width, height) -> {
            if (token == generation) surface.pin(width, height);
        }, () -> surface.afterDraw(() -> {
            if (token != generation) return;
            surface.release();
            ready.run();
        }));
    }

    void cancel(boolean release) {
        ++generation;
        motion.cancel();
        if (release) surface.release();
    }

    static int sizeAt(int from, int to, float fraction) {
        return from + Math.round((to - from) * CardCurve.EASE_OUT.at(fraction));
    }

    /** Android supplies both its frame cadence and its system animation-duration setting. */
    static final class AndroidMotion implements Motion {
        private Animator moving;

        @Override public void run(int fromWidth, int from, int toWidth, int to,
                Frame frame, Runnable done) {
            ValueAnimator animator = ValueAnimator.ofFloat(0, 1);
            moving = animator;
            animator.setDuration(from == to && fromWidth == toWidth ? 0 : MILLIS);
            animator.setInterpolator(new LinearInterpolator());
            animator.addUpdateListener(each ->
                    frame.size(sizeAt(fromWidth, toWidth, (float) each.getAnimatedValue()),
                            sizeAt(from, to, (float) each.getAnimatedValue())));
            animator.addListener(new AnimatorListenerAdapter() {
                private boolean cancelled;
                @Override public void onAnimationCancel(Animator ignored) { cancelled = true; }
                @Override public void onAnimationEnd(Animator ended) {
                    if (!cancelled) { moving = null; done.run(); }
                }
            });
            animator.start();
        }

        @Override public void cancel() {
            Animator old = moving;
            moving = null;
            if (old != null) old.cancel();
        }
    }
}
