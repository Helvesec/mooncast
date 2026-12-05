package tv.mooncast.receiver;

import android.animation.Animator;
import android.view.View;
import tv.mooncast.receiver.card.CardMotion;
import tv.mooncast.receiver.card.CardWindow;

/**
 * Replaces the receiver's words only after their transparent frame has been committed.
 * Android may resize a window before submitting its new content; retaining opaque old
 * pixels through that resize would crop the last line. The glass then changes height
 * smoothly while the words stay transparent, before their new layout enters.
 */
final class HomeContentChange {
    interface Surface {
        boolean shown();
        void stop();
        void alpha(float value);
        void fadeOut(Runnable done);
        void fadeIn();
        void afterDraw(Runnable done);
        void resize(Runnable change, Runnable done);
    }

    private final Surface surface;
    private Runnable pending;
    private int generation;
    private boolean replacing;
    private boolean covered;

    HomeContentChange(View view, CardWindow window) { this(new AndroidSurface(view, window)); }
    HomeContentChange(Surface surface) { this.surface = surface; }

    void replace(Runnable change, boolean fade) {
        pending = change;
        if (covered) return;
        if (!fade || !surface.shown()) {
            finish();
            return;
        }
        if (replacing) return; // Keep only the newest message while the old one leaves.
        replacing = true;
        int token = ++generation;
        surface.stop();
        surface.fadeOut(() -> {
            if (token != generation) return;
            surface.alpha(0);
            surface.afterDraw(() -> apply(token));
        });
    }

    private void apply(int token) {
        if (token != generation) return;
        Runnable change = pending;
        pending = null;
        surface.resize(change, () -> surface.afterDraw(() -> {
            if (token != generation) return;
            if (pending != null) apply(token);
            else {
                replacing = false;
                surface.fadeIn();
            }
        }));
    }

    /** Keep the outgoing words while another card covers this one. */
    void cover() {
        covered = true;
        ++generation;
        replacing = false;
        surface.stop();
    }

    /** Paint the newest state while the window is still transparent on its return. */
    void uncover() {
        covered = false;
        finish();
    }

    /** A hidden card still receives its latest words, without leaving a callback behind. */
    void finish() {
        ++generation;
        replacing = false;
        surface.stop();
        Runnable change = pending;
        pending = null;
        if (change != null) change.run();
        surface.alpha(1);
    }

    void close() {
        ++generation;
        replacing = false;
        pending = null;
        surface.stop();
    }

    static final class AndroidSurface implements Surface {
        private final View view;
        private final CardMotion motion;
        private final CardWindow window;
        private Animator moving;

        AndroidSurface(View view, CardWindow window) {
            this.view = view;
            this.window = window;
            motion = new CardMotion(view.getResources());
        }

        @Override public boolean shown() { return view.isShown(); }
        @Override public void alpha(float value) { view.setAlpha(value); }
        @Override public void stop() {
            window.stopResizing();
            Animator old = moving;
            moving = null;
            if (old != null) old.cancel();
        }
        @Override public void fadeOut(Runnable done) {
            moving = motion.leave((alpha, below) -> view.setAlpha(alpha), view.getAlpha(), done);
        }
        @Override public void fadeIn() {
            moving = motion.enter((alpha, below) -> view.setAlpha(alpha), view.getAlpha());
        }
        @Override public void afterDraw(Runnable done) {
            view.getViewTreeObserver().registerFrameCommitCallback(() -> view.post(done));
            view.invalidate();
        }
        @Override public void resize(Runnable change, Runnable done) {
            window.resizeContent(change, done);
        }
    }
}
