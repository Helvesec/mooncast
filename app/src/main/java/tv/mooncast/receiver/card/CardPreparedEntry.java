package tv.mooncast.receiver.card;

import android.view.View;
import android.view.ViewTreeObserver;

/** Waits for the host scene's latest layout before measuring a card that is still invisible. */
final class CardPreparedEntry {
    private final View scene;
    private Runnable pending;
    private int generation;
    private final ViewTreeObserver.OnPreDrawListener drawn = () -> {
        Runnable ready = pending;
        cancel();
        if (ready != null) ready.run();
        return true;
    };

    CardPreparedEntry(View scene) { this.scene = scene; }

    void afterLayout(Runnable ready) {
        cancel();
        pending = ready;
        scene.getViewTreeObserver().addOnPreDrawListener(drawn);
        scene.invalidate();
    }

    int measure(CardHolder holder, int width, int above, int below) {
        int height = scene.getHeight() > 0 ? scene.getHeight()
                : scene.getResources().getDisplayMetrics().heightPixels;
        int measured = holder.prepare(width, CardFit.tallest(height, above, below));
        return CardLayers.middleY(height, measured, above);
    }

    void afterFrame(View root, Runnable ready) {
        int own = generation;
        root.getViewTreeObserver().registerFrameCommitCallback(() -> root.post(() -> {
            if (own == generation) ready.run();
        }));
        root.invalidate();
    }

    void cancel() {
        ++generation;
        if (pending == null) return;
        pending = null;
        scene.getViewTreeObserver().removeOnPreDrawListener(drawn);
    }
}
