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
        void show();
    }

    private final Surface surface;
    private Runnable pending;
    private boolean changing;
    private boolean closed;
    private boolean fixed;
    private int generation;

    public BubbleContentChange(View view, CardWindow window) {
        this(new AndroidSurface(view, window));
    }

    BubbleContentChange(Surface surface) { this.surface = surface; }

    @Override public void accept(Runnable paint) {
        if (closed) return;
        if (fixed) { paint.run(); return; }
        pending = paint;
        if (changing) return;
        changing = true;
        int cycle = generation;
        surface.fadeOut(() -> surface.afterDraw(() -> resize(cycle)));
    }

    /** With fixed bounds the latest words can be drawn immediately. */
    public void fixed(boolean fixed) {
        if (this.fixed == fixed || closed) return;
        this.fixed = fixed;
        if (!fixed) return;
        generation++;
        changing = false;
        surface.stop();
        surface.show();
        Runnable paint = pending;
        pending = null;
        if (paint != null) paint.run();
    }

    private void resize(int cycle) {
        if (closed || cycle != generation) return;
        Runnable paint = pending;
        pending = null;
        surface.resize(paint, () -> surface.afterDraw(() -> {
            if (closed || cycle != generation) return;
            if (pending != null) resize(cycle);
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

        @Override public void show() { view.setAlpha(1); }
    }
}
