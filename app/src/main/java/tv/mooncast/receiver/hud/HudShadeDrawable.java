package tv.mooncast.receiver.hud;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * Draws the veil of {@link HudShade} over its bounds: the gradient down the screen, then
 * the one across over it. Its alpha fades the veil as one, as the reference layout fades the layer
 * that holds both: while it is neither 0 nor 255 the two are
 * drawn on a layer of their own, which is then laid down at that alpha.
 */
public final class HudShadeDrawable extends Drawable {
    private final Paint down = new Paint();
    private final Paint across = new Paint();
    private int alpha = 255;

    @Override protected void onBoundsChange(Rect bounds) {
        down.setShader(new LinearGradient(0, bounds.top, 0, bounds.bottom,
                HudShade.downColours(), HudShade.downStops(), Shader.TileMode.CLAMP));
        across.setShader(new LinearGradient(bounds.left, 0, bounds.right, 0,
                HudShade.acrossColours(), HudShade.acrossStops(), Shader.TileMode.CLAMP));
    }

    @Override public void draw(Canvas canvas) {
        if (alpha == 0) return;
        Rect bounds = getBounds();
        int saved = alpha == 255 ? canvas.save() : canvas.saveLayerAlpha(bounds.left,
                bounds.top, bounds.right, bounds.bottom, alpha);
        canvas.drawRect(bounds, down);
        canvas.drawRect(bounds, across);
        canvas.restoreToCount(saved);
    }

    @Override public void setAlpha(int alpha) {
        if (this.alpha == alpha) return;
        this.alpha = alpha;
        invalidateSelf();
    }

    @Override public int getAlpha() {
        return alpha;
    }

    @Override public void setColorFilter(ColorFilter filter) {
        down.setColorFilter(filter);
        across.setColorFilter(filter);
        invalidateSelf();
    }

    @Override public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
