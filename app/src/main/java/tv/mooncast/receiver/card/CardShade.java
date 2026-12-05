package tv.mooncast.receiver.card;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Path;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.View;

/**
 * The shadow of a card alone, drawn under the window of its glass ({@link CardLayers}): the
 * glass of the card in a view, its shadow around it, less the rounded box of the card, which
 * its own window draws. It lies in the layout of the screen that holds the card, as large as
 * that screen, or in a window of its own for a card laid over the other apps.
 *
 * <p>It draws nothing until it is told the corners of the glass ({@link #shape}) and where the
 * card is ({@link #setBox}). As the card comes and goes, it fades and moves with it
 * ({@link #setMove}).
 */
public final class CardShade extends View {
    /** The box of the card, in the coordinates of this view. */
    private final Rect box = new Rect();
    private final Path card = new Path();
    private CardGlassDrawable glass;
    private int[] room = new int[4];
    private float corner;
    private float alpha = 1;
    private float below;

    public CardShade(Context context) {
        this(context, null);
    }

    public CardShade(Context context, AttributeSet attributes) {
        super(context, attributes);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /**
     * The shadow of a glass with corners of {@code corner} pixels at its own size, drawn
     * {@code scale} times as large, and {@code gain} times as opaque: more than once when the
     * window that holds it is drawn less than whole ({@link CardLayers#shadeGain}).
     */
    public void shape(float corner, float scale, float gain) {
        this.corner = corner * scale;
        glass = new CardGlassDrawable(getResources(), corner, CardGlass.Form.VIEW, scale);
        Rect margins = glass.margins();
        room = new int[] {margins.left, margins.top, margins.right, margins.bottom};
        if (gain != 1) {
            ColorMatrix darker = new ColorMatrix();
            darker.setScale(1, 1, 1, gain);
            glass.setColorFilter(new ColorMatrixColorFilter(darker));
        }
        place();
    }

    /** The room the shadow takes around the card: left, top, right, bottom, in pixels. */
    public int[] room() {
        return room.clone();
    }

    /** The card is at {@code left}, {@code top}, {@code right}, {@code bottom} in this view. */
    public void setBox(int left, int top, int right, int bottom) {
        if (box.left == left && box.top == top && box.right == right && box.bottom == bottom) {
            return;
        }
        box.set(left, top, right, bottom);
        place();
    }

    /** The shadow is {@code alpha} whole and {@code below} pixels under its place. */
    public void setMove(float alpha, float below) {
        if (this.alpha == alpha && this.below == below) return;
        this.alpha = alpha;
        this.below = below;
        invalidate();
    }

    private void place() {
        if (glass != null) {
            int[] shade = CardLayers.shadeBox(new int[] {box.left, box.top, box.right,
                    box.bottom}, room);
            glass.setBounds(shade[0], shade[1], shade[2], shade[3]);
        }
        card.rewind();
        if (!box.isEmpty()) {
            card.addRoundRect(box.left, box.top, box.right, box.bottom, corner, corner,
                    Path.Direction.CW);
        }
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (glass == null || box.isEmpty() || alpha <= 0) return;
        int saved = canvas.save();
        canvas.translate(0, below);
        Rect bounds = glass.getBounds();
        if (alpha < 1) {
            canvas.saveLayerAlpha(bounds.left, bounds.top, bounds.right, bounds.bottom,
                    Math.round(255 * alpha));
        }
        // The card itself is drawn by the window of its glass: only its shadow is left here.
        canvas.clipOutPath(card);
        glass.draw(canvas);
        canvas.restoreToCount(saved);
    }
}
