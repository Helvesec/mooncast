package tv.mooncast.receiver.card;

import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import tv.mooncast.receiver.music.MusicBubbleGlassRecipe;
import tv.mooncast.receiver.music.MusicGlassRecipe;

/** Smoked or blurred glass in one translucent window; Android supplies the app behind it. */
public final class MusicCardGlassDrawable extends Drawable {
    private final Resources resources;
    private final AndroidMusicPen pen;
    private MusicScreenDrawing.Box box;
    private int alpha = 255;
    private float scale = 1;
    private boolean blurred;
    private boolean showcase;

    public MusicCardGlassDrawable(Resources resources) {
        this.resources = resources;
        pen = new AndroidMusicPen(resources);
    }

    /** The radius at the content's own size, before its window applies a scale. */
    public float corner() {
        return MusicBubbleGlassRecipe.CORNER_DP * resources.getDisplayMetrics().density;
    }

    @Override public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        if (alpha == 0 || bounds.isEmpty()) return;
        pen.bind(canvas);
        if (box == null || box.left() != bounds.left || box.top() != bounds.top
                || box.right() != bounds.right || box.bottom() != bounds.bottom) {
            box = new MusicScreenDrawing.Box(bounds.left, bounds.top, bounds.right, bounds.bottom);
        }
        if (alpha != 255) pen.pushAlpha(alpha / 255f);
        if (showcase) {
            ShowcaseGlass.draw(pen, box, corner() * scale,
                    resources.getDisplayMetrics().density * scale, blurred);
        } else {
            drawGlass(pen, box, corner() * scale,
                    MusicGlassRecipe.RIM_DP * resources.getDisplayMetrics().density * scale, blurred);
        }
        if (alpha != 255) pen.popAlpha();
        pen.unbind();
    }

    /** The same layered surface is drawn by the Android window and the rendering bench. */
    public static void drawGlass(MusicScreenDrawing.Pen pen, MusicScreenDrawing.Box box,
            float corner, float rim) {
        drawGlass(pen, box, corner, rim, false);
    }

    public static void drawGlass(MusicScreenDrawing.Pen pen, MusicScreenDrawing.Box box,
            float corner, float rim, boolean blurred) {
        pen.gradient(box, blurred ? MusicBubbleGlassRecipe.BLURRED_TOP
                : MusicBubbleGlassRecipe.TINT_TOP, blurred ? MusicBubbleGlassRecipe.BLURRED_BOTTOM
                : MusicBubbleGlassRecipe.TINT_BOTTOM, corner);
        pen.radial(box, MusicBubbleGlassRecipe.LEFT_LIGHT, box.left(),
                box.top() + box.height() * .5f, box.width() / 3, corner);
        pen.radial(box, MusicBubbleGlassRecipe.RIGHT_LIGHT, box.right(),
                box.top() + box.height() * .3f, box.width() * 160 / 810, corner);
        pen.sheen(box, corner, MusicBubbleGlassRecipe.SHEEN_TOP);
        float unit = box.width() / 810;
        MusicGlassDepth.draw(pen, box, corner, 50 * unit, 20 * unit,
                MusicBubbleGlassRecipe.GLOW_TOP, MusicBubbleGlassRecipe.GLOW_BOTTOM);
        pen.strokeInset(box, rim / 2, MusicBubbleGlassRecipe.RIM_TOP,
                MusicBubbleGlassRecipe.RIM_BOTTOM, corner, rim);
    }

    /** A live capability change redraws this background; it never creates another window. */
    public void blurred(boolean blurred) {
        if (this.blurred == blurred) return;
        this.blurred = blurred;
        invalidateSelf();
    }

    /** The card and bubble use the same window and compositor blur. */
    void showcase(boolean showcase) {
        if (this.showcase == showcase) return;
        this.showcase = showcase;
        invalidateSelf();
    }

    /** CardWindow uses thousandths for a custom glass's scale, like its content and shadow. */
    @Override protected boolean onLevelChange(int level) {
        scale = Math.max(1, level) / 1000f;
        invalidateSelf();
        return true;
    }

    @Override public void getOutline(Outline outline) {
        outline.setRoundRect(getBounds(), corner() * scale);
    }

    @Override public void setAlpha(int alpha) {
        this.alpha = alpha;
        invalidateSelf();
    }

    @Override public int getAlpha() { return alpha; }

    @Override public void setColorFilter(ColorFilter filter) { }

    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
