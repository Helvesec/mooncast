package tv.mooncast.receiver.card;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;
import java.util.function.IntConsumer;

/**
 * What holds the card in its window: it gives it the width of the glass at its own size
 * and no more height than the screen leaves it, and draws it {@code scale} times larger
 * from its top left corner.
 */
final class CardHolder extends FrameLayout implements CardSizeChange.Surface {
    float scale;
    private int pinned = -1;
    private int pinnedWidth = -1;
    boolean held;
    CardSizeChange.Frame resized;
    int wantedWidth;
    /** How high the window may be, in pixels; 0 for as high as Android lets it. */
    int tallest;
    /** Told each time the window of the card shows or hides. */
    IntConsumer seen;

    CardHolder(Context context, float scale) {
        super(context);
        this.scale = scale;
        setClipChildren(false);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int given = MeasureSpec.getMode(heightSpec) == MeasureSpec.UNSPECIFIED ? 0
                : MeasureSpec.getSize(heightSpec);
        int most = CardFit.heightAtMost(tallest, pinned < 0 ? given : 0, scale);
        View card = getChildAt(0);
        card.measure(MeasureSpec.makeMeasureSpec(CardFit.ownWidth(width, scale),
                        MeasureSpec.EXACTLY),
                most == 0 ? MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                        : MeasureSpec.makeMeasureSpec(most, MeasureSpec.AT_MOST));
        int natural = Math.round(card.getMeasuredHeight() * scale);
        setMeasuredDimension(pinnedWidth < 0 ? width : pinnedWidth,
                pinned < 0 ? natural : pinned);
    }

    /** Measure the returning content before its window begins to enter. */
    int prepare(int width, int most) {
        tallest = most;
        measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        return getMeasuredHeight();
    }

    @Override public int width() { return pinnedWidth < 0 ? getWidth() : pinnedWidth; }
    @Override public int height() { return pinned < 0 ? getHeight() : pinned; }
    @Override public int desiredWidth() { return wantedWidth > 0 ? wantedWidth : getWidth(); }
    boolean pinned() { return pinned >= 0; }

    /** Keep the departing glass unchanged while its host switches inset or content layout. */
    void hold() {
        int width = width(), height = height();
        if (width <= 0 || height <= 0) return;
        held = true;
        pin(width, height);
    }

    @Override public void pin(int width, int height) {
        if (pinned == height && pinnedWidth == width) return;
        pinned = height;
        pinnedWidth = width;
        if (resized != null) resized.size(width, height);
        requestLayout();
    }

    @Override public int desiredHeight() {
        measure(MeasureSpec.makeMeasureSpec(wantedWidth > 0 ? wantedWidth : getWidth(),
                        MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        return Math.round(getChildAt(0).getMeasuredHeight() * scale);
    }

    @Override public void release() {
        held = false;
        if (!pinned()) return;
        pinned = pinnedWidth = -1;
        if (resized != null) resized.size(desiredWidth(), LayoutParams.WRAP_CONTENT);
        requestLayout();
    }

    @Override public void afterDraw(Runnable ready) {
        getViewTreeObserver().registerFrameCommitCallback(() -> post(ready));
        invalidate();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (seen != null) seen.accept(visibility);
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right,
            int bottom) {
        View card = getChildAt(0);
        card.layout(0, 0, card.getMeasuredWidth(), card.getMeasuredHeight());
        card.setPivotX(0);
        card.setPivotY(0);
        card.setScaleX(scale);
        card.setScaleY(scale);
    }
}
