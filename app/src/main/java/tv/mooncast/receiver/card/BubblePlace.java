package tv.mooncast.receiver.card;

import android.animation.Animator;
import android.animation.ValueAnimator;
import android.view.animation.LinearInterpolator;

/** Moves the two overlay windows together without changing their measured glass size. */
final class BubblePlace {
    static final long MILLIS = CardSizeChange.MILLIS;
    interface Frame { void at(int left, int top); }
    interface Motion {
        void run(int fromX, int fromY, int toX, int toY, Frame frame);
        void cancel();
    }

    private final Motion motion;
    private final Frame frame;
    private BubbleRegion region;
    private boolean initialized, closed, selected, passesTouch;
    private int x, y, targetX, targetY, generation;
    private int offsetX, offsetY;

    BubblePlace(Motion motion, Frame frame) {
        this.motion = motion;
        this.frame = frame;
    }

    void region(BubbleRegion region) { this.region = region; }

    boolean passesTouch() { return passesTouch; }

    void place(int screenWidth, int screenHeight, int width, int height,
            int defaultX, int defaultY, boolean animate) {
        if (closed) return;
        int nextX = defaultX, nextY = screenHeight - defaultY - height;
        boolean fits = region != null && region.fits(screenWidth, screenHeight, width, height);
        if (fits) {
            nextX = region.leftAt(screenWidth);
            nextY = region.topAt(screenHeight);
            if (region.shape == BubbleRegion.Shape.CARD) animate = false;
        }
        // A default corner remains anchored to the bottom during a content resize. Adjust
        // the current path rather than restarting its move on every measurement frame.
        if (initialized && !selected && !fits) {
            int dx = nextX - targetX, dy = nextY - targetY;
            targetX = nextX;
            targetY = nextY;
            offsetX += dx;
            offsetY += dy;
            draw(x + dx, y + dy);
            return;
        }
        if (initialized && targetX == nextX && targetY == nextY
                && (animate || x == nextX && y == nextY)) {
            selected = fits;
            draw(x, y); // Its measured height may have changed; submit it with this top.
            return;
        }
        int token = ++generation;
        motion.cancel();
        offsetX = offsetY = 0;
        selected = fits;
        targetX = nextX;
        targetY = nextY;
        if (!initialized || !animate) {
            initialized = true;
            draw(nextX, nextY);
            return;
        }
        motion.run(x, y, nextX, nextY, (left, top) -> {
            if (token == generation && !closed) draw(left + offsetX, top + offsetY);
        });
    }

    private void draw(int left, int top) {
        x = left;
        y = top;
        // Keep the window passive on its way back until it is in the receiver's own corner.
        passesTouch = selected || (passesTouch && (x != targetX || y != targetY));
        frame.at(left, top);
    }

    void close() {
        closed = true;
        ++generation;
        motion.cancel();
    }

    static int at(int from, int to, float fraction) {
        return from + Math.round((to - from) * CardCurve.EASE_OUT.at(fraction));
    }

    /** ValueAnimator honours the system duration scale, including disabled animations. */
    static final class AndroidMotion implements Motion {
        private Animator moving;

        @Override public void run(int fromX, int fromY, int toX, int toY, Frame frame) {
            ValueAnimator animator = ValueAnimator.ofFloat(0, 1);
            moving = animator;
            animator.setDuration(MILLIS);
            animator.setInterpolator(new LinearInterpolator());
            animator.addUpdateListener(each -> {
                float fraction = (float) each.getAnimatedValue();
                frame.at(at(fromX, toX, fraction), at(fromY, toY, fraction));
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
