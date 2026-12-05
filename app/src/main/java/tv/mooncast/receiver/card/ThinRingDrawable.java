package tv.mooncast.receiver.card;

import android.animation.ValueAnimator;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.view.animation.LinearInterpolator;
import java.util.EnumMap;
import java.util.Map;
import tv.mooncast.receiver.R;

/**
 * The thin ring of a wait ({@link ThinRing}), in the middle of its bounds: 25 dp across
 * with a stroke of 1 dp, or the small one, 17.3 dp with 0.75 dp. It turns while it is
 * started and visible, a turn a second, as long as Android
 * moves things: the turn is an animator of Android, whose time follows the animator
 * duration scale of the settings. When animations are off it stands still, and lighter,
 * as the design draws it under prefers-reduced-motion.
 */
public final class ThinRingDrawable extends Drawable implements Animatable {
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final int size;
    private final float stroke;
    private final Map<ThinRing.Look, int[]> looks = new EnumMap<>(ThinRing.Look.class);
    private int[] colours;
    private final long turnMillis;
    private ValueAnimator turn;
    private float turned;
    private boolean started;
    private int alpha = 255;

    private ThinRingDrawable(Resources resources, int size, int stroke) {
        this.size = resources.getDimensionPixelSize(size);
        this.stroke = resources.getDimension(stroke);
        for (ThinRing.Look look : ThinRing.Look.values()) {
            looks.put(look, new int[] {resources.getColor(look.track, null),
                    resources.getColor(look.arc, null)});
        }
        turnMillis = resources.getInteger(R.integer.card_ring_turn_millis);
        for (Paint paint : new Paint[] {track, arc}) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(this.stroke);
            // The border of CSS ends its quarter square, along the diagonals.
            paint.setStrokeCap(Paint.Cap.BUTT);
        }
        colour(looks.get(ThinRing.Look.TURNING));
    }

    /** The ring of a wait in a card or alone in the middle of the screen. */
    public static ThinRingDrawable large(Resources resources) {
        return new ThinRingDrawable(resources, R.dimen.card_ring_size, R.dimen.card_ring_stroke);
    }

    /** The small ring, in a pill beside words or in the dark disc of a video. */
    public static ThinRingDrawable small(Resources resources) {
        return new ThinRingDrawable(resources, R.dimen.card_ring_small_size,
                R.dimen.card_ring_small_stroke);
    }

    private void colour(int[] colours) {
        this.colours = colours;
        track.setColor(ThinRing.faded(colours[0], alpha));
        arc.setColor(ThinRing.faded(colours[1], alpha));
    }

    @Override public void start() {
        started = true;
        if (isVisible()) turn();
    }

    @Override public void stop() {
        started = false;
        halt();
    }

    @Override public boolean isRunning() {
        return turn != null;
    }

    /** Hidden, the ring stops turning; seen again, it turns again if it was started. */
    @Override public boolean setVisible(boolean visible, boolean restart) {
        boolean changed = super.setVisible(visible, restart);
        if (!visible) halt();
        else if (started) turn();
        return changed;
    }

    private void turn() {
        if (turn != null) return;
        ThinRing.Look look = ThinRing.look(ValueAnimator.areAnimatorsEnabled());
        colour(looks.get(look));
        if (!look.turns) {
            turned = 0;
            invalidateSelf();
            return;
        }
        turn = ValueAnimator.ofFloat(0, 1);
        turn.setDuration(turnMillis);
        turn.setRepeatCount(ValueAnimator.INFINITE);
        turn.setInterpolator(new LinearInterpolator());
        turn.addUpdateListener(animator -> {
            turned = (float) animator.getAnimatedValue();
            invalidateSelf();
        });
        turn.start();
    }

    private void halt() {
        if (turn == null) return;
        turn.cancel();
        turn = null;
    }

    @Override public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        float radius = ThinRing.radius(Math.min(size, Math.min(bounds.width(), bounds.height())),
                stroke);
        if (radius <= 0 || alpha == 0) return;
        float x = bounds.exactCenterX();
        float y = bounds.exactCenterY();
        oval.set(x - radius, y - radius, x + radius, y + radius);
        canvas.drawOval(oval, track);
        canvas.drawArc(oval, ThinRing.arcStart(turned), ThinRing.ARC_SWEEP, false, arc);
    }

    @Override public int getIntrinsicWidth() {
        return size;
    }

    @Override public int getIntrinsicHeight() {
        return size;
    }

    @Override public void setAlpha(int alpha) {
        if (this.alpha == alpha) return;
        this.alpha = alpha;
        colour(colours);
        invalidateSelf();
    }

    @Override public int getAlpha() {
        return alpha;
    }

    @Override public void setColorFilter(ColorFilter filter) {
        track.setColorFilter(filter);
        arc.setColorFilter(filter);
        invalidateSelf();
    }

    @Override public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
