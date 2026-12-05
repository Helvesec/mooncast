package tv.mooncast.receiver.card;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import tv.mooncast.receiver.R;

/**
 * The line of a track on the card of a sound: a rounded line
 * 2.1 dp thick, what is played in pale blue, the rest in white at 15 %, and a dot of
 * 7.2 dp where the track is. The view is as high as the dot; the line runs in its middle,
 * from the middle of the dot at the start to its middle at the end, so that the dot never
 * leaves the view.
 */
public final class CardProgress extends View {
    private final Paint played = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint unplayed = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float thickness;
    private float dot;
    /** How much of the track is played, 0 to 1. */
    private float share;

    public CardProgress(Context context) {
        this(context, null);
    }

    public CardProgress(Context context, AttributeSet attributes) {
        super(context, attributes);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        Resources resources = context.getResources();
        thickness = Math.max(resources.getDimension(R.dimen.card_progress_height),
                resources.getDimension(R.dimen.card_progress_least_height));
        dot = resources.getDimension(R.dimen.card_thumb_size);
        played.setColor(resources.getColor(R.color.card_played, null));
        unplayed.setColor(resources.getColor(R.color.card_unplayed, null));
        thumb.setColor(resources.getColor(R.color.card_thumb, null));
    }

    /** Places the dot at {@code share} of the track, 0 to 1. */
    public void setShare(float share) {
        float bounded = Math.max(0, Math.min(1, share));
        if (bounded == this.share) return;
        this.share = bounded;
        invalidate();
    }

    float share() { return share; }

    /** A window may dress its line without changing its geometry or played position. */
    public void colours(int elapsed, int remaining, int marker) {
        played.setColor(elapsed);
        unplayed.setColor(remaining);
        thumb.setColor(marker);
        invalidate();
    }

    /** An overlay may enlarge its rail and point without changing the played position. */
    public void dimensions(float thickness, float dot) {
        if (!(thickness > 0) || !(dot >= thickness)) {
            throw new IllegalArgumentException("Invalid progress dimensions");
        }
        this.thickness = thickness;
        this.dot = dot;
        requestLayout();
        invalidate();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), widthSpec),
                resolveSize((int) Math.ceil(dot), heightSpec));
    }

    @Override protected void onDraw(Canvas canvas) {
        float radius = dot / 2;
        float middle = getHeight() / 2f;
        float start = radius;
        float end = getWidth() - radius;
        if (end <= start) return;
        float at = start + (end - start) * share;
        float half = thickness / 2;
        canvas.drawRoundRect(start, middle - half, end, middle + half, half, half, unplayed);
        if (at > start) {
            canvas.drawRoundRect(start, middle - half, at, middle + half, half, half, played);
        }
        canvas.drawCircle(at, middle, radius, thumb);
    }
}
