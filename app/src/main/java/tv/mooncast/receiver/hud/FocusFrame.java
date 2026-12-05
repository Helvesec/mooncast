package tv.mooncast.receiver.hud;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.Choreographer;
import android.widget.FrameLayout;
import tv.mooncast.receiver.R;

/**
 * A control of the HUD that shows the focus as a tile of the reference layout shows it (FocusTile,
 * the reference layout): the halo of {@link FocusHalo} breathing outside it, a ground
 * cut to the corners of a tile under what it holds, the rim over it, and a growth on
 * {@link FocusSpring} for a tile that grows. A frame clipped to its outline, the round
 * button, is cut round before its halo, which hides the halo and leaves the rim in four arcs.
 *
 * <p>Whether it has the focus is said to it ({@link #focused}): the views of the HUD take
 * no focus of Android, the screen keeps it. The halo is drawn outside the frame: what holds
 * the frame neither clips its children nor their padding. The breath of the halo is drawn
 * on every second frame of the display only ({@link HaloPulse#FRAMES_PER_STEP}), and only
 * while the frame is seen ({@link HaloPulse#breathes}).
 */
public final class FocusFrame extends FrameLayout {
    private final FocusHalo halo;
    private final Paint ground = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float tileCorner;
    private final Choreographer.FrameCallback breath = this::breathe;
    private ColorStateList focusedTint;
    private float focusedScale = 1;
    private boolean focused;
    private boolean breathing;
    /** It is on a window shown, itself and all that holds it visible. */
    private boolean seen;
    private long breathFromNanos;
    private int frames;
    private float durationScale = 1;
    private float light = HaloPulse.DIM;
    private float scale = 1;
    private ValueAnimator growth;

    public FocusFrame(Context context, AttributeSet attributes) {
        super(context, attributes);
        halo = new FocusHalo(getResources());
        tileCorner = getResources().getDimension(R.dimen.hud_tile_corner);
        ground.setColor(0);
    }

    /** The ground of the tile with the focus, under what it holds; none unless said. */
    public void focusedGround(int colour) {
        ground.setColor(colour);
    }

    /** The colour its background takes with the focus, as a prominent tile's turns white. */
    public void focusedTint(int colour) {
        focusedTint = ColorStateList.valueOf(colour);
    }

    /** How much what it holds grows with the focus; 1, nothing, unless said. */
    public void focusedScale(float grown) {
        focusedScale = grown;
    }

    /** It has the focus now, or no longer. */
    public void focused(boolean now) {
        if (focused == now) return;
        focused = now;
        if (focusedTint != null) setBackgroundTintList(now ? focusedTint : null);
        grow(now ? focusedScale : 1);
        if (now) {
            // Read when the control takes the focus, as the reference layout reads it.
            durationScale = FocusHalo.durationScale(getContext().getContentResolver());
            light = HaloPulse.light(0, durationScale);
            breathFromNanos = -1;
            frames = 0;
        }
        breatheOrRest();
        invalidate();
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        if (!focused && scale == 1) {
            super.dispatchDraw(canvas);
            return;
        }
        float width = getWidth();
        float height = getHeight();
        float corner = halo.corner();
        int saved = canvas.save();
        canvas.scale(scale, scale, width / 2, height / 2);
        // Cut round, the control is cut before its halo is drawn, which is all outside it.
        if (focused && !getClipToOutline()) {
            halo.behind(canvas, width, height, corner, light, 1);
        }
        if (focused && ground.getColor() != 0) {
            canvas.drawRoundRect(0, 0, width, height, tileCorner, tileCorner, ground);
        }
        super.dispatchDraw(canvas);
        if (focused) halo.rim(canvas, width, height, corner, light, 1);
        canvas.restoreToCount(saved);
    }

    /**
     * Shown or no longer: the window, the frame or what holds it. A screen that is stopped
     * hides its window, and a frame taken off its window is told so first.
     */
    @Override public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        seen = isVisible;
        breatheOrRest();
    }

    @Override protected void onDetachedFromWindow() {
        seen = false;
        rest();
        if (growth != null) growth.end();
        super.onDetachedFromWindow();
    }

    private void grow(float to) {
        if (growth != null) growth.cancel();
        if (scale == to) return;
        growth = ValueAnimator.ofFloat(scale, to);
        growth.setDuration(FocusSpring.MILLIS);
        growth.setInterpolator(FocusSpring::at);
        growth.addUpdateListener(animation -> {
            scale = (float) animation.getAnimatedValue();
            invalidate();
        });
        growth.start();
    }

    /** The halo breathes for as long as the frame has the focus and is seen. */
    private void breatheOrRest() {
        if (!HaloPulse.breathes(focused, seen, durationScale)) {
            rest();
        } else if (!breathing) {
            breathing = true;
            Choreographer.getInstance().postFrameCallback(breath);
        }
    }

    private void breathe(long frameNanos) {
        if (!breathing) return;
        if (breathFromNanos < 0) breathFromNanos = frameNanos;
        if (++frames % HaloPulse.FRAMES_PER_STEP == 0) {
            light = HaloPulse.light((frameNanos - breathFromNanos) / 1_000_000, durationScale);
            invalidate();
        }
        Choreographer.getInstance().postFrameCallback(breath);
    }

    private void rest() {
        if (!breathing) return;
        breathing = false;
        Choreographer.getInstance().removeFrameCallback(breath);
    }
}
