package tv.mooncast.receiver.card;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Choreographer;
import android.view.Gravity;
import android.widget.Button;
import android.widget.TextView;
import tv.mooncast.receiver.R;
import tv.mooncast.receiver.hud.FocusHalo;
import tv.mooncast.receiver.hud.HaloPulse;

/**
 * The button of every card (.scene-button, the design): its words in
 * Instrument Sans on a rounded ground, light for the button that does what the card is for,
 * faint for the other ({@link #setQuiet}). With the focus it takes the halo of the HUD, the
 * one mark of the focus in the app (the focus and fallback-fill rule), breathing as the reference layout makes it
 * breathe, on every second frame of the display ({@link HaloPulse#FRAMES_PER_STEP}), and
 * standing still, lit, when Android's animations are off. It breathes only while it can be
 * seen ({@link HaloPulse#breathes}): a screen left under Home, or under the screen of a
 * session, keeps the focus of Android, and the service of a television runs for ever. The
 * halo is drawn outside the button: whatever holds it neither clips its children nor its
 * padding.
 */
public final class CardButton extends TextView {
    private final Paint ground = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final FocusHalo halo;
    private final float corner;
    private final Choreographer.FrameCallback breath = this::breathe;
    private boolean quiet;
    private float durationScale = 1;
    private float light;
    private boolean breathing;
    /** The button, what holds it and its window are visible, as Android last said. */
    private boolean shown;
    private long breathFromNanos;
    private int frames;

    public CardButton(Context context) {
        this(context, null);
    }

    public CardButton(Context context, AttributeSet attributes) {
        super(context, attributes);
        Resources resources = context.getResources();
        halo = new FocusHalo(resources);
        corner = resources.getDimension(R.dimen.card_button_corner);
        setFocusable(true);
        setClickable(true);
        setGravity(Gravity.CENTER);
        // One line, without the horizontal scroll a single line of TextView brings: that
        // scroll moves the canvas of onDraw, and the ground and the halo were drawn off
        // the button, out of sight.
        setMaxLines(1);
        setHorizontallyScrolling(false);
        setIncludeFontPadding(false);
        setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.card_button_size));
        setMinHeight(resources.getDimensionPixelSize(R.dimen.card_button_height));
        setMinWidth(resources.getDimensionPixelSize(R.dimen.card_button_width));
        int vertical = resources.getDimensionPixelSize(R.dimen.card_button_padding_vertical);
        int horizontal = resources.getDimensionPixelSize(R.dimen.card_button_padding_horizontal);
        setPadding(horizontal, vertical, horizontal, vertical);
        setBackground(null);
        // The halo is the one mark of the focus: none of Android's over it.
        setDefaultFocusHighlightEnabled(false);
        setQuiet(false);
    }

    /**
     * The faint button (.secondary), or the light one that does what the card is for. Its
     * lines are set again after its font: Android sets a line from the font in place.
     */
    public void setQuiet(boolean quiet) {
        this.quiet = quiet;
        Resources resources = getResources();
        ground.setColor(resources.getColor(
                quiet ? R.color.card_button_quiet : R.color.card_button, null));
        setTextColor(resources.getColor(
                quiet ? R.color.card_button_quiet_text : R.color.card_button_text, null));
        setTypeface((quiet ? CardFont.BOOK : CardFont.BUTTON).typeface(resources));
        CardLine.set(this, resources.getFloat(R.dimen.card_button_line));
        invalidate();
    }

    public boolean quiet() {
        return quiet;
    }

    /** Read by what speaks the screen as the button it is. */
    @Override public CharSequence getAccessibilityClassName() {
        return Button.class.getName();
    }

    @Override protected void onFocusChanged(boolean gained, int direction, Rect previous) {
        super.onFocusChanged(gained, direction, previous);
        if (gained) {
            // Read when the button takes the focus, as the reference layout reads it.
            durationScale = FocusHalo.durationScale(getContext().getContentResolver());
            light = HaloPulse.light(0, durationScale);
            breathFromNanos = -1;
            frames = 0;
            startBreathing();
        } else {
            rest();
        }
        invalidate();
    }

    /** Also when its window is hidden, or shown again: see {@link HaloPulse#breathes}. */
    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        shown = visible;
        if (HaloPulse.breathes(isFocused(), shown, durationScale)) {
            startBreathing();
        } else {
            rest();
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (isFocused()) startBreathing();
    }

    @Override protected void onDetachedFromWindow() {
        rest();
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        float width = getWidth();
        float height = getHeight();
        boolean focused = isFocused();
        int saved = canvas.save();
        canvas.translate(getScrollX(), getScrollY());
        if (focused) halo.behind(canvas, width, height, corner, light, 1);
        canvas.drawRoundRect(0, 0, width, height, corner, corner, ground);
        canvas.restoreToCount(saved);
        super.onDraw(canvas);
        if (!focused) return;
        saved = canvas.save();
        canvas.translate(getScrollX(), getScrollY());
        halo.rim(canvas, width, height, corner, light, 1);
        canvas.restoreToCount(saved);
    }

    private void startBreathing() {
        if (breathing || !HaloPulse.breathes(isFocused(), shown, durationScale)
                || !isAttachedToWindow()) {
            return;
        }
        breathing = true;
        Choreographer.getInstance().postFrameCallback(breath);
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
