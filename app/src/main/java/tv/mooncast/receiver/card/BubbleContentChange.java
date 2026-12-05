package tv.mooncast.receiver.card;

import android.animation.Animator;
import android.view.View;
import java.util.function.Consumer;

/** A row change cannot paint new words outside the bubble's still-small glass. */
public final class BubbleContentChange implements Consumer<Runnable> {
    interface Surface {
        void fadeOut(Runnable done);
        void afterDraw(Runnable done);
        void resize(Runnable paint, Runnable done);
        void fadeIn();
        void stop();
    }

    private final Surface surface;
    private Runnable pending;
    private boolean changing;
    private boolean closed;

    public BubbleContentChange(View view, CardWindow window) {
        this(new AndroidSurface(view, window));
    }

    BubbleContentChange(Surface surface) { this.surface = surface; }

    @Override public void accept(Runnable paint) {
        if (closed) return;
        pending = paint;
        if (changing) return;
        changing = true;
        surface.fadeOut(() -> surface.afterDraw(this::resize));
    }

    private void resize() {
        if (closed) return;
        Runnable paint = pending;
        pending = null;
        surface.resize(paint, () -> surface.afterDraw(() -> {
            if (closed) return;
            if (pending != null) resize();
            else {
                changing = false;
                surface.fadeIn();
            }
        }));
    }

    /** The last frame belongs to the window's departure, not to an unfinished row change. */
    public void close() {
        closed = true;
        pending = null;
        surface.stop();
    }

    private static final class AndroidSurface implements Surface {
        private final View view;
        private final CardWindow window;
        private final CardMotion motion;
        private Animator moving;

        AndroidSurface(View view, CardWindow window) {
            this.view = view;
            this.window = window;
            motion = new CardMotion(view.getResources());
        }

        @Override public void stop() {
            window.stopResizing();
            Animator old = moving;
            moving = null;
            if (old != null) old.cancel();
        }

        @Override public void fadeOut(Runnable done) {
            stop();
            moving = motion.leave((alpha, below) -> view.setAlpha(alpha), view.getAlpha(), done);
        }
        @Override public void afterDraw(Runnable done) {
            view.getViewTreeObserver().registerFrameCommitCallback(() -> view.post(done));
            view.invalidate();
        }
        @Override public void resize(Runnable paint, Runnable done) {
            window.resizeContent(paint, done);
        }
        @Override public void fadeIn() {
            stop();
            moving = motion.enter((alpha, below) -> view.setAlpha(alpha), view.getAlpha());
        }
    }
}
