package tv.mooncast.receiver.card;

import android.content.res.Resources;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import java.util.EnumMap;
import java.util.Map;
import tv.mooncast.receiver.R;

/**
 * The glass of a card (.glass, the design), with corners of {@code corner}: its
 * shadow, its gradient in one of its two fills ({@link CardGlass}), its rim and the gleam
 * along its top, just inside the rim. It takes one of the two forms of {@link CardGlass.Form}.
 *
 * <p>In a view ({@link #CardGlassDrawable(Resources, float)}), it is the
 * background of the view of a pill or of the card of a sound in the screen of a video, and
 * what {@link CardShade} draws the shadow of a card window with. The shadow falls 23 dp below the card and is blurred
 * over 48 dp more. It is drawn inside the bounds: the card is the bounds less the room of
 * its shadow ({@link #margins}), which the drawable gives as its padding, so that the view
 * of a card holds its whole shadow. Android cuts what a view draws outside its bounds
 * wherever it draws the view apart, as when the view is faded in or out; a card faded by
 * {@link CardMotion} fades with its shadow, as in CSS. The card stays in the middle of its
 * bounds: centring the view centres the card. As in CSS, the shadow is never drawn under
 * the card, whose glass lets it through. The outline is the card's rounded box.
 *
 * <p>As the background of a window that is the card ({@link CardWindow}), the card is the
 * whole of the bounds and its outline is those bounds, and no shadow is drawn. Android
 * blurs behind a window, by the radius its theme gives, the whole of its background and
 * takes from its outline the radius of its corners alone: the window must be the card for
 * the blur to stop at its edge. A window of Theme.Material is cut to the outline of its
 * background, which would cut away a shadow drawn around the card: {@link CardShade} draws
 * it under the window instead.
 */
public final class CardGlassDrawable extends Drawable {
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glass = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gleam = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final Path card = new Path();
    private final Path inside = new Path();
    private final Path lower = new Path();
    private final Path gleamPath = new Path();
    private final float corner;
    private final CardGlass.Form form;
    private final float shadowDrop;
    /** The room of the shadow around the card, on each side, in whole pixels. */
    private final int[] room;
    private final Rect margins = new Rect();
    private final float gleamWidth;
    private final float rimWidth;
    private final int angle;
    private final float endAt;
    private final Map<CardGlass.Fill, int[]> colours = new EnumMap<>(CardGlass.Fill.class);
    private CardGlass.Fill fill = CardGlass.Fill.PLAIN;
    private int alpha = 255;

    /** The glass of a card in a view, with corners of {@code corner}. */
    public CardGlassDrawable(Resources resources, float corner) {
        this(resources, corner, CardGlass.Form.VIEW);
    }

    /** The glass of a card in {@code form}, with corners of {@code corner}. */
    public CardGlassDrawable(Resources resources, float corner, CardGlass.Form form) {
        this(resources, corner, form, 1);
    }

    /**
     * The glass of a card in {@code form}, with corners of {@code corner} at its own size,
     * drawn {@code scale} times as large: its corners, its rim, its gleam, and the drop and
     * the blur of its shadow, as a card drawn larger by CSS has them.
     */
    public CardGlassDrawable(Resources resources, float corner, CardGlass.Form form,
            float scale) {
        this.corner = corner * scale;
        this.form = form;
        shadowDrop = resources.getDimension(R.dimen.card_glass_shadow_y) * scale;
        gleamWidth = resources.getDimension(R.dimen.card_glass_gleam_width) * scale;
        rimWidth = resources.getDimension(R.dimen.card_glass_rim_width) * scale;
        angle = resources.getInteger(R.integer.card_glass_angle);
        endAt = resources.getFraction(R.fraction.card_glass_end_at, 1, 1);
        for (CardGlass.Fill each : CardGlass.Fill.values()) {
            colours.put(each, CardGlass.gradientColours(resources.getColor(each.start, null),
                    resources.getColor(each.end, null)));
        }
        shadow.setColor(resources.getColor(R.color.card_glass_shadow, null));
        float cssBlur = resources.getDimension(R.dimen.card_glass_shadow_blur) * scale;
        room = CardGlass.shadowRoom(form, shadowDrop, cssBlur);
        margins.set(room[0], room[1], room[2], room[3]);
        float shadowBlur = CardGlass.blurRadius(cssBlur);
        if (shadowBlur > 0) {
            shadow.setMaskFilter(new BlurMaskFilter(shadowBlur, BlurMaskFilter.Blur.NORMAL));
        }
        gleam.setColor(resources.getColor(R.color.card_glass_gleam, null));
        rim.setColor(resources.getColor(R.color.card_glass_rim, null));
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(rimWidth);
    }

    /** Where this glass is laid: in a view, or as the background of a window. */
    public CardGlass.Form form() {
        return form;
    }

    /**
     * The room the shadow takes around the card, on each side: what a layout adds to the
     * size of a card for its view, and takes off where it places it. The view gets it as
     * its padding when the drawable becomes its background; a layout that pads the card
     * for what it holds pads it by this and that. Nothing in a window.
     */
    public Rect margins() {
        return new Rect(margins);
    }

    @Override public boolean getPadding(Rect padding) {
        padding.set(margins);
        return form.shadowed;
    }

    /** Which of its two fills the glass takes; the plain one until told. */
    public void setFill(CardGlass.Fill fill) {
        if (this.fill == fill) return;
        this.fill = fill;
        shade();
        invalidateSelf();
    }

    public CardGlass.Fill fill() {
        return fill;
    }

    @Override protected void onBoundsChange(Rect bounds) {
        float[] cardBox = CardGlass.cardBox(bounds.left, bounds.top, bounds.right,
                bounds.bottom, room);
        box.set(cardBox[0], cardBox[1], cardBox[2], cardBox[3]);
        card.rewind();
        card.addRoundRect(box, corner, corner, Path.Direction.CW);
        // The gleam: the box within the rim less itself lowered by the width of the gleam.
        float inner = CardGlass.innerCorner(corner, rimWidth);
        float[] within = CardGlass.withinRim(cardBox, rimWidth);
        float[] below = CardGlass.lowered(within, gleamWidth);
        inside.rewind();
        inside.addRoundRect(within[0], within[1], within[2], within[3], inner, inner,
                Path.Direction.CW);
        lower.rewind();
        lower.addRoundRect(below[0], below[1], below[2], below[3], inner, inner,
                Path.Direction.CW);
        gleamPath.rewind();
        gleamPath.op(inside, lower, Path.Op.DIFFERENCE);
        shade();
    }

    private void shade() {
        if (box.isEmpty()) return;
        float[] line = CardGlass.gradientLine(box.width(), box.height(), angle);
        glass.setShader(new LinearGradient(box.left + line[0], box.top + line[1],
                box.left + line[2], box.top + line[3], colours.get(fill),
                CardGlass.gradientStops(endAt), Shader.TileMode.CLAMP));
    }

    @Override public void draw(Canvas canvas) {
        if (alpha == 0 || box.isEmpty()) return;
        Rect bounds = getBounds();
        int saved = alpha == 255 ? canvas.save() : canvas.saveLayerAlpha(bounds.left,
                bounds.top, bounds.right, bounds.bottom, alpha);
        if (form.shadowed) {
            int outside = canvas.save();
            canvas.clipOutPath(card);
            canvas.translate(0, shadowDrop);
            canvas.drawPath(card, shadow);
            canvas.restoreToCount(outside);
        }
        canvas.drawPath(card, glass);
        canvas.drawPath(gleamPath, gleam);
        float half = rimWidth / 2;
        float round = Math.max(0, corner - half);
        canvas.drawRoundRect(box.left + half, box.top + half, box.right - half,
                box.bottom - half, round, round, rim);
        canvas.restoreToCount(saved);
    }

    @Override public void getOutline(Outline outline) {
        outline.setRoundRect(Math.round(box.left), Math.round(box.top), Math.round(box.right),
                Math.round(box.bottom), corner);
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
        for (Paint paint : new Paint[] {shadow, glass, gleam, rim}) paint.setColorFilter(filter);
        invalidateSelf();
    }

    @Override public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
