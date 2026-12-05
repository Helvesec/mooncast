package tv.mooncast.receiver;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import tv.mooncast.receiver.media.Caption;
import tv.mooncast.receiver.media.CaptionBoard;
import tv.mooncast.receiver.media.CaptionLayout;
import tv.mooncast.receiver.media.SubtitleStyle;

/**
 * Draws the captions of a video over its picture: the words the {@link CaptionBoard}
 * says, where {@link CaptionLayout} puts them, in the style the viewer chose
 * ({@link SubtitleStyles}), and anew as soon as that style changes. It covers the
 * whole screen and is told where the picture is and how much of the bottom and of the top
 * of the screen what is laid over the video takes, which captions keep clear of, and how
 * much of its right a panel of the HUD takes, which they stay left of. It says
 * how high the captions it draws would stand under the full HUD, whether that HUD is up or
 * not, for the title of the HUD to stand above them from the moment it rises. It decides
 * nothing and takes no key nor touch.
 */
public final class CaptionView extends View implements CaptionBoard.Reader {
    private static final float[] NO_HEIGHTS = new float[0];
    /** The shadow of the words, as shares of the size of their text. */
    private static final float SHADOW_DROP = 2f / 42;
    private static final float SHADOW_BLUR = 6f / 42;
    private static final int BLACK = 0xFF000000;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint.FontMetrics metrics = new Paint.FontMetrics();
    private final SubtitleStyles styles;
    private List<Caption> said = Collections.emptyList();
    private SubtitleStyle style = SubtitleStyle.DEFAULT;
    /** The size of the picture on the screen; 0 while unknown ({@link CaptionLayout#frame}). */
    private int pictureWidth;
    private int pictureHeight;
    /** How much of the bottom of the screen captions stay above; 0 for none. */
    private int clearBelow;
    /** How much of the top of the screen captions stay under; 0 for none. */
    private int clearAbove;
    /** How much of the right of the screen a panel of the HUD takes; 0 for none. */
    private int clearRight;
    /** How much of the bottom and of the top of the screen the full HUD takes. */
    private int hudBelow;
    private int hudAbove;
    private Heights told;
    /**
     * How high the captions last drawn would stand under the full HUD
     * ({@link CaptionLayout.Frame#heightsUnder}); none for none.
     */
    private float[] heights = NO_HEIGHTS;

    /** Is told how high the captions stand whenever that changes. */
    interface Heights {
        /**
         * @param heights how high above the bottom of the screen each caption on it stands,
         *     in pixels: its foot, then its head ({@link CaptionLayout#heights}); none for none
         */
        void onCaptionsHeights(float[] heights);
    }

    public CaptionView(Context context, AttributeSet attributes) {
        super(context, attributes);
        styles = new SubtitleStyles(context);
    }

    boolean hasCaptions() { return !said.isEmpty(); }

    /**
     * @param bottom how much of the bottom of the screen captions stay above, in pixels
     * @param top how much of its top they stay under
     */
    void clearOf(int bottom, int top) {
        if (clearBelow == bottom && clearAbove == top) return;
        clearBelow = bottom;
        clearAbove = top;
        invalidate();
    }

    /** @param right how much of the right of the screen captions stay left of, in pixels */
    void clearBeside(int right) {
        if (clearRight == right) return;
        clearRight = right;
        invalidate();
    }

    /**
     * The full HUD takes so much of the bottom and of the top of the screen, in pixels,
     * whether it is up or not: the heights told are those of the captions laid under it.
     */
    void heightsUnder(int bottom, int top) {
        if (hudBelow == bottom && hudAbove == top) return;
        hudBelow = bottom;
        hudAbove = top;
        invalidate();
    }

    void heightsTo(Heights told) {
        this.told = told;
    }

    /** The picture is so large on the screen, in its middle. */
    void picture(int width, int height) {
        if (pictureWidth == width && pictureHeight == height) return;
        pictureWidth = width;
        pictureHeight = height;
        invalidate();
    }

    @Override public void onCaptions(List<Caption> now) {
        said = now;
        invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        styles.watch(this::readStyle);
        readStyle();
    }

    @Override protected void onDetachedFromWindow() {
        styles.close();
        super.onDetachedFromWindow();
    }

    private void readStyle() {
        SubtitleStyle now = styles.now();
        if (now.equals(style)) return;
        style = now;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (said.isEmpty() || getWidth() <= 0 || getHeight() <= 0) {
            drawnSoHigh(NO_HEIGHTS);
            return;
        }
        CaptionLayout.Frame frame = CaptionLayout.frame(getWidth(), getHeight(),
                pictureWidth, pictureHeight);
        float size = frame.textSize(style.scale());
        paint.setTypeface(Typeface.DEFAULT);
        paint.setTextSize(size);
        paint.getFontMetrics(metrics);
        float lineHeight = metrics.descent - metrics.ascent;
        float pad = size / 4;
        List<CaptionLayout.Block> blocks = frame.lay(said, clearBelow, clearAbove, clearRight,
                lineHeight, pad, paint::measureText);
        drawnSoHigh(frame.heightsUnder(said, hudBelow, hudAbove, clearRight, lineHeight, pad,
                paint::measureText));
        int plate = style.plate();
        // The corners of the plate of the reference player: 4 of its points at Medium.
        float corner = size * 4 / SubtitleStyle.Size.MEDIUM.points;
        paint.setStyle(Paint.Style.FILL);
        for (CaptionLayout.Block block : blocks) {
            if (plate >>> 24 != 0) {
                paint.setColor(plate);
                canvas.drawRoundRect(block.left, block.top, block.right, block.bottom,
                        corner, corner, paint);
            }
            for (CaptionLayout.Line line : block.lines) {
                words(canvas, line.text, line.left, line.top - metrics.ascent, size);
            }
        }
    }

    /**
     * Tells of new heights. Posted: what is told moves views, and nothing is laid out in
     * the middle of a draw.
     */
    private void drawnSoHigh(float[] now) {
        if (Arrays.equals(heights, now)) return;
        heights = now;
        if (told != null) post(() -> told.onCaptionsHeights(now));
    }

    /**
     * One line of words, with the shadow of the reference player when the style has one:
     * black, 2 of its pixels below the words and blurred over 6, at its Medium of 42 pixels.
     */
    private void words(Canvas canvas, String text, float left, float baseline, float size) {
        if (style.hasShadow()) {
            paint.setShadowLayer(size * SHADOW_BLUR, 0, size * SHADOW_DROP, BLACK);
        }
        paint.setColor(style.words());
        canvas.drawText(text, left, baseline, paint);
        paint.clearShadowLayer();
    }
}
