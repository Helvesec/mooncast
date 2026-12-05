package tv.mooncast.receiver.card;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.TextUtils;
import tv.mooncast.receiver.R;
import tv.mooncast.receiver.music.MusicGlassRecipe;
import static tv.mooncast.receiver.card.MusicScreenDrawing.*;

/** Android's drawing adapter; the layout and layer order live in MusicScreenDrawing. */
public final class AndroidMusicPen implements Pen {
    private final float[] alphas = new float[8];
    private int depth;
    private float alpha = 1;
    private final Resources resources;
    private Canvas canvas;
    private final RectF bounds = new RectF();
    private final Path clip = new Path();
    private final Paint.FontMetrics metrics = new Paint.FontMetrics();
    private final Drawable[] glyphs = new Drawable[8];
    private final int[] glyphColours = new int[8];
    private final MusicPaintCache<Shader> shaders = new MusicPaintCache<>((radial,
            x0, y0, x1, y1, first, last) -> radial
                    ? new RadialGradient(x0, y0, x1, first, last, Shader.TileMode.CLAMP)
                    : new LinearGradient(x0, y0, x1, y1, first, last, Shader.TileMode.CLAMP));
    private final MusicCoverShadow shadow = new MusicCoverShadow();
    private MusicCoverCapsule capsule;
    private Bitmap capsuleCover;
    private record Line(String value, String shown, float width, float room, float size,
            boolean bold) { }
    private final Line[] lines = new Line[16];
    private int nextLine;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    public AndroidMusicPen(Resources resources) {
        this.resources = resources;
        text.setFontFeatureSettings(CardFont.FIGURES_OF_ONE_WIDTH);
    }

    public AndroidMusicPen(Resources resources, Canvas canvas) {
        this(resources);
        bind(canvas);
    }

    /** A view owns its pen; only the canvas changes from one frame to the next. */
    public AndroidMusicPen bind(Canvas canvas) {
        this.canvas = canvas;
        alpha = 1;
        depth = 0;
        return this;
    }

    public void unbind() { canvas = null; }

    boolean isOpaque(Bitmap cover) { return cover != null && !cover.hasAlpha(); }

    /** Preparation is requested between frames, never by the drawing path. */
    public void prepareCover(Bitmap cover, Box box, float corner, Runnable ready) {
        if (cover == null) { clearCover(); return; }
        if (capsule == null) capsule = new MusicCoverCapsule();
        capsuleCover = cover;
        capsule.prepare(cover, (int) Math.ceil(box.width()), (int) Math.ceil(box.height()),
                corner, ready);
    }

    public void clearCover() {
        if (capsule != null) capsule.close();
        capsuleCover = null;
    }

    @Override public void coverImage(Object image, Box box, float corner, float degrees) {
        if (degrees == 0) { image(image, box, corner, 1); return; }
        if (image == capsuleCover && capsule != null
                && capsule.draw(canvas, box, degrees, alpha)) return;
        canvas.save();
        canvas.scale(MusicCoverTurnCurve.width(degrees), 1,
                (box.left() + box.right()) / 2, (box.top() + box.bottom()) / 2);
        image(image, box, corner, 1);
        canvas.restore();
    }

    @Override public void pushAlpha(float alpha) {
        alphas[depth++] = this.alpha;
        this.alpha *= Math.max(0, Math.min(1, alpha));
    }
    @Override public void popAlpha() { alpha = alphas[--depth]; }

    @Override public void pushTranslation(float y) {
        canvas.save();
        canvas.translate(0, y);
    }

    @Override public void popTranslation() { canvas.restore(); }

    @Override public void image(Object image, Box box, float corner, float alpha) {
        imageArea(image, box.left(), box.top(), box.right(), box.bottom(), corner, alpha);
    }

    @Override public void imageArea(Object image, float l, float t, float r, float b,
            float corner, float alpha) {
        if (!(image instanceof Bitmap bitmap) || bitmap.isRecycled()) return;
        canvas.save();
        clip(l, t, r, b, corner);
        float scale = Math.max((r - l) / bitmap.getWidth(), (b - t) / bitmap.getHeight());
        float width = bitmap.getWidth() * scale, height = bitmap.getHeight() * scale;
        float left = l + (r - l - width) / 2;
        float top = t + (b - t - height) / 2;
        reset(0xFFFFFFFF);
        paint.setAlpha(Math.round(alpha * this.alpha * 255));
        bounds.set(left, top, left + width, top + height);
        canvas.drawBitmap(bitmap, null, bounds, paint);
        canvas.restore();
    }

    @Override public void fill(Box box, int color, float corner) {
        fillArea(box.left(), box.top(), box.right(), box.bottom(), color, corner);
    }

    @Override public void fillArea(float l, float t, float r, float b, int color, float corner) {
        reset(color);
        bounds.set(l, t, r, b);
        canvas.drawRoundRect(bounds, corner, corner, paint);
    }

    @Override public void gradient(Box box, int top, int bottom, float corner) {
        reset(0xFFFFFFFF);
        paint.setShader(shaders.get(false, 0, box.top(), 0, box.bottom(), top, bottom));
        canvas.drawRoundRect(rect(box), corner, corner, paint);
    }

    @Override public void gradientAcross(Box box, int left, int right) {
        reset(0xFFFFFFFF);
        paint.setShader(shaders.get(false, box.left(), 0, box.right(), 0, left, right));
        canvas.drawRect(rect(box), paint);
    }

    @Override public void stroke(Box box, int top, int bottom, float corner, float width) {
        strokeInset(box, 0, top, bottom, corner, width);
    }

    @Override public void strokeInset(Box box, float inset, int top, int bottom,
            float corner, float width) {
        reset(0xFFFFFFFF);
        paint.setShader(shaders.get(false, 0, box.top() + inset, 0, box.bottom() - inset,
                top, bottom));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        bounds.set(box.left() + inset, box.top() + inset,
                box.right() - inset, box.bottom() - inset);
        canvas.drawRoundRect(bounds, corner, corner, paint);
    }

    @Override public void sheen(Box box, float corner) {
        sheen(box, corner, MusicGlassRecipe.SHEEN_TOP);
    }

    @Override public void sheen(Box box, float corner, int top) {
        canvas.save();
        clip(box, corner);
        float end = box.top() + box.height() * MusicGlassRecipe.SHEEN_DEPTH;
        reset(0xFFFFFFFF);
        paint.setShader(shaders.get(false, 0, box.top(), 0, end, top, 0x00FFFFFF));
        bounds.set(box.left(), box.top(), box.right(), end);
        canvas.drawRect(bounds, paint);
        canvas.restore();
    }

    @Override public void radial(Box box, int center, float x, float y, float radius,
            float corner) {
        reset(0xFFFFFFFF);
        paint.setShader(shaders.get(true, x, y, radius, 0, center, center & 0xFFFFFF));
        canvas.drawRoundRect(rect(box), corner, corner, paint);
    }

    @Override public void ellipse(Box box, int center, float x, float y, float rx, float ry) {
        canvas.save();
        canvas.translate(x, y);
        canvas.scale(rx, ry);
        reset(0xFFFFFFFF);
        paint.setShader(shaders.get(true, 0, 0, 1, 0, center, center & 0xFFFFFF));
        bounds.set((box.left() - x) / rx, (box.top() - y) / ry,
                (box.right() - x) / rx, (box.bottom() - y) / ry);
        canvas.drawRect(bounds, paint);
        canvas.restore();
    }

    @Override public void text(String value, Box box, float size, int color,
            boolean bold, Align align) {
        if (value == null || value.isEmpty()) return;
        text.setColor(faded(color));
        text.setTextSize(size);
        text.setTypeface((bold ? CardFont.LOGO : CardFont.TEXT).typeface(resources));
        text.setShadowLayer(size * .04f, 0, size * .02f, faded(0x26000000));
        // Keep the requested size: long titles are clipped by an ellipsis, never shrunk.
        Line line = line(value, box.width(), size, bold);
        float width = line.width;
        float x = align == Align.CENTER ? box.left() + (box.width() - width) / 2
                : align == Align.RIGHT ? box.right() - width : box.left();
        text.getFontMetrics(metrics);
        float baseline = box.top() + (box.height() - metrics.descent + metrics.ascent) / 2
                - metrics.ascent;
        canvas.drawText(line.shown, x, baseline, text);
    }

    @Override public void glyph(String name, Box box, int color) {
        glyphInset(name, box, 0, color);
    }

    @Override public void glyphInset(String name, Box box, float inset, int color) {
        int at = switch (name) {
            case "question" -> 0;
            case "music" -> 1;
            case "play" -> 2;
            case "mute" -> 3;
            case "volume" -> 4;
            case "airplay" -> 5;
            default -> 6;
        };
        int id = switch (name) {
            case "question" -> R.drawable.card_question;
            case "music" -> R.drawable.card_music;
            case "play" -> R.drawable.card_play;
            case "mute" -> R.drawable.card_mute;
            case "volume" -> R.drawable.card_volume;
            case "airplay" -> R.drawable.music_airplay;
            default -> R.drawable.music_pause;
        };
        Drawable icon = glyphs[at];
        if (icon == null) {
            glyphs[at] = icon = resources.getDrawable(id, null).mutate();
            icon.setTint(color);
            glyphColours[at] = color;
        } else if (glyphColours[at] != color) {
            icon.setTint(color);
            glyphColours[at] = color;
        }
        icon.setAlpha(Math.round(255 * alpha));
        icon.setBounds(Math.round(box.left() + inset), Math.round(box.top() + inset),
                Math.round(box.right() - inset), Math.round(box.bottom() - inset));
        icon.draw(canvas);
    }

    @Override public void shadow(Box box, float corner, float blur, float drop, int color) {
        // The nine rectangular patches meet exactly; antialiasing their shared edges would
        // blend the same translucent colour twice. The shaders already soften the outside.
        boolean antialias = paint.isAntiAlias();
        paint.setAntiAlias(false);
        try { shadow.paint(this, box, corner, blur, drop, color); }
        finally { paint.setAntiAlias(antialias); }
    }

    private void clip(Box box, float corner) {
        clip(box.left(), box.top(), box.right(), box.bottom(), corner);
    }

    private void clip(float l, float t, float r, float b, float corner) {
        clip.rewind();
        bounds.set(l, t, r, b);
        clip.addRoundRect(bounds, corner, corner, Path.Direction.CW);
        canvas.clipPath(clip);
    }
    private void reset(int color) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(faded(color));
    }
    private int faded(int color) {
        return Math.round((color >>> 24) * alpha) << 24 | color & 0xFFFFFF;
    }
    private RectF rect(Box box) {
        bounds.set(box.left(), box.top(), box.right(), box.bottom());
        return bounds;
    }

    private Line line(String value, float room, float size, boolean bold) {
        for (Line line : lines) {
            if (line != null && line.room == room && line.size == size && line.bold == bold
                    && line.value.equals(value)) return line;
        }
        String shown = TextUtils.ellipsize(value, text, Math.max(0, room),
                TextUtils.TruncateAt.END).toString();
        Line line = new Line(value, shown, text.measureText(shown), room, size, bold);
        lines[nextLine] = line;
        nextLine = (nextLine + 1) % lines.length;
        return line;
    }
}
