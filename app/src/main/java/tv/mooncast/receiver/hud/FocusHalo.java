package tv.mooncast.receiver.hud;

import android.content.ContentResolver;
import android.content.res.Resources;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.provider.Settings;
import tv.mooncast.receiver.R;

/**
 * Draws the mark of the focus that the reference layout gives every control: a blue
 * halo, a stroke of 6 dp blurred over 12 dp, seen only outside the control so that it
 * never veils it, and a light rim of 1.5 dp on its edge, both on its rounded corners. How
 * lit they are is {@link HaloPulse}'s. A view draws {@link #behind} before what it holds
     * and {@link #rim} after, in its own coordinates. The halo is seen up to three stroke
     * widths outside the view: whatever holds the view leaves it that room and does not clip
     * it. The blur needs a canvas that honours a mask filter, which a canvas
 * drawn by the hardware does from Android 9; the app asks for Android 11.
 */
public final class FocusHalo {
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path control = new Path();
    private final int haloColour;
    private final int rimColour;
    private final float rimWidth;
    private final float corner;

    public FocusHalo(Resources resources) {
        this(resources, resources.getColor(R.color.focus_halo, null),
                resources.getColor(R.color.focus_halo_rim, null));
    }

    /** A presentation may choose its colours while keeping the existing focus geometry. */
    public FocusHalo(Resources resources, int haloColour, int rimColour) {
        this.haloColour = haloColour;
        this.rimColour = rimColour;
        corner = resources.getDimension(R.dimen.focus_halo_corner);
        rimWidth = resources.getDimension(R.dimen.focus_halo_rim_width);
        halo.setStyle(Paint.Style.STROKE);
        halo.setStrokeWidth(resources.getDimension(R.dimen.focus_halo_width));
        halo.setMaskFilter(new BlurMaskFilter(resources.getDimension(R.dimen.focus_halo_blur),
                BlurMaskFilter.Blur.NORMAL));
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(rimWidth);
    }

    /** The corners a halo follows unless told otherwise, those of a tile of the reference layout. */
    public float corner() {
        return corner;
    }

    /**
     * The animator duration scale of Android's settings, which {@link HaloPulse#light} takes:
     * read when the control takes the focus, as the reference layout reads it.
     * Android 13 says it to the app itself; the app asks for Android 11.
     */
    public static float durationScale(ContentResolver settings) {
        return Settings.Global.getFloat(settings, Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    /**
     * The blurred blue around a control {@code width} by {@code height} at 0,0 with corners
     * of {@code radius}. The stroke straddles the edge and its blur spreads both ways: only
     * what is outside the control is drawn.
     */
    public void behind(Canvas canvas, float width, float height, float radius, float light,
            float strength) {
        float alpha = HaloPulse.haloAlpha(light, strength);
        if (alpha <= 0) return;
        halo.setColor(HudColour.of(haloColour, alpha));
        control.rewind();
        control.addRoundRect(0, 0, width, height, radius, radius, Path.Direction.CW);
        int saved = canvas.save();
        canvas.clipOutPath(control);
        canvas.drawRoundRect(0, 0, width, height, radius, radius, halo);
        canvas.restoreToCount(saved);
    }

    /** The light rim on the edge of that control, inside it, drawn over what it holds. */
    public void rim(Canvas canvas, float width, float height, float radius, float light,
            float strength) {
        if (!(strength > 0)) return;
        rim.setColor(HudColour.of(rimColour, HaloPulse.rimAlpha(light, strength)));
        float half = rimWidth / 2;
        float round = Math.max(0, radius - half);
        canvas.drawRoundRect(half, half, Math.max(half, width - half),
                Math.max(half, height - half), round, round, rim);
    }
}
